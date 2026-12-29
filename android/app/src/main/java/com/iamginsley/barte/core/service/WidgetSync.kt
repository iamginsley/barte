package com.iamginsley.barte.core.service

import android.content.Context
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.UuidSerializer
import com.iamginsley.barte.widget.BalanceWidget
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.abs

/**
 * What the widget shows, written by the app. The widget never talks to the server itself: it shows
 * the state from the last time the app had fresh data.
 */
@Serializable
data class WidgetSnapshot(
    /** Non-zero totals, largest first. */
    val totals: List<Total>,
    /** Groups where I get or owe something, largest first; at most 4. */
    val groups: List<Group>,
) {
    /** My balance across all groups in one currency: positive means I get money. */
    @Serializable
    data class Total(val currency: String, val cents: Long)

    @Serializable
    data class Group(
        @Serializable(UuidSerializer::class) val id: UUID,
        val name: String,
        /** Position in CardColor. */
        val color: Int,
        val currency: String,
        val balance: Long,
    )

    companion object {
        fun of(groups: List<SplitGroup>, userId: UUID?): WidgetSnapshot {
            // Closed groups are put away; the widget shows only what is still going on.
            val open = groups.filterNot { it.isClosed }
                .map { Group(it.id, it.name, it.color.ordinal, it.currency, it.balance(it.me(userId))) }
                .filter { it.balance != 0L }
            val totals = open.groupBy { it.currency }
                .map { (currency, inCurrency) -> Total(currency, inCurrency.sumOf { it.balance }) }
                .filter { it.cents != 0L }
                .sortedWith(compareByDescending<Total> { abs(it.cents) }.thenBy { it.currency })
            val largest = open.sortedWith(compareByDescending<Group> { abs(it.balance) }.thenBy { it.name })
            return WidgetSnapshot(totals, largest.take(4))
        }
    }
}

object WidgetSync {
    private const val KEY = "snapshot"
    private fun store(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

    fun read(context: Context): WidgetSnapshot? = store(context).getString(KEY, null)?.let {
        runCatching { Backend.json.decodeFromString<WidgetSnapshot>(it) }.getOrNull()
    }

    /** Null after signing out. Live updates reload often, so the widget only wakes when something it shows changed. */
    suspend fun write(context: Context, snapshot: WidgetSnapshot?) {
        if (read(context) == snapshot) return
        store(context).edit { if (snapshot == null) remove(KEY) else putString(KEY, Backend.json.encodeToString(snapshot)) }
        BalanceWidget().updateAll(context)
    }
}
