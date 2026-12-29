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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

// Rows and documents as the server sends them, and how they become models.

private typealias Id = @Serializable(UuidSerializer::class) UUID
private typealias Time = @Serializable(InstantSerializer::class) Instant

/** One group as `my_groups()` returns it. */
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
    @SerialName("edited_expense_ids") val editedExpenseIds: List<Id>,
    @SerialName("unread_messages") val unreadMessages: Int,
    @SerialName("chat_muted") val chatMuted: Boolean,
) {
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
        @SerialName("participant_ids") val participantIds: List<Id>,
        @SerialName("is_settlement") val isSettlement: Boolean,
        @SerialName("split_kind") val splitKind: String,
        @SerialName("split_values") val splitValues: List<Long>?,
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
        inviteCode = inviteCode, closedAt = closedAt, editedExpenseIds = editedExpenseIds.toSet(),
        unreadMessages = unreadMessages, chatMuted = chatMuted,
    )
}

@Serializable
internal data class PaymentRow(
    @SerialName("user_id") val userId: Id,
    val paypal: String?,
    val iban: String?,
    @SerialName("account_holder") val accountHolder: String?,
) {
    fun details() = PaymentDetails(paypal, iban, accountHolder)

    companion object {
        const val COLUMNS = "user_id, paypal, iban, account_holder"
    }
}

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
        const val COLUMNS = "id, kind, actor_id, actor_name, subject_id, old, new, created_at"
    }
}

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
        const val COLUMNS = "id, member_id, author_id, body, expense_id, created_at, deleted_at"
    }
}
