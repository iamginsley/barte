package com.iamginsley.barte.core.service

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.iamginsley.barte.BuildConfig
import com.iamginsley.barte.core.repository.arguments
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/**
 * This phone's push token, stored with the signed-in account. Failures stay quiet: without push
 * everything else still works, and the next start tries again.
 */
class PushTokens(private val client: SupabaseClient, private val context: Context) {
    suspend fun register() {
        if (!Push.isConfigured || !Notifications.areEnabled(context) || client.auth.currentUserOrNull() == null) return
        val token = token() ?: return
        call("register_android_device", "p_token" to token, "p_language" to language())
    }

    /** Before signing out, so the next person on this phone doesn't get the previous one's notifications. */
    suspend fun unregister() {
        if (!Push.isConfigured) return
        call("unregister_android_device", "p_token" to (token() ?: return))
    }

    private suspend fun call(function: String, vararg values: Pair<String, Any?>) {
        try {
            client.postgrest.rpc(function, arguments(*values))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Offline or signed out; see above.
        }
    }

    private suspend fun token(): String? = suspendCancellableCoroutine { waiting ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { waiting.resume(if (it.isSuccessful) it.result else null) }
    }

    companion object {
        /**
         * The language the app shows (de or en) and the phone's region as a BCP 47 tag, e.g. "en-GB".
         * The server writes pushes in that language and formats amounts like the phone does.
         */
        fun language(locale: Locale = Locale.getDefault()): String {
            val language = if (locale.language == "en") "en" else "de"
            return if (locale.country.matches(Regex("[A-Z]{2}"))) "$language-${locale.country}" else language
        }
    }
}

/** Firebase Cloud Messaging, only in builds with a google-services.json (see build.gradle.kts). */
object Push {
    val isConfigured: Boolean get() = BuildConfig.FIREBASE_APP_ID.isNotEmpty()

    fun start(context: Context) {
        if (!isConfigured) return
        FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .build(),
        )
    }
}
