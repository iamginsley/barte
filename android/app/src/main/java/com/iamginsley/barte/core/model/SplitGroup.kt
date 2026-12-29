package com.iamginsley.barte.core.model

import com.iamginsley.barte.R
import java.time.Instant
import java.util.UUID

/** Card colors a group can have. Stored as an index, so the order must never change. */
enum class CardColor(val title: Int) {
    Blue(R.string.color_blue),
    Indigo(R.string.color_indigo),
    Purple(R.string.color_purple),
    Pink(R.string.color_pink),
    Red(R.string.color_red),
    Orange(R.string.color_orange),
    Green(R.string.color_green),
    Teal(R.string.color_teal),
    Graphite(R.string.color_graphite);

    companion object {
        fun of(index: Int): CardColor = entries.getOrElse(index) { Blue }
    }
}

/** A group of people sharing expenses, as the UI sees it. */
data class SplitGroup(
    val id: UUID,
    val name: String,
    val currency: String,
    val color: CardColor,
    val createdAt: Instant,
    /** Ordered by when they joined the group. */
    val members: List<Member>,
    /** Newest first. */
    val expenses: List<Expense>,
    val inviteCode: String = "",
    /** Set when someone put the group away; any change to its expenses opens it again. */
    val closedAt: Instant? = null,
    /** Expenses someone changed after entering them (from the history), shown as "bearbeitet". */
    val editedExpenseIds: Set<UUID> = emptySet(),
    /** Chat messages from others this person hasn't seen yet. */
    val unreadMessages: Int = 0,
    /** No pushes for this group's chat. */
    val chatMuted: Boolean = false,
) {
    val isClosed: Boolean get() = closedAt != null

    val closedDateText: String? get() = closedAt?.let { Dates.shortWithYear(Dates.day(it)) }

    val balances: Map<UUID, Long> by lazy { Balances.compute(members.map { it.id }, expenses) }

    fun balance(memberId: UUID?): Long = memberId?.let { balances[it] } ?: 0

    val transfers: List<Transfer> by lazy { Settlement.transfers(balances) }

    val isSettled: Boolean get() = balances.values.all { it == 0L }

    /** Sum of real expenses, without paybacks. */
    val totalSpent: Long get() = expenses.filterNot { it.isSettlement }.sumOf { it.amountCents }

    fun member(id: UUID?): Member? = members.firstOrNull { it.id == id }

    /** The member linked to this person. */
    fun me(userId: UUID?): UUID? = userId?.let { user -> members.firstOrNull { it.userId == user }?.id }

    /** More than one person uses the app in this group. */
    val isShared: Boolean get() = members.count { it.usesApp } > 1

    /** Nobody deletes a group. The last person with the app takes it along when leaving. */
    fun leavingDeletes(userId: UUID?): Boolean = userId != null && members.none { it.usesApp && it.userId != userId }

    /** Nobody walks away from open amounts while others with the app are still in (the server checks too). */
    fun canLeave(userId: UUID?): Boolean = leavingDeletes(userId) || balance(me(userId)) == 0L

    fun name(id: UUID?, me: UUID?): String =
        if (id != null && id == me) tr(R.string.you) else member(id)?.name ?: tr(R.string.unknown)

    /** Whether a member appears in any expense (then they cannot be removed). */
    fun isInvolved(memberId: UUID): Boolean = expenses.any { it.payerId == memberId || memberId in it.participantIds }
}
