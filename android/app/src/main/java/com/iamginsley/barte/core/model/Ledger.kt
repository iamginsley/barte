package com.iamginsley.barte.core.model

import java.time.LocalDate
import java.util.UUID

// The same rules as Barte/Core/Models/Ledger.swift. Every device computes balances and transfers by
// itself, so both apps must agree to the cent; LedgerVectorsTest compares them against the Swift code.

/**
 * The order of ids everywhere. Compared as text, because [UUID.compareTo] treats the halves as signed
 * numbers and would sort differently from the iPhone app.
 */
val idOrder: Comparator<UUID> = compareBy { it.toString() }

/**
 * A person in a group. Members are names, so friends without the app can be part of a group too.
 * Someone who uses Barte is linked to their member through [userId].
 */
data class Member(val id: UUID, val name: String, val userId: UUID? = null) {
    val usesApp: Boolean get() = userId != null
}

/** How an expense is divided among its participants. */
sealed interface SplitMode {
    /** Everyone pays the same, to the cent. */
    data object Equal : SplitMode

    /** Weights per participant, e.g. 2 for a couple and 1 for everyone else. */
    data class Shares(val weights: Map<UUID, Long>) : SplitMode

    /** A fixed amount in cents per participant; they add up to the expense's amount. */
    data class Exact(val amounts: Map<UUID, Long>) : SplitMode

    /** The raw value stored on the server. */
    val kind: String
        get() = when (this) {
            Equal -> "equal"
            is Shares -> "shares"
            is Exact -> "exact"
        }

    val values: Map<UUID, Long>?
        get() = when (this) {
            Equal -> null
            is Shares -> weights
            is Exact -> amounts
        }

    companion object {
        /** Rebuilds a mode from the server's kind and values aligned with the participant ids. */
        fun of(kind: String, values: List<Long>?, participants: List<UUID>): SplitMode {
            if (values == null || values.size != participants.size) return Equal
            val byId = participants.zip(values).groupingBy { it.first }.fold(0L) { sum, (_, value) -> sum + value }
            return when (kind) {
                "shares" -> Shares(byId)
                "exact" -> Exact(byId)
                else -> Equal
            }
        }
    }
}

/**
 * An expense paid by one member and shared by some members, equally or not.
 * A settlement ("A paid B back") is the same shape: payer A, single participant B.
 */
data class Expense(
    val id: UUID,
    val title: String,
    val amountCents: Long,
    /** A wall-clock day in the time zone of the phone that entered it. */
    val date: LocalDate,
    val payerId: UUID,
    val participantIds: List<UUID>,
    val isSettlement: Boolean = false,
    val split: SplitMode = SplitMode.Equal,
) {
    /** What each participant pays. Always adds up to the amount. */
    val shares: Map<UUID, Long> by lazy {
        when (split) {
            SplitMode.Equal -> Split.equal(amountCents, participantIds, payerId)
            is SplitMode.Shares -> Split.weighted(amountCents, split.weights.filterKeys { it in participantIds }, payerId)
            is SplitMode.Exact -> split.amounts.filter { (id, amount) -> id in participantIds && amount > 0 }
        }
    }

    /** The split values in participant order, as the server stores them. */
    val splitValues: List<Long>? get() = split.values?.let { values -> participantIds.map { values[it] ?: 0 } }
}

/** A suggested payment that moves money from a debtor to a creditor. */
data class Transfer(val from: UUID, val to: UUID, val amountCents: Long)

/** How an expense is divided. Shares always add up to the amount exactly. */
object Split {
    private fun payerFirst(payer: UUID): Comparator<UUID> = compareBy<UUID> { it != payer }.then(idOrder)

    /**
     * Equal shares. Leftover cents go to the payer first (if they take part), then to the others in a
     * stable order: 10,00 € between three people with payer A is A 3,34 € + 3,33 € + 3,33 €.
     */
    fun equal(amountCents: Long, participants: List<UUID>, payer: UUID): Map<UUID, Long> {
        if (participants.isEmpty() || amountCents < 0) return emptyMap()
        val ordered = participants.distinct().sortedWith(payerFirst(payer))
        val base = amountCents / ordered.size
        val remainder = amountCents % ordered.size
        return ordered.withIndex().associate { (index, id) -> id to base + if (index < remainder) 1 else 0 }
    }

    /**
     * Shares proportional to weights. Each person gets their exact share rounded down; the cents left
     * over go to the largest remainders, ties broken like [equal] (payer first, then by id).
     * 100,00 € with weights 2 and 1 is 66,67 € + 33,33 €.
     */
    fun weighted(amountCents: Long, weights: Map<UUID, Long>, payer: UUID): Map<UUID, Long> {
        val positive = weights.filterValues { it > 0 }
        val total = positive.values.sum()
        if (total <= 0 || amountCents < 0) return emptyMap()
        val shares = positive.mapValues { (_, weight) -> amountCents * weight / total }
        val left = (amountCents - shares.values.sum()).toInt()
        val luckier = compareByDescending<UUID> { amountCents * positive.getValue(it) % total }.then(payerFirst(payer))
        val extra = positive.keys.sortedWith(luckier).take(left).toSet()
        return shares.mapValues { (id, share) -> if (id in extra) share + 1 else share }
    }
}

object Balances {
    /**
     * Net balance per member: positive means the group owes them money, negative means they owe.
     * The values always sum to zero.
     */
    fun compute(members: List<UUID>, expenses: List<Expense>): Map<UUID, Long> {
        val balances = members.associateWithTo(LinkedHashMap()) { 0L }
        for (expense in expenses) {
            if (expense.participantIds.isEmpty()) continue
            balances.merge(expense.payerId, expense.amountCents, Long::plus)
            for ((id, share) in expense.shares) balances.merge(id, -share, Long::plus)
        }
        return balances
    }
}

object Settlement {
    /** Up to this many people with an open balance, the exact minimum is computed (2^n subsets). */
    private const val EXACT_LIMIT = 16

    /**
     * The fewest transfers that settle all balances.
     *
     * Everyone with a non-zero balance needs at least one transfer, and a group of k people whose
     * balances sum to zero can always be settled with k − 1 transfers. So the minimum is
     * n − (largest number of disjoint zero-sum subgroups). A subset DP finds that partition exactly;
     * each subgroup is then settled by matching the largest debtor with the largest creditor.
     * Beyond [EXACT_LIMIT] people the greedy matching alone is used (still at most n − 1 transfers).
     */
    fun transfers(balances: Map<UUID, Long>): List<Transfer> {
        val ids = balances.filterValues { it != 0L }.keys.sortedWith(idOrder)
        val values = LongArray(ids.size) { balances.getValue(ids[it]) }
        if (ids.isEmpty() || values.sum() != 0L) return emptyList()
        val groups = if (ids.size <= EXACT_LIMIT) zeroSumPartition(values) else listOf(ids.indices.toList())
        return groups.flatMap { group -> greedy(group.map { Open(ids[it], values[it]) }) }
    }

    /**
     * How many transfers paying back each expense directly would take (one per debtor/creditor pair
     * with an open amount). Used to show how much simpler the suggestion is.
     */
    fun directTransferCount(expenses: List<Expense>): Int {
        val owed = HashMap<Pair<UUID, UUID>, Long>()
        for (expense in expenses) {
            for ((id, share) in expense.shares) {
                if (id == expense.payerId || share <= 0) continue
                val forward = idOrder.compare(id, expense.payerId) < 0
                val key = if (forward) id to expense.payerId else expense.payerId to id
                owed.merge(key, if (forward) share else -share, Long::plus)
            }
        }
        return owed.values.count { it != 0L }
    }

    /**
     * Splits indices into the largest number of disjoint subsets that each sum to zero.
     * dp[mask] = most zero-sum blocks along some removal order of mask's elements; every mask on
     * that chain with sum zero closes a block.
     */
    private fun zeroSumPartition(values: LongArray): List<List<Int>> {
        val full = (1 shl values.size) - 1
        val sum = LongArray(full + 1)
        val dp = IntArray(full + 1)
        val removed = IntArray(full + 1)
        for (mask in 1..full) {
            val low = mask.takeLowestOneBit()
            sum[mask] = sum[mask xor low] + values[low.countTrailingZeroBits()]
            var best = -1
            var bestIndex = 0
            var rest = mask
            while (rest != 0) {
                val bit = rest.takeLowestOneBit()
                rest = rest xor bit
                if (dp[mask xor bit] > best) {
                    best = dp[mask xor bit]
                    bestIndex = bit.countTrailingZeroBits()
                }
            }
            dp[mask] = best + if (sum[mask] == 0L) 1 else 0
            removed[mask] = bestIndex
        }
        val groups = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        var mask = full
        while (mask != 0) {
            val index = removed[mask]
            current += index
            mask = mask xor (1 shl index)
            if (sum[mask] == 0L) {
                groups += current.sorted()
                current = mutableListOf()
            }
        }
        return groups
    }

    private class Open(val id: UUID, var amount: Long)

    /** Settles one zero-sum group: biggest debtor pays biggest creditor until everyone is even. */
    private fun greedy(people: List<Open>): List<Transfer> {
        val creditors = people.filter { it.amount > 0 }.toMutableList()
        val debtors = people.filter { it.amount < 0 }.mapTo(mutableListOf()) { Open(it.id, -it.amount) }
        val largestFirst = compareByDescending<Open> { it.amount }.thenBy(idOrder) { it.id }
        val result = mutableListOf<Transfer>()
        while (creditors.isNotEmpty() && debtors.isNotEmpty()) {
            creditors.sortWith(largestFirst)
            debtors.sortWith(largestFirst)
            val (creditor, debtor) = creditors.first() to debtors.first()
            val amount = minOf(creditor.amount, debtor.amount)
            result += Transfer(from = debtor.id, to = creditor.id, amountCents = amount)
            creditor.amount -= amount
            debtor.amount -= amount
            creditors.removeAll { it.amount == 0L }
            debtors.removeAll { it.amount == 0L }
        }
        return result
    }
}
