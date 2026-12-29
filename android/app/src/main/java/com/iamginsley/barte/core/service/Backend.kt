package com.iamginsley.barte.core.service

import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.tr
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * The Nhost project (Frankfurt), the same one as the iPhone app. Subdomain and region are public:
 * every request names them anyway.
 */
object Backend {
    private const val SUBDOMAIN = "uenqaayyhyrekjhojdwn"
    private const val REGION = "eu-central-1"

    /** Fields a newer server adds don't break older apps. */
    val json = Json { ignoreUnknownKeys = true }

    /** `https://<subdomain>.<service>.<region>.nhost.run/v1/<path>` */
    fun url(service: String, path: String = ""): String =
        "https://$SUBDOMAIN.$service.$REGION.nhost.run/v1" + if (path.isEmpty()) "" else "/$path"
}

/** Errors with a message for the UI, in the device language. Server errors carry the hint the SQL functions raise. */
sealed class BarteException : Exception() {
    data object NotSignedIn : BarteException() {
        private fun readResolve(): Any = NotSignedIn
    }

    data object Offline : BarteException() {
        private fun readResolve(): Any = Offline
    }

    data class Server(val hint: String?) : BarteException()

    val text: String
        get() = tr(
            when (this) {
                NotSignedIn -> R.string.error_not_signed_in
                Offline -> R.string.error_offline
                is Server -> when (hint) {
                    "invalid_code" -> R.string.error_invalid_code
                    "member_taken" -> R.string.error_member_taken
                    "member_involved" -> R.string.error_member_involved
                    "member_linked" -> R.string.error_member_linked
                    "currency_locked" -> R.string.error_currency_locked
                    "open_balance" -> R.string.error_open_balance
                    "open_balances" -> R.string.error_open_balances
                    "reminded_recently" -> R.string.error_reminded_recently
                    "nothing_owed", "invalid_amount" -> R.string.error_nothing_owed
                    "no_app" -> R.string.error_no_app
                    "not_member" -> R.string.error_not_member
                    "unknown_member", "member_not_found" -> R.string.error_unknown_member
                    "empty_name" -> R.string.error_empty_name
                    "invalid_split" -> R.string.error_invalid_split
                    "invalid_paypal" -> R.string.error_invalid_paypal
                    "invalid_iban" -> R.string.error_invalid_iban
                    "not_signed_in" -> R.string.error_not_signed_in
                    else -> R.string.error_default
                }
            },
        )

    companion object {
        /** Turns any thrown error into one the UI can show. */
        fun from(error: Throwable): BarteException = when (error) {
            is BarteException -> error
            is IOException -> Offline
            else -> Server(null)
        }
    }
}
