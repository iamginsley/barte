package com.iamginsley.barte.core.model

import android.text.format.DateFormat
import com.iamginsley.barte.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAccessor
import java.util.Locale

/** Days and times the way this phone writes them. "Today" always comes from the phone, never the server. */
object Dates {
    /** Parts of a date in no particular order; the system knows the order and punctuation of each language. */
    private fun format(value: TemporalAccessor, skeleton: String): String {
        val locale = Locale.getDefault()
        // Null in unit tests, which run in German without Android.
        val pattern: String? = DateFormat.getBestDateTimePattern(locale, skeleton)
        return DateTimeFormatter.ofPattern(pattern ?: GERMAN.getValue(skeleton), locale).format(value)
    }

    private val GERMAN = mapOf(
        "dMMM" to "d. MMM", "dMMMy" to "d. MMM y", "MMMM" to "LLLL", "MMMMy" to "LLLL y",
        "EEEEdMMMM" to "EEEE, d. MMMM", "dMMMMy" to "d. MMMM y",
    )

    fun day(instant: Instant): LocalDate = instant.atZone(ZoneId.systemDefault()).toLocalDate()

    /** "7. Nov." */
    fun short(day: LocalDate): String = format(day, "dMMM")

    /** "7. Nov.", with the year only when it isn't this one. */
    fun shortWithYear(day: LocalDate, today: LocalDate = LocalDate.now()): String =
        format(day, if (day.year == today.year) "dMMM" else "dMMMy")

    /** "November", with the year only when it isn't this one. */
    fun month(day: LocalDate, today: LocalDate = LocalDate.now()): String =
        format(day, if (day.year == today.year) "MMMM" else "MMMMy")

    /** "Heute", "Gestern", "Samstag, 7. November" or "7. November 2025". */
    fun heading(day: LocalDate, today: LocalDate = LocalDate.now()): String = when {
        day == today -> tr(R.string.today)
        day == today.minusDays(1) -> tr(R.string.yesterday)
        day.year == today.year -> format(day, "EEEEdMMMM")
        else -> format(day, "dMMMMy")
    }

    /** "18:05" or "6:05 PM". */
    fun time(instant: Instant): String {
        val time: LocalTime = instant.atZone(ZoneId.systemDefault()).toLocalTime()
        return DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).withLocale(Locale.getDefault()).format(time)
    }

    /** "22. Dez. 2026, 19:05". */
    fun moment(instant: Instant): String = format(day(instant), "dMMMy") + ", " + time(instant)

    /** A stored day ("2026-11-04"); null for anything else. */
    fun parseDay(text: String?): LocalDate? = try {
        text?.let(LocalDate::parse)
    } catch (_: DateTimeParseException) {
        null
    }
}
