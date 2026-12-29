package com.iamginsley.barte.core.model

import com.iamginsley.barte.R
import java.util.Locale

/**
 * How someone wants to get money: a PayPal.me name and/or a bank account.
 * Visible to everyone who shares a group with them, so paying back needs no "where to?".
 */
data class PaymentDetails(
    /** The name behind paypal.me/, without the domain. */
    val paypal: String? = null,
    /** Upper case, without spaces. */
    val iban: String? = null,
    val accountHolder: String? = null,
) {
    val isEmpty: Boolean get() = paypal == null && iban == null

    /** paypal.me link with the amount filled in, e.g. https://paypal.me/annahuber/12.50EUR */
    fun paypalUrl(amountCents: Long, currency: String): String? =
        paypal?.let { "https://paypal.me/$it/${amountCents / 100}.${(amountCents % 100).toString().padStart(2, '0')}$currency" }
}

object PayPalMe {
    sealed interface Input {
        data object Empty : Input
        data object Invalid : Input
        data class Name(val name: String) : Input
    }

    /** Accepts "annahuber", "paypal.me/annahuber", "https://www.paypal.me/annahuber/" or "@annahuber". */
    fun parse(text: String): Input {
        var name = text.trim()
        if (name.isEmpty()) return Input.Empty
        for (prefix in listOf("https://", "http://", "www.", "paypal.me/", "@")) {
            if (name.startsWith(prefix, ignoreCase = true)) name = name.drop(prefix.length)
        }
        // A pasted link may carry an amount: paypal.me/annahuber/10EUR
        name = name.trimStart('/').substringBefore('/')
        val valid = name.length in 1..20 && name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        return if (valid) Input.Name(name) else Input.Invalid
    }
}

object Iban {
    /** Upper case without spaces, or null for empty input. Does not check validity. */
    fun compact(text: String): String? =
        text.uppercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '-' }.ifEmpty { null }

    /** Country code, check digits and the mod-97 checksum (ISO 13616). */
    fun isValid(iban: String): Boolean {
        if (!Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}").matches(iban)) return false
        val remainder = (iban.drop(4) + iban.take(4)).fold(0) { rest, char ->
            if (char in '0'..'9') (rest * 10 + (char - '0')) % 97 else (rest * 100 + (char - 'A') + 10) % 97
        }
        return remainder == 1
    }

    /** Groups of four for reading: "DE89 3704 0044 0532 0130 00". */
    fun formatted(iban: String): String = iban.chunked(4).joinToString(" ")
}

/**
 * A reminder for someone without the app: a message I send them myself, in my words.
 * (People with Barte get a push from the server instead, see `GroupRepository.remind`.)
 */
object Reminder {
    fun message(to: String, group: String, amount: String, paypal: String?): String {
        val text = tr(R.string.reminder_message, to, group, amount)
        return if (paypal == null) text else text + "\n" + tr(R.string.reminder_paypal, paypal)
    }
}
