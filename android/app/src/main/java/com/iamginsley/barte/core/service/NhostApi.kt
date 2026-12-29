package com.iamginsley.barte.core.service

import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.UuidSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * GraphQL (Hasura), signed in as the current person. Reads are plain queries, filtered by the Hasura
 * permissions; writes call the SQL functions, which Hasura exposes as mutations returning
 * `api_results` rows. The same requests as Barte/Core/Services/NhostAPI.swift.
 */
class NhostApi(private val http: Http, val session: NhostSession) {
    /** One row of `api_results`: what an SQL function hands back. */
    @Serializable
    data class Result(
        @Serializable(UuidSerializer::class) val id: UUID? = null,
        val code: String? = null,
        val preview: InvitePreview? = null,
    )

    @Serializable
    private data class Answer(val data: JsonElement? = null, val errors: List<Message>? = null) {
        @Serializable
        data class Message(val message: String, val extensions: Extensions? = null)

        @Serializable
        data class Extensions(val code: String? = null)
    }

    /** Hasura rejected the access token; the only GraphQL error worth a retry. */
    private class TokenRejected : Exception()

    /** Runs a query and decodes its `data`. Retries once with a fresh token if Hasura rejects it. */
    suspend fun <T> query(query: String, variables: JsonObject = JsonObject(emptyMap()), type: DeserializationStrategy<T>): T = try {
        run(query, variables, type)
    } catch (_: TokenRejected) {
        session.invalidateAccessToken()
        try {
            run(query, variables, type)
        } catch (_: TokenRejected) {
            throw BarteException.NotSignedIn
        }
    }

    /** Calls one of the SQL functions in nhost/migrations. */
    suspend fun call(function: String, vararg arguments: Pair<String, Any?>): Result? {
        val rows = MapSerializer(String.serializer(), ListSerializer(Result.serializer()))
        val answer = if (arguments.isEmpty()) {
            query("mutation { $function { id code preview } }", type = rows)
        } else {
            query(
                "mutation Call(\$args: ${function}_args!) { $function(args: \$args) { id code preview } }",
                JsonObject(mapOf("args" to arguments(*arguments))), rows,
            )
        }
        return answer[function]?.firstOrNull()
    }

    private suspend fun <T> run(query: String, variables: JsonObject, type: DeserializationStrategy<T>): T {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        val text = http.post(Backend.url("graphql"), body.toString(), session.validAccessToken()).body
        return withContext(Dispatchers.Default) {
            val answer = Backend.json.decodeFromString<Answer>(text)
            answer.errors?.firstOrNull()?.let { error ->
                val isRejected = error.extensions?.code == "invalid-jwt" || error.message.contains("JWTExpired", ignoreCase = true)
                // Data exceptions from the SQL functions carry the hint as their message.
                throw if (isRejected) TokenRejected() else BarteException.Server(error.message)
            }
            Backend.json.decodeFromJsonElement(type, answer.data ?: throw BarteException.Server(null))
        }
    }

    // Live updates

    /**
     * Hasura live queries over graphql-transport-ws: signals whenever the result of any of the
     * subscriptions changes, and once after every (re)connect, because something may have changed
     * meanwhile. Reconnects with a fresh token after the server closes the socket, which it does
     * when the access token expires.
     */
    fun changes(subscriptions: List<String>): Flow<Unit> = channelFlow {
        var wait = 1.seconds
        while (true) {
            var isConnected = false
            try {
                listen(subscriptions, onConnect = { isConnected = true }) { trySend(Unit) }
            } catch (_: BarteException.NotSignedIn) {
                break
            } catch (_: IOException) {
                // Offline or closed: try again, a bit later each time.
            } catch (_: HttpException) {
                // The sign-in service had a problem; the same.
            }
            wait = if (isConnected) 1.seconds else minOf(wait * 2, 30.seconds)
            delay(wait)
        }
        // One waiting signal is enough: it makes the screen fetch everything anyway.
    }.buffer(1)

    private suspend fun listen(subscriptions: List<String>, onConnect: () -> Unit, onChange: () -> Unit) {
        val token = session.validAccessToken()
        val socket = http.openSocket(Backend.url("graphql").replaceFirst("https", "wss"), "graphql-transport-ws")
        val seenFirst = HashSet<String>()
        try {
            socket.send(
                buildJsonObject {
                    put("type", "connection_init")
                    putJsonObject("payload") { putJsonObject("headers") { put("Authorization", "Bearer $token") } }
                }.toString(),
            )
            for (text in socket.received) {
                val message = runCatching { Backend.json.parseToJsonElement(text).jsonObject }.getOrNull() ?: continue
                when (message["type"]?.jsonPrimitive?.contentOrNull) {
                    "connection_ack" -> {
                        onConnect()
                        subscriptions.forEachIndexed { index, query ->
                            socket.send(
                                buildJsonObject {
                                    put("id", "$index")
                                    put("type", "subscribe")
                                    putJsonObject("payload") { put("query", query) }
                                }.toString(),
                            )
                        }
                        onChange()
                    }
                    "ping" -> socket.send("""{"type":"pong"}""")
                    // The first result is what the app has just fetched anyway.
                    "next" -> if (!seenFirst.add(message["id"]?.jsonPrimitive?.contentOrNull.orEmpty())) onChange()
                    "error", "complete" -> return
                }
            }
        } finally {
            socket.close()
        }
    }
}

/**
 * Arguments for the SQL functions. Missing values are sent as an explicit null. Lists become a
 * Postgres array literal, because that is how Hasura takes `uuid[]`, `text[]` and `bigint[]`.
 */
internal fun arguments(vararg values: Pair<String, Any?>): JsonObject = JsonObject(
    values.associate { (name, value) ->
        name to when (value) {
            null -> JsonNull
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is List<*> -> JsonPrimitive(value.joinToString(",", "{", "}") { if (it is Number) "$it" else quoted(it.toString()) })
            is String, is UUID -> JsonPrimitive(value.toString())
            else -> error("No JSON for ${value::class}")
        }
    },
)

private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
