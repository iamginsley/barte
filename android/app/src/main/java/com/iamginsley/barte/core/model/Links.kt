package com.iamginsley.barte.core.model

import com.iamginsley.barte.R
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import java.util.UUID

private fun parse(text: String): URI? = try {
    URI(text.trim())
} catch (_: URISyntaxException) {
    null
}

private fun uuid(text: String?): UUID? = try {
    // UUID.fromString accepts shortened forms, so insist on the full length.
    text?.takeIf { it.length == 36 }?.let(UUID::fromString)
} catch (_: IllegalArgumentException) {
    null
}

/**
 * barte://group/<id> opens a group, barte://group/<id>/chat its chat and barte://group/<id>/settle
 * settle-up (reminders); used by notifications and the widget. The same links as on the iPhone.
 */
object BarteLink {
    const val HOME = "barte://home"

    fun group(id: UUID): String = "barte://group/$id"
    fun chat(id: UUID): String = group(id) + "/chat"
    fun settle(id: UUID): String = group(id) + "/settle"

    private fun path(link: String): List<String>? =
        parse(link)?.takeIf { it.scheme == "barte" && it.host == "group" }?.path?.split('/')?.filter { it.isNotEmpty() }

    fun groupId(link: String): UUID? = uuid(path(link)?.firstOrNull())
    fun opensChat(link: String): Boolean = groupId(link) != null && path(link)?.getOrNull(1) == "chat"
    fun opensSettle(link: String): Boolean = groupId(link) != null && path(link)?.getOrNull(1) == "settle"
}

/**
 * Invite links and codes. A link opens a small web page that hands the code to the app
 * (`barte://join/<code>`), so it works in every messenger, also for friends without the app yet.
 */
object InviteLink {
    private const val HOST = "iamginsley.github.io"
    private const val PATH = "/barte/join/"

    fun url(code: String): String = "https://$HOST$PATH?c=$code"

    fun message(groupName: String, code: String): String = tr(R.string.invite_message, groupName, code)

    /** The code from `barte://join/ABCD2345` or the web link. */
    fun code(link: String): String? {
        val uri = parse(link) ?: return null
        if (uri.scheme == "barte" && uri.host == "join") return clean(uri.path.orEmpty())
        if (uri.scheme == "https" && uri.host == HOST && uri.path.orEmpty().startsWith(PATH)) {
            val value = uri.query.orEmpty().split('&').firstOrNull { it.startsWith("c=") } ?: return null
            return clean(value.removePrefix("c="))
        }
        return null
    }

    /** Upper-cases and strips spaces and dashes. Accepts a pasted link as well. */
    fun normalize(text: String): String? = code(text) ?: clean(text)

    private fun clean(text: String): String? {
        val code = text.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        return code.takeIf { it.length in 6..12 && it.all { char -> char.code < 128 } }
    }

    /** "SKI2FUN7" → "SKI2 FUN7", easier to read out loud. */
    fun spaced(code: String): String = if (code.length == 8) "${code.take(4)} ${code.drop(4)}" else code
}

/** Public pages on GitHub Pages, in the language the app shows. */
object Legal {
    const val CONTACT = "dominik.gintsberger@outlook.de"

    /** The app has German and English texts; every other language falls back to German. */
    val language: String get() = if (Locale.getDefault().language == "en") "en" else "de"

    val privacyPolicy: String
        get() = "https://iamginsley.github.io/barte/" + if (language == "en") "privacy" else "datenschutz"
}
