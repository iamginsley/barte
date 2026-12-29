package com.iamginsley.barte.core.demo

import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.GroupEvent.Kind
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.model.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Sample groups for screenshots and tests, the same as in the iPhone app's demo. Debug builds only. */
object DemoData {
    val userId: UUID = UUID.fromString("d0d0d0d0-0000-4000-8000-000000000001")
    const val ME = "Dominik"
    const val INVITE_CODE = "SKI2FUN7"
    const val OTHER_INVITE_CODE = "KROATIEN"

    private fun day(daysAgo: Int): LocalDate = LocalDate.now().minusDays(daysAgo.toLong())

    /** A moment that many minutes after the start of a day. */
    private fun LocalDate.at(minutes: Long): Instant = atStartOfDay(ZoneId.systemDefault()).toInstant().plusSeconds(minutes * 60)

    fun groups(): List<SplitGroup> = listOf(
        group(tr(R.string.demo_ski_trip), CardColor.Blue, "EUR", listOf(ME, "Anna", "Ben", "Clara", "David"), setOf("Anna", "Ben"), 10, INVITE_CODE) {
            add(R.string.demo_fuel, 8900, "Clara", 2)
            add(R.string.demo_taxi, 4500, "David", 4, listOf("Ben", "David"))
            add(R.string.demo_pizza, 9850, "Clara", 5, listOf(ME, "Anna", "Clara"))
            add(R.string.demo_hut, 6200, ME, 6, listOf(ME, "Ben", "David"))
            add(R.string.demo_dinner, 21000, "David", 7, shares = mapOf(ME to 1, "Anna" to 1, "Ben" to 2, "Clara" to 1, "David" to 2))
            add(R.string.demo_groceries, 18640, "Ben", 8)
            add(R.string.demo_ski_passes, 114_000, "Anna", 8)
            add(R.string.demo_ski_school, 36000, "Ben", 8, listOf("Ben", "Clara"), exact = mapOf("Ben" to 24000, "Clara" to 12000))
            add(R.string.demo_chalet, 120_000, ME, 9)
        },
        group(tr(R.string.demo_flat), CardColor.Indigo, "EUR", listOf(ME, "Lena", "Max"), setOf("Lena", "Max"), 20) {
            settle(2000, "Max", "Lena", 3)
            add(R.string.demo_cleaning, 2315, ME, 6)
            add(R.string.demo_internet, 3999, "Max", 12)
            add(R.string.demo_power, 8400, "Lena", 16)
        },
        group("London", CardColor.Pink, "GBP", listOf(ME, "Sophie"), emptySet(), 25) {
            add(R.string.demo_fish_and_chips, 2850, ME, 19)
            add(R.string.demo_tube, 3260, ME, 20)
            add(R.string.demo_hotel, 42000, "Sophie", 21)
        },
        group(tr(R.string.demo_pizza_nights), CardColor.Orange, "EUR", listOf(ME, "Jonas", "Mia"), setOf("Jonas"), 40) {
            settle(2483, "Mia", "Jonas", 29)
            settle(2483, ME, "Jonas", 29)
            add(R.string.demo_pizzeria, 7450, "Jonas", 30)
        }.copy(closedAt = day(28).at(20 * 60)),
    )

    private class Expenses(private val ids: Map<String, UUID>) {
        val all = mutableListOf<Expense>()

        fun add(
            title: Int, cents: Long, payer: String, daysAgo: Int, people: List<String> = ids.keys.toList(),
            shares: Map<String, Long>? = null, exact: Map<String, Long>? = null,
        ) {
            val split = shares?.let { SplitMode.Shares(it.mapKeys { (name, _) -> ids.getValue(name) }) }
                ?: exact?.let { SplitMode.Exact(it.mapKeys { (name, _) -> ids.getValue(name) }) } ?: SplitMode.Equal
            all += Expense(UUID.randomUUID(), tr(title), cents, day(daysAgo), ids.getValue(payer), people.map(ids::getValue), split = split)
        }

        fun settle(cents: Long, from: String, to: String, daysAgo: Int) {
            all += Expense(UUID.randomUUID(), "Ausgleich", cents, day(daysAgo), ids.getValue(from), listOf(ids.getValue(to)), isSettlement = true)
        }
    }

    private fun group(
        name: String, color: CardColor, currency: String, names: List<String>, appUsers: Set<String>, daysAgo: Int,
        code: String = "DEMO2345", expenses: Expenses.() -> Unit,
    ): SplitGroup {
        val members = names.map { Member(UUID.randomUUID(), it, if (it == ME) userId else if (it in appUsers) UUID.randomUUID() else null) }
        return SplitGroup(
            id = UUID.randomUUID(), name = name, currency = currency, color = color, createdAt = day(daysAgo).at(0), members = members,
            expenses = Expenses(members.associate { it.name to it.id }).apply(expenses).all, inviteCode = code,
        )
    }

    fun snapshot(expense: Expense) = GroupEvent.Snapshot(
        title = expense.title, amountCents = expense.amountCents, spentOn = expense.date.toString(), payerId = expense.payerId,
        participantIds = expense.participantIds, isSettlement = expense.isSettlement, splitKind = expense.split.kind,
        splitValues = expense.splitValues,
    )

    /** Who entered what, plus one edit worth a second look: Ben changed the Spar receipt. */
    fun history(group: SplitGroup): List<GroupEvent> = buildList {
        fun log(kind: Kind, actor: Member, subject: UUID, old: GroupEvent.Snapshot?, new: GroupEvent.Snapshot?, at: Instant) {
            add(GroupEvent(UUID.randomUUID(), kind, actor.userId, actor.name, subject, old, new, at))
        }
        val me = group.members.first { it.userId == userId }
        for (expense in group.expenses.asReversed()) {
            // Plain names can't enter anything; the creator did it for them.
            val actor = group.member(expense.payerId)?.takeIf { it.usesApp } ?: me
            val now = snapshot(expense)
            val kind = if (expense.isSettlement) Kind.SettlementAdded else Kind.ExpenseAdded
            if (expense.title == tr(R.string.demo_groceries)) {
                val before = now.copy(amountCents = 19640)
                log(kind, actor, expense.id, null, before, expense.date.at(18 * 60))
                log(Kind.ExpenseChanged, actor, expense.id, before, now, expense.date.at(44 * 60))
            } else {
                log(kind, actor, expense.id, null, now, expense.date.at(19 * 60))
            }
        }
        group.closedAt?.let { log(Kind.GroupClosed, me, group.id, null, null, it) }
    }.sortedBy { it.createdAt }

    /** What was written in a group, and until when it was read. */
    class Chat(val messages: List<ChatMessage>, val readAt: Instant)

    /**
     * A short conversation on the ski trip around Ben's corrected receipt, with two new messages, and
     * one unread message in the flat share.
     */
    fun chat(group: SplitGroup): Chat {
        val messages = mutableListOf<ChatMessage>()
        fun say(name: String, text: Int, at: Instant, about: Expense? = null) {
            val member = group.members.first { it.name == name }
            messages += ChatMessage(UUID.randomUUID(), member.id, member.userId!!, tr(text), about?.id, at)
        }
        fun ago(minutes: Long) = Instant.now().minusSeconds(minutes * 60)
        var readAt = Instant.now()
        when (group.name) {
            tr(R.string.demo_ski_trip) -> {
                val receipt = group.expenses.first { it.title == tr(R.string.demo_groceries) }
                say("Anna", R.string.demo_msg_passes, receipt.date.at(19 * 60 + 2))
                say("Ben", R.string.demo_msg_receipt, receipt.date.at(44 * 60 + 2), receipt)
                say(ME, R.string.demo_msg_thanks, receipt.date.at(44 * 60 + 10))
                say("Ben", R.string.demo_msg_cash, ago(52))
                say("Anna", R.string.demo_msg_me, ago(49))
                readAt = receipt.date.at(44 * 60 + 10)
            }
            tr(R.string.demo_flat) -> {
                say("Lena", R.string.demo_msg_power, ago(3 * 60))
                readAt = ago(4 * 60)
            }
        }
        return Chat(messages, readAt)
    }

    /** An invite for a group the demo person is not in yet. */
    val invitePreview by lazy {
        InvitePreview(
            groupId = UUID.randomUUID(), name = tr(R.string.demo_road_trip), currency = "EUR", color = CardColor.Teal.ordinal, isMember = false,
            members = listOf(
                InvitePreview.Person(UUID.randomUUID(), "Lukas", isClaimed = true),
                InvitePreview.Person(UUID.randomUUID(), ME, isClaimed = false),
                InvitePreview.Person(UUID.randomUUID(), "Sara", isClaimed = false),
            ),
        )
    }
}
