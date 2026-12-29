package com.iamginsley.barte.core.repository

import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.InstantSerializer
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.model.UuidSerializer
import com.iamginsley.barte.core.model.idOrder
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import java.time.Instant
import java.util.UUID

// Rows and documents as the server sends them, and how they become models.

private typealias Id = @Serializable(UuidSerializer::class) UUID
private typealias Time = @Serializable(InstantSerializer::class) Instant

/** Postgres arrays as Hasura returns them: JSON arrays, or the text literal `{a,b}` on older setups. */
internal abstract class PgArraySerializer<T>(item: KSerializer<T>) : JsonTransformingSerializer<List<T>>(ListSerializer(item)) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonPrimitive || !element.isString) return element
        val items = element.content.trim('{', '}').split(',').filter { it.isNotEmpty() }
        // Unquoted, so that numbers are read as numbers; ids accept both.
        return JsonArray(items.map { JsonPrimitive(it.trim('"')) })
    }
}

internal object UuidArraySerializer : PgArraySerializer<UUID>(UuidSerializer)
internal object LongArraySerializer : PgArraySerializer<Long>(Long.serializer())

@Serializable
internal data class GroupsAnswer(val groups: List<GroupDocument>)

/** One group with everything the app shows about it. */
@Serializable
internal data class GroupDocument(
    val id: Id,
    val name: String,
    val currency: String,
    val color: Int,
    @SerialName("invite_code") val inviteCode: String,
    @SerialName("created_at") val createdAt: Time,
    @SerialName("closed_at") val closedAt: Time?,
    val members: List<MemberRow>,
    val expenses: List<ExpenseRow>,
    /** Edits only, for "bearbeitet". */
    val events: List<EditedRow>,
    @SerialName("unread_messages") val unreadMessages: Int?,
    /** Only this person's own row, if any. */
    @SerialName("chat_states") val chatStates: List<ChatStateRow>?,
) {
    companion object {
        const val FIELDS = """
            id name currency color invite_code created_at closed_at
            members { id name user_id created_at }
            expenses { id title amount_cents spent_on payer_id participant_ids is_settlement split_kind split_values created_at }
            events(where: { kind: { _eq: "expense_changed" } }) { subject_id }
            unread_messages
            chat_states { muted }
        """
    }

    @Serializable
    internal data class EditedRow(@SerialName("subject_id") val subjectId: Id?)

    @Serializable
    internal data class ChatStateRow(val muted: Boolean)

    @Serializable
    internal data class MemberRow(
        val id: Id,
        val name: String,
        @SerialName("user_id") val userId: Id?,
        @SerialName("created_at") val createdAt: Time,
    )

    @Serializable
    internal data class ExpenseRow(
        val id: Id,
        val title: String,
        @SerialName("amount_cents") val amountCents: Long,
        @SerialName("spent_on") val spentOn: String,
        @SerialName("payer_id") val payerId: Id,
        @SerialName("participant_ids") @Serializable(UuidArraySerializer::class) val participantIds: List<UUID>,
        @SerialName("is_settlement") val isSettlement: Boolean,
        @SerialName("split_kind") val splitKind: String,
        @SerialName("split_values") @Serializable(LongArraySerializer::class) val splitValues: List<Long>?,
        @SerialName("created_at") val createdAt: Time,
    ) {
        fun expense() = Expense(
            id = id, title = title, amountCents = amountCents, date = Dates.parseDay(spentOn) ?: Dates.day(createdAt),
            payerId = payerId, participantIds = participantIds, isSettlement = isSettlement,
            split = SplitMode.of(splitKind, splitValues, participantIds),
        )
    }

    fun group() = SplitGroup(
        id = id, name = name, currency = currency, color = CardColor.of(color), createdAt = createdAt,
        members = members.sortedWith(compareBy<MemberRow> { it.createdAt }.thenBy(idOrder) { it.id }).map { Member(it.id, it.name, it.userId) },
        expenses = expenses.map { it to it.expense() }
            .sortedWith(compareByDescending<Pair<ExpenseRow, Expense>> { it.second.date }.thenByDescending { it.first.createdAt })
            .map { it.second },
        inviteCode = inviteCode, closedAt = closedAt,
        editedExpenseIds = events.mapNotNull { it.subjectId }.toSet(), unreadMessages = unreadMessages ?: 0,
        chatMuted = chatStates?.firstOrNull()?.muted == true,
    )
}

@Serializable
internal data class PaymentsAnswer(@SerialName("payment_details") val rows: List<PaymentRow>)

@Serializable
internal data class PaymentRow(
    @SerialName("user_id") val userId: Id,
    val paypal: String?,
    val iban: String?,
    @SerialName("account_holder") val accountHolder: String?,
) {
    fun details() = PaymentDetails(paypal, iban, accountHolder)

    companion object {
        const val FIELDS = "user_id paypal iban account_holder"
    }
}

@Serializable
internal data class HistoryAnswer(@SerialName("group_events") val rows: List<EventRow>)

@Serializable
internal data class EventRow(
    val id: Id,
    val kind: String,
    @SerialName("actor_id") val actorId: Id?,
    @SerialName("actor_name") val actorName: String?,
    @SerialName("subject_id") val subjectId: Id?,
    val old: GroupEvent.Snapshot?,
    val new: GroupEvent.Snapshot?,
    @SerialName("created_at") val createdAt: Time,
) {
    fun event() = GroupEvent(id, GroupEvent.Kind.of(kind), actorId, actorName, subjectId, old, new, createdAt)

    companion object {
        const val FIELDS = "id kind actor_id actor_name subject_id old new created_at"
    }
}

@Serializable
internal data class ChatAnswer(@SerialName("chat_messages") val rows: List<MessageRow>)

@Serializable
internal data class MessageRow(
    val id: Id,
    @SerialName("member_id") val memberId: Id?,
    @SerialName("author_id") val authorId: Id,
    val body: String?,
    @SerialName("expense_id") val expenseId: Id?,
    @SerialName("created_at") val createdAt: Time,
    @SerialName("deleted_at") val deletedAt: Time?,
) {
    fun message() = ChatMessage(id, memberId, authorId, body, expenseId, createdAt, deletedAt)

    companion object {
        const val FIELDS = "id member_id author_id body expense_id created_at deleted_at"
    }
}
