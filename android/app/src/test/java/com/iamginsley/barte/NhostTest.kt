package com.iamginsley.barte

import com.iamginsley.barte.core.repository.NhostGroupRepository
import com.iamginsley.barte.core.service.Backend
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.Http
import com.iamginsley.barte.core.service.NhostApi
import com.iamginsley.barte.core.service.NhostSession
import com.iamginsley.barte.core.service.SessionStore
import com.iamginsley.barte.core.service.StoredSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.util.UUID

/** Signing in, tokens and live updates, against a fake server. */
@OptIn(ExperimentalCoroutinesApi::class)
class NhostTest {
    @get:Rule val phone = Phone()

    private val user = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001")
    private var now = Instant.parse("2026-12-29T12:00:00Z")

    private class Store(override var session: StoredSession? = null) : SessionStore

    private class Request(val url: String, val body: String, val token: String?)

    /** Answers with [answer]; hands out numbered tokens for the auth service. */
    private inner class Server(val answer: suspend (Request) -> Http.Answer = { Http.Answer(200, """{"data":{}}""") }) : Http {
        val requests = mutableListOf<Request>()
        val sockets = mutableListOf<Socket>()
        var refreshStatus = 200
        private var issued = 0

        fun session() = """{"accessToken":"access-${++issued}","accessTokenExpiresIn":900,"refreshToken":"refresh-$issued","user":{"id":"$user","email":"x"}}"""

        override suspend fun post(url: String, body: String, accessToken: String?): Http.Answer {
            val request = Request(url, body, accessToken)
            requests += request
            delay(10)
            return when {
                url.endsWith("signin/idtoken") -> Http.Answer(200, """{"session":${session()}}""")
                url.endsWith("/token") -> if (refreshStatus == 200) Http.Answer(200, session()) else Http.Answer(refreshStatus, "{}")
                else -> answer(request)
            }
        }

        inner class Socket : Http.Socket {
            override val received = Channel<String>(Channel.UNLIMITED)
            val sent = mutableListOf<String>()
            override fun send(text: String) {
                sent += text
            }

            override fun close() {
                received.cancel()
            }
        }

        override fun openSocket(url: String, protocol: String): Http.Socket {
            assertEquals("wss://uenqaayyhyrekjhojdwn.graphql.eu-central-1.nhost.run/v1", url)
            return Socket().also { sockets += it }
        }

        fun count(path: String) = requests.count { it.url.endsWith(path) }
    }

    private fun session(server: Server, store: Store = Store(StoredSession("refresh-0", user))) = NhostSession(server, store) { now }

    @Test fun signsInWithGooglesToken() = runTest {
        val server = Server()
        val store = Store()
        val session = session(server, store)
        assertNull(session.userId.value)
        session.signIn("id-token", "raw-nonce")
        assertEquals("https://uenqaayyhyrekjhojdwn.auth.eu-central-1.nhost.run/v1/signin/idtoken", server.requests.single().url)
        assertEquals("""{"provider":"google","idToken":"id-token","nonce":"raw-nonce"}""", server.requests.single().body)
        assertEquals(user, session.userId.value)
        assertEquals(StoredSession("refresh-1", user), store.session)
        assertEquals("access-1", session.validAccessToken())
    }

    @Test fun oneRefreshServesEveryoneAndTokensRotate() = runTest {
        val server = Server()
        val store = Store(StoredSession("refresh-0", user))
        val session = session(server, store)
        assertEquals("a stored session counts as signed in, also offline", user, session.userId.value)
        assertEquals(List(5) { "access-1" }, List(5) { async { session.validAccessToken() } }.awaitAll())
        assertEquals(1, server.count("/token"))
        assertEquals("refresh-1", store.session?.refreshToken)
        now = now.plusSeconds(880) // Valid for 20 more seconds: too close.
        assertEquals("access-2", session.validAccessToken())
    }

    /** The server has already swapped the token, so leaving the screen must not throw the new one away. */
    @Test fun leavingAScreenDoesNotLoseTheNewToken() = runTest {
        val server = Server()
        val store = Store(StoredSession("refresh-0", user))
        val session = session(server, store)
        val job = launch { session.validAccessToken() }
        runCurrent()
        job.cancel()
        job.join()
        assertEquals("refresh-1", store.session?.refreshToken)
    }

    @Test fun onlyARejectedRefreshSignsOut() = runTest {
        val server = Server()
        val store = Store(StoredSession("refresh-0", user))
        val session = session(server, store)
        server.refreshStatus = 503
        assertTrue(runCatching { session.validAccessToken() }.isFailure)
        assertEquals(user, session.userId.value)
        server.refreshStatus = 401
        assertEquals(BarteException.NotSignedIn, runCatching { session.validAccessToken() }.exceptionOrNull())
        assertNull(session.userId.value)
        assertNull(store.session)
    }

    @Test fun signingOutAlsoWorksOffline() = runTest {
        val server = Server { throw IOException("offline") }
        val store = Store(StoredSession("refresh-0", user))
        val session = session(server, store)
        session.signOut()
        assertEquals("""{"refreshToken":"refresh-0"}""", server.requests.first { it.url.endsWith("/token") }.body)
        assertNull(store.session)
    }

    @Test fun rejectedTokensAreRenewedOnce() = runTest {
        val server = Server { request ->
            if (request.token == "access-1") Http.Answer(200, """{"errors":[{"message":"Could not verify JWT: JWTExpired","extensions":{"code":"invalid-jwt"}}]}""")
            else Http.Answer(200, """{"data":{"set_my_name":[{"id":null,"code":"Dodo","preview":null}]}}""")
        }
        val repository = NhostGroupRepository(NhostApi(server, session(server)))
        assertEquals("Dodo", repository.setMyName("Dodo"))
        val call = server.requests.last()
        assertEquals("access-2", call.token)
        val body = Backend.json.parseToJsonElement(call.body).jsonObject
        assertEquals("mutation Call(\$args: set_my_name_args!) { set_my_name(args: \$args) { id code preview } }", body.getValue("query").jsonPrimitive.content)
        assertEquals("""{"args":{"p_name":"Dodo"}}""", body["variables"].toString())
    }

    @Test fun hintsFromTheDatabaseReachTheApp() = runTest {
        val server = Server { Http.Answer(200, """{"errors":[{"message":"open_balance","extensions":{"code":"data-exception"}}]}""") }
        val repository = NhostGroupRepository(NhostApi(server, session(server)))
        assertEquals(BarteException.Server("open_balance"), runCatching { repository.leaveGroup(user) }.exceptionOrNull())
    }

    @Test fun historyAsksForOneExpenseOrAll() = runTest {
        val server = Server { Http.Answer(200, """{"data":{"group_events":[]}}""") }
        val repository = NhostGroupRepository(NhostApi(server, session(server)))
        repository.fetchHistory(user, null)
        assertTrue("\$subject" !in server.requests.last().body)
        repository.fetchHistory(user, user)
        assertTrue("subject_id: { _eq: \$subject }" in server.requests.last().body)
    }

    @Test fun liveUpdatesSignalChangesAndReconnect() = runTest {
        val server = Server()
        val signals = mutableListOf<Unit>()
        val api = NhostApi(server, session(server))
        val job = launch { api.changes(listOf("subscription { a }", "subscription { b }")).collect { signals += it } }
        advanceTimeBy(50)
        val socket = server.sockets.single()
        assertTrue("Bearer access-1" in socket.sent.single())

        suspend fun receive(text: String) {
            socket.received.send(text)
            runCurrent()
        }
        receive("""{"type":"connection_ack"}""")
        assertEquals(2, socket.sent.count { "\"subscribe\"" in it })
        assertEquals("something may have changed while the socket was down", 1, signals.size)
        receive("""{"id":"0","type":"next","payload":{}}""")
        receive("""{"id":"1","type":"next","payload":{}}""")
        assertEquals("first results are no news", 1, signals.size)
        receive("""{"id":"1","type":"next","payload":{}}""")
        assertEquals(2, signals.size)
        receive("""{"type":"ping"}""")
        assertEquals("""{"type":"pong"}""", socket.sent.last())

        // The server closes the socket when the access token expires.
        now = now.plusSeconds(900)
        socket.received.close()
        advanceTimeBy(1_100)
        assertEquals(2, server.sockets.size)
        assertTrue("Bearer access-2" in server.sockets.last().sent.single())
        job.cancel()
    }

    @Test fun liveUpdatesRetryLaterWhileOfflineAndEndWithTheSession() = runTest {
        val server = Server()
        val session = session(server)
        val job = launch { NhostApi(server, session).changes(listOf("subscription { a }")).toList() }
        advanceTimeBy(20)
        server.sockets.last().received.close(IOException("offline"))
        advanceTimeBy(1_500)
        assertEquals("waits two seconds after the first failure", 1, server.sockets.size)
        advanceTimeBy(1_000)
        assertEquals(2, server.sockets.size)
        session.signOut()
        server.sockets.last().received.close()
        advanceTimeBy(5_000)
        assertTrue(job.isCompleted)
    }
}
