package com.iamginsley.barte.core.model

import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.GroupEvent.Kind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/**
 * One entry of a group's history (public.group_events). Written by the database, never by the app,
 * and never changed afterwards: what someone changed stays visible to everyone in the group.
 */
data class GroupEvent(
    val id: UUID,
    val kind: Kind,
    val actorId: UUID?,
    val actorName: String?,
    val subjectId: UUID?,
    val old: Snapshot?,
    val new: Snapshot?,
    val createdAt: Instant,
) {
    enum class Kind(val raw: String) {
        ExpenseAdded("expense_added"),
        ExpenseChanged("expense_changed"),
        ExpenseDeleted("expense_deleted"),
        SettlementAdded("settlement_added"),
        SettlementDeleted("settlement_deleted"),
        GroupUpdated("group_updated"),
        GroupClosed("group_closed"),
        GroupReopened("group_reopened"),
        MemberAdded("member_added"),
        MemberRenamed("member_renamed"),
        MemberRemoved("member_removed"),
        MemberJoined("member_joined"),
        MemberLeft("member_left"),
        Unknown("");

        companion object {
            /** A kind from a newer server still shows as "changed something". */
            fun of(raw: String): Kind = entries.firstOrNull { it.raw == raw } ?: Unknown
        }
    }

    /** The row before or after the change. Expenses fill the expense fields, groups and members `name`/`currency`. */
    @Serializable
    data class Snapshot(
        val title: String? = null,
        @SerialName("amount_cents") val amountCents: Long? = null,
        @SerialName("spent_on") val spentOn: String? = null,
        @SerialName("payer_id") @Serializable(UuidSerializer::class) val payerId: UUID? = null,
        @SerialName("participant_ids") val participantIds: List<@Serializable(UuidSerializer::class) UUID>? = null,
        @SerialName("is_settlement") val isSettlement: Boolean? = null,
        @SerialName("split_kind") val splitKind: String? = null,
        @SerialName("split_values") val splitValues: List<Long>? = null,
        val name: String? = null,
        val currency: String? = null,
    )

    /** "Anna hat „Pizza“ geändert", plus one line per detail ("Betrag: 42,00 € → 24,00 €"). */
    data class Wording(val headline: String, val details: List<String> = emptyList())

    /** Deletions and edits are what someone else might want to double-check. */
    val isNotable: Boolean
        get() = when (kind) {
            Kind.ExpenseChanged, Kind.ExpenseDeleted, Kind.SettlementDeleted -> true
            Kind.MemberJoined -> old?.name != null
            else -> false
        }

    fun wording(group: SplitGroup, userId: UUID?): Wording {
        val mine = actorId != null && actorId == userId
        val actor = actorName ?: tr(R.string.someone)
        fun says(mineText: Int, otherText: Int, vararg args: Any, by: String = actor): String =
            if (mine) tr(mineText, *args) else tr(otherText, by, *args)

        fun money(cents: Long?) = cents?.let { Money.format(it, group.currency) } ?: "?"
        fun name(id: UUID?) = group.member(id)?.name ?: tr(R.string.removed_person)
        fun names(ids: List<UUID>?): String {
            val people = ids.orEmpty()
            val everyone = group.members.size > 2 && people.toSet() == group.members.map { it.id }.toSet()
            return if (everyone) tr(R.string.everyone) else people.joinToString(", ") { name(it) }
        }
        fun quoted(title: String?) = tr(R.string.quoted, title ?: "?")
        fun day(text: String?) = Dates.parseDay(text)?.let(Dates::short) ?: "?"

        /** Amount, who paid and for whom: what an expense was. */
        fun summary(snapshot: Snapshot?): List<String> = when {
            snapshot == null -> emptyList()
            snapshot.isSettlement == true ->
                listOf("${name(snapshot.payerId)} → ${name(snapshot.participantIds?.firstOrNull())} · ${money(snapshot.amountCents)}")
            else -> listOf(
                tr(R.string.event_paid_by, money(snapshot.amountCents), name(snapshot.payerId)),
                tr(R.string.event_for, names(snapshot.participantIds)),
            )
        }

        fun changes(old: Snapshot, new: Snapshot): List<String> = buildList {
            if (old.title != new.title) add(tr(R.string.change_title, quoted(old.title), quoted(new.title)))
            if (old.amountCents != new.amountCents) add(tr(R.string.change_amount, money(old.amountCents), money(new.amountCents)))
            if (old.payerId != new.payerId) add(tr(R.string.change_paid_by, name(old.payerId), name(new.payerId)))
            if (old.participantIds.orEmpty().toSet() != new.participantIds.orEmpty().toSet()) {
                add(tr(R.string.change_for, names(old.participantIds), names(new.participantIds)))
            }
            if (old.splitKind != new.splitKind) add(tr(R.string.change_split, splitName(old.splitKind), splitName(new.splitKind)))
            addAll(valueChanges(old, new, ::name, ::money))
            if (old.spentOn != new.spentOn) add(tr(R.string.change_date, day(old.spentOn), day(new.spentOn)))
        }

        return when (kind) {
            Kind.ExpenseAdded -> Wording(says(R.string.my_event_added, R.string.event_added, quoted(new?.title)), summary(new))
            Kind.ExpenseDeleted -> Wording(says(R.string.my_event_deleted, R.string.event_deleted, quoted(old?.title)), summary(old))
            Kind.SettlementAdded -> Wording(says(R.string.my_event_settlement_added, R.string.event_settlement_added), summary(new))
            Kind.SettlementDeleted -> Wording(says(R.string.my_event_settlement_deleted, R.string.event_settlement_deleted), summary(old))
            Kind.ExpenseChanged ->
                if (old == null || new == null) Wording(says(R.string.my_event_changed_expense, R.string.event_changed_expense))
                else Wording(says(R.string.my_event_changed, R.string.event_changed, quoted(new.title)), changes(old, new))
            Kind.GroupUpdated -> Wording(
                says(R.string.my_event_group_edited, R.string.event_group_edited),
                buildList {
                    if (old?.name != new?.name) add(tr(R.string.change_name, old?.name ?: "?", new?.name ?: "?"))
                    if (old?.currency != new?.currency) add(tr(R.string.change_currency, old?.currency ?: "?", new?.currency ?: "?"))
                },
            )
            Kind.GroupClosed -> Wording(says(R.string.my_event_closed, R.string.event_closed))
            Kind.GroupReopened -> Wording(says(R.string.my_event_reopened, R.string.event_reopened))
            Kind.MemberAdded ->
                Wording(says(R.string.my_event_member_added, R.string.event_member_added, new?.name ?: tr(R.string.someone_object)))
            Kind.MemberRenamed -> Wording(says(R.string.my_event_renamed, R.string.event_renamed, old?.name ?: "?", new?.name ?: "?"))
            Kind.MemberRemoved -> Wording(says(R.string.my_event_removed, R.string.event_removed, old?.name ?: tr(R.string.someone_object)))
            Kind.MemberJoined -> {
                val person = new?.name ?: actor
                // Taking over a typed-in name takes over its expenses too, so it says whose.
                val claimed = old?.name
                Wording(
                    if (claimed == null) says(R.string.my_event_joined, R.string.event_joined, by = person)
                    else says(R.string.my_event_claimed, R.string.event_claimed, claimed, by = person),
                )
            }
            Kind.MemberLeft -> Wording(says(R.string.my_event_left, R.string.event_left, by = old?.name ?: actor))
            Kind.Unknown -> Wording(says(R.string.my_event_unknown, R.string.event_unknown))
        }
    }

    /**
     * Whose share or fixed amount changed: "Ben: 10,00 € → 25,00 €" or "Ben: 1× → 2×". After a switch
     * to another kind of split, everyone's new value. Equal splits have none.
     */
    private fun valueChanges(old: Snapshot, new: Snapshot, name: (UUID?) -> String, money: (Long?) -> String): List<String> {
        val kind = new.splitKind?.takeIf { it != "equal" } ?: return emptyList()
        val isSameKind = old.splitKind == kind
        fun values(snapshot: Snapshot) = snapshot.participantIds.orEmpty().zip(snapshot.splitValues.orEmpty()).toMap()
        fun format(value: Long?) = if (value == null) "–" else if (kind == "exact") money(value) else "$value×"
        val before = if (isSameKind) values(old) else emptyMap()
        val after = values(new)
        val people = new.participantIds.orEmpty() + if (isSameKind) old.participantIds.orEmpty().filter { it !in after } else emptyList()
        return people.filter { before[it] != after[it] }.map { id ->
            if (isSameKind) "${name(id)}: ${format(before[id])} → ${format(after[id])}" else "${name(id)}: ${format(after[id])}"
        }
    }

    private fun splitName(kind: String?): String = tr(
        when (kind) {
            "shares" -> R.string.split_shares
            "exact" -> R.string.split_exact
            else -> R.string.split_equal
        },
    )

    /**
     * A deleted expense or settlement as it was, to save again under its old id. Null for anything
     * else, when the snapshot is incomplete, or when it still exists (restored or never gone).
     */
    fun restoredExpense(group: SplitGroup): Expense? {
        if (kind != Kind.ExpenseDeleted && kind != Kind.SettlementDeleted) return null
        val snapshot = old ?: return null
        val participants = snapshot.participantIds?.ifEmpty { null } ?: return null
        if (group.expenses.any { it.id == subjectId }) return null
        return Expense(
            id = subjectId ?: return null,
            title = snapshot.title ?: return null,
            amountCents = snapshot.amountCents ?: return null,
            date = Dates.parseDay(snapshot.spentOn) ?: return null,
            payerId = snapshot.payerId ?: return null,
            participantIds = participants,
            isSettlement = snapshot.isSettlement ?: (kind == Kind.SettlementDeleted),
            split = SplitMode.of(snapshot.splitKind ?: "equal", snapshot.splitValues, participants),
        )
    }
}

/** Who added an expense and who changed it last, with date and time. The list is its history, newest first. */
fun List<GroupEvent>.authorship(userId: UUID?): List<String> {
    fun line(event: GroupEvent, mine: Int, other: Int): String {
        val time = Dates.moment(event.createdAt)
        val isMine = event.actorId != null && event.actorId == userId
        return if (isMine) tr(mine, time) else tr(other, event.actorName ?: tr(R.string.someone), time)
    }
    // The oldest entry: restoring a deleted expense adds it a second time.
    val added = lastOrNull { it.kind == Kind.ExpenseAdded || it.kind == Kind.SettlementAdded }
    val changed = firstOrNull { it.kind == Kind.ExpenseChanged }
    return listOfNotNull(
        added?.let { line(it, R.string.my_authorship_added, R.string.authorship_added) },
        changed?.let { line(it, R.string.my_authorship_changed, R.string.authorship_changed) },
    )
}

/** The entries by day, newest first like the history itself. */
fun List<GroupEvent>.byDay(): Map<String, List<GroupEvent>> = groupBy { Dates.heading(Dates.day(it.createdAt)) }

/** Only the newest deletion of something that is still gone can bring it back. */
fun List<GroupEvent>.restorableIds(group: SplitGroup): Set<UUID> {
    val seen = HashSet<UUID>()
    return filter { event -> event.subjectId?.let(seen::add) == true && event.restoredExpense(group) != null }.mapTo(HashSet()) { it.id }
}
