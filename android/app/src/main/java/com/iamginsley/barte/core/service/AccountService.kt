package com.iamginsley.barte.core.service

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.iamginsley.barte.BuildConfig
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.tr
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/** Who is signed in on this phone, and the way in and out. */
interface AccountService {
    /** The signed-in person, or null when nobody is. Emits nothing until that is known. */
    val userId: Flow<UUID?>

    /** Opens the sign-in sheet; [activity] is the screen it appears on. */
    suspend fun signIn(activity: Context): SignInResult

    /** Only this phone; other devices stay signed in. */
    suspend fun signOut(context: Context)

    /** The same account also signs in with Apple, so an iPhone still knows about it. */
    fun usesApple(): Boolean
}

sealed interface SignInResult {
    data class SignedIn(val givenName: String?) : SignInResult

    /** Closing the sheet is a choice, not an error. */
    data object Canceled : SignInResult
    data class Failed(val message: String) : SignInResult
}

/**
 * Sign in with Google through Credential Manager: the system sheet hands over an ID token, Supabase
 * checks it against the Google provider and creates or opens the account. A random nonce ties the
 * token to this sign-in, so it cannot be replayed.
 */
class SupabaseAccountService(private val client: SupabaseClient) : AccountService {
    override val userId: Flow<UUID?> = client.auth.sessionStatus.transform { status ->
        when (status) {
            SessionStatus.Initializing -> Unit
            is SessionStatus.Authenticated -> emit(status.session.user?.id ?: storedUser())
            // Offline with an expired token: a stored session still counts as signed in.
            is SessionStatus.RefreshFailure -> emit(storedUser())
            is SessionStatus.NotAuthenticated -> emit(null)
        }
    }.distinctUntilChanged().map { id -> id?.let(UUID::fromString) }

    private suspend fun storedUser(): String? = client.auth.sessionManager.loadSessionOrNull()?.user?.id

    override suspend fun signIn(activity: Context): SignInResult {
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isEmpty()) return SignInResult.Failed(tr(R.string.sign_in_not_configured))
        val rawNonce = ByteArray(32).also(SecureRandom()::nextBytes).hex()
        val option = GetSignInWithGoogleOption.Builder(serverClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setNonce(MessageDigest.getInstance("SHA-256").digest(rawNonce.toByteArray()).hex())
            .build()
        return try {
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val answer = CredentialManager.create(activity).getCredential(activity, request)
            val google = GoogleIdTokenCredential.createFrom(answer.credential.data)
            client.auth.signInWith(IDToken) {
                idToken = google.idToken
                provider = Google
                nonce = rawNonce
            }
            SignInResult.SignedIn(google.givenName)
        } catch (error: CancellationException) {
            throw error
        } catch (_: GetCredentialCancellationException) {
            SignInResult.Canceled
        } catch (_: NoCredentialException) {
            SignInResult.Failed(tr(R.string.sign_in_no_account))
        } catch (_: GetCredentialException) {
            SignInResult.Failed(tr(R.string.sign_in_failed))
        } catch (_: GoogleIdTokenParsingException) {
            SignInResult.Failed(tr(R.string.sign_in_failed))
        } catch (error: Exception) {
            val offline = BarteException.from(error) == BarteException.Offline
            SignInResult.Failed(tr(if (offline) R.string.error_offline else R.string.sign_in_failed))
        }
    }

    override suspend fun signOut(context: Context) {
        // The server may be out of reach, or the account just deleted: this phone forgets it either way.
        runCatching { client.auth.signOut(SignOutScope.LOCAL) }.onFailure { client.auth.clearSession() }
        try {
            // So the next sign-in asks which Google account to use.
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // Nothing stored, nothing to clear.
        }
    }

    override fun usesApple(): Boolean =
        client.auth.currentUserOrNull()?.identities.orEmpty().any { it.provider == "apple" }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
