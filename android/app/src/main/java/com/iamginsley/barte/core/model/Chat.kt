package com.iamginsley.barte.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** One message in a group's chat. Messages can't be edited; deleting one leaves a placeholder for everyone. */
data class ChatMessage(
    val id: UUID,
    /** The author's member row in the group, for the name. Null once that member was removed. */
    val memberId: UUID?,
    val authorId: UUID,
    /** Null once deleted. */
    val body: String?,
    /** The expense it is about, if any. */
    val expenseId: UUID?,
    val createdAt: Instant,
    val deletedAt: Instant? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null

    companion object {
        const val MAX_LENGTH = 2000

        /** What `send_message` accepts: trimmed, 1–2000 characters. */
        fun cleaned(text: String): String? = text.trim().take(MAX_LENGTH).ifEmpty { null }
    }
}

/** A message on its way to the server, or one that didn't make it. */
data class OutgoingMessage(val message: ChatMessage, val failed: Boolean)

/**
 * The chat as it is shown: messages and the group's history in one stream, by day.
 * History entries sit between the messages, so a question lands right below the change it is about.
 */
object ChatTimeline {
    enum class Delivery { Sent, Sending, Failed }

    sealed interface Entry {
        val key: String

        data class Day(val title: String) : Entry {
            override val key get() = "day-$title"
        }

        data class Bubble(
            val message: ChatMessage,
            val isMine: Boolean,
            val delivery: Delivery,
            /** First of a run from the same person: shows their name. */
            val startsRun: Boolean,
            /** Last of a run: shows the avatar and the time. */
            val endsRun: Boolean,
        ) : Entry {
            override val key get() = message.id.toString()
        }

        data class Event(val event: GroupEvent) : Entry {
            override val key get() = event.id.toString()
        }
    }

    /** Messages from one person within this time form a run. */
    private val RUN_GAP: Duration = Duration.ofMinutes(5)

    private class Item(val at: Instant, val message: ChatMessage?, val delivery: Delivery, val event: GroupEvent?) {
        val day: LocalDate = Dates.day(at)

        fun continues(other: Item?): Boolean =
            message != null && other?.message != null && other.message.authorId == message.authorId &&
                other.day == day && Duration.between(at, other.at).abs() <= RUN_GAP
    }

    fun entries(
        messages: List<ChatMessage>,
        outbox: List<OutgoingMessage>,
        events: List<GroupEvent>,
        userId: UUID?,
        today: LocalDate = LocalDate.now(),
    ): List<Entry> {
        val sent = messages.mapTo(HashSet()) { it.id }
        val items = buildList {
            messages.mapTo(this) { Item(it.createdAt, it, Delivery.Sent, null) }
            outbox.filter { it.message.id !in sent }.mapTo(this) {
                Item(it.message.createdAt, it.message, if (it.failed) Delivery.Failed else Delivery.Sending, null)
            }
            events.mapTo(this) { Item(it.createdAt, null, Delivery.Sent, it) }
        }.sortedBy { it.at }

        return buildList {
            var lastDay: LocalDate? = null
            items.forEachIndexed { index, item ->
                if (item.day != lastDay) add(Entry.Day(Dates.heading(item.day, today)))
                lastDay = item.day
                item.event?.let { add(Entry.Event(it)) }
                item.message?.let {
                    add(
                        Entry.Bubble(
                            message = it, isMine = it.authorId == userId, delivery = item.delivery,
                            startsRun = !item.continues(items.getOrNull(index - 1)),
                            endsRun = !item.continues(items.getOrNull(index + 1)),
                        ),
                    )
                }
            }
        }
    }
}
