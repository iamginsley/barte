package com.iamginsley.barte.core.service

import android.content.SharedPreferences
import androidx.core.content.edit
import com.iamginsley.barte.core.model.UuidSerializer
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID

/** What stays on the phone between starts: the rotating refresh token and whose it is. */
@Serializable
data class StoredSession(val refreshToken: String, @Serializable(UuidSerializer::class) val userId: UUID)

interface SessionStore {
    var session: StoredSession?
}

/** In the app's private storage, which is left out of backups (see the manifest). */
class PreferencesSessionStore(private val store: SharedPreferences) : SessionStore {
    override var session: StoredSession?
        get() = store.getString("session", null)?.let { runCatching { Backend.json.decodeFromString<StoredSession>(it) }.getOrNull() }
        set(value) = store.edit { if (value == null) remove("session") else putString("session", Backend.json.encodeToString(value)) }
}

/**
 * Sign-in state against Nhost Auth: Google's ID token in, a short-lived access token (for GraphQL)
 * and a rotating refresh token out. Access tokens live in memory only.
 */
class NhostSession(private val http: Http, private val store: SessionStore, private val now: () -> Instant = Instant::now) {
    @Serializable
    private data class Session(
        val accessToken: String,
        val accessTokenExpiresIn: Long,
        val refreshToken: String,
        val user: User? = null,
    ) {
        @Serializable
        data class User(@Serializable(UuidSerializer::class) val id: UUID)
    }

    @Serializable
    private data class SignInAnswer(val session: Session? = null)

    private var stored: StoredSession? = store.session
    private var accessToken: String? = null
    private var expiresAt: Instant = Instant.EPOCH
    private val refreshing = Mutex()

    /** A stored refresh token counts as signed in, also offline. It is checked on first use. */
    private val current = MutableStateFlow(stored?.userId)
    val userId: StateFlow<UUID?> = current.asStateFlow()

    /** [nonce] is the raw value whose SHA-256 went to Google; Nhost Auth hashes and compares it. */
    suspend fun signIn(googleIdToken: String, nonce: String) {
        val body = buildJsonObject {
            put("provider", "google")
            put("idToken", googleIdToken)
            put("nonce", nonce)
        }
        val session = Backend.json.decodeFromString<SignInAnswer>(post("signin/idtoken", body)).session
        val user = session?.user ?: throw BarteException.Server(null)
        apply(session, user.id)
    }

    /** A valid access token, refreshed when it is about to expire. Several callers share one refresh. */
    suspend fun validAccessToken(): String = refreshing.withLock {
        accessToken?.takeIf { expiresAt.isAfter(now().plusSeconds(30)) } ?: refresh()
    }

    /** After the server rejected a token that looked valid here (clock skew, revoked key). */
    fun invalidateAccessToken() {
        accessToken = null
    }

    private suspend fun refresh(): String {
        val old = stored ?: throw BarteException.NotSignedIn
        // The server swaps the refresh token for a new one. Leaving a screen halfway must not lose it.
        return withContext(NonCancellable) {
            try {
                val session = Backend.json.decodeFromString<Session>(post("token", buildJsonObject { put("refreshToken", old.refreshToken) }))
                // Signed out while this was on its way.
                if (stored != old) throw BarteException.NotSignedIn
                apply(session, session.user?.id ?: old.userId)
                session.accessToken
            } catch (error: HttpException) {
                if (!error.isUnauthorized) throw error
                // The refresh token expired or the account is gone: back to the sign-in screen.
                signOutLocally()
                throw BarteException.NotSignedIn
            }
        }
    }

    /** Ends the session on the server too, so the refresh token can't be used again. */
    suspend fun signOut() {
        val session = stored
        if (session != null) {
            runCatching {
                http.post(Backend.url("auth", "signout"), buildJsonObject { put("refreshToken", session.refreshToken) }.toString(), validAccessToken())
            }
        }
        signOutLocally()
    }

    private fun signOutLocally() {
        stored = null
        store.session = null
        accessToken = null
        expiresAt = Instant.EPOCH
        current.value = null
    }

    private fun apply(session: Session, userId: UUID) {
        stored = StoredSession(session.refreshToken, userId).also { store.session = it }
        accessToken = session.accessToken
        expiresAt = now().plusSeconds(session.accessTokenExpiresIn)
        current.value = userId
    }

    private suspend fun post(path: String, body: JsonObject): String {
        val answer = http.post(Backend.url("auth", path), body.toString())
        if (!answer.isSuccess) throw HttpException(answer.status)
        return answer.body
    }
}

class HttpException(val status: Int) : Exception("HTTP $status") {
    val isUnauthorized: Boolean get() = status == 400 || status == 401 || status == 403
}
