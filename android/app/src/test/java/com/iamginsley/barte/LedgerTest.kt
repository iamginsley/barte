package com.iamginsley.barte

import com.iamginsley.barte.core.model.Balances
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.Settlement
import com.iamginsley.barte.core.model.Split
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.model.Transfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

private fun person(letter: Char) = UUID.fromString("00000000-0000-0000-0000-00000000000$letter")
private val anna = person('A')
private val ben = person('B')
private val clara = person('C')
private val david = person('D')
private val emil = person('E')
private val fiona = person('F')

private fun expense(cents: Long, by: UUID, participants: List<UUID>, split: SplitMode = SplitMode.Equal, settlement: Boolean = false) =
    Expense(UUID.randomUUID(), "Test", cents, LocalDate.now(), by, participants, settlement, split)

/** Applies transfers to balances; settled balances are all zero. */
private fun List<Transfer>.settle(balances: Map<UUID, Long>): Boolean {
    val open = balances.toMutableMap()
    for (transfer in this) {
        open.merge(transfer.from, transfer.amountCents, Long::plus)
        open.merge(transfer.to, -transfer.amountCents, Long::plus)
    }
    return open.values.all { it == 0L }
}

/** The cases from BarteTests/LedgerTests.swift and SplitModeTests.swift. */
class LedgerTest {
    @get:Rule val phone = Phone()

    @Test fun parsesAmounts() {
        val cases = mapOf(
            "12" to 1200L, "12,5" to 1250L, "12,50" to 1250L, "1.234,56" to 123456L, "12.50" to 1250L,
            "12,50 €" to 1250L, "0,99" to 99L, ",5" to 50L, "1.000" to 100000L, "100000000" to 100_000_000_00L,
        )
        for ((text, cents) in cases) assertEquals(text, cents, Money.parse(text))
        for (text in listOf("", "abc", "1,234", "-5", "1.2.3,4,5", "100000001", "99999999999999999999")) assertNull(text, Money.parse(text))
    }

    @Test fun formatsGerman() {
        assertEquals("1.234,56\u00A0€", Money.format(123456, "EUR"))
        assertEquals("+5,00\u00A0€", Money.format(500, "EUR", showsSign = true))
        assertEquals("-5,00\u00A0€", Money.format(-500, "EUR", showsSign = true))
        assertEquals("12,50", Money.editString(1250))
        assertEquals("1234,50", Money.editString(123450))
        assertEquals("Euro (€)", Money.nameAndSymbol("EUR"))
    }

    // Split

    @Test fun equalSharesAddUp() {
        for (amount in listOf(0L, 1, 2, 99, 100, 1001, 99_999)) {
            val shares = Split.equal(amount, listOf(anna, ben, clara), anna)
            assertEquals(amount, shares.values.sum())
            assertTrue(shares.values.max() - shares.values.min() <= 1)
        }
    }

    @Test fun payerGetsLeftoverCentFirst() =
        assertEquals(mapOf(clara to 334L, anna to 333L, ben to 333L), Split.equal(1000, listOf(clara, ben, anna), clara))

    @Test fun ignoresDuplicates() =
        assertEquals(mapOf(anna to 300L, ben to 300L), Split.equal(600, listOf(anna, anna, ben), anna))

    @Test fun leftoverCentsFollowIdsAsText() {
        // Java compares UUIDs as signed numbers and would put the f… id first.
        val low = UUID.fromString("10000000-0000-4000-8000-000000000000")
        val high = UUID.fromString("f0000000-0000-4000-8000-000000000000")
        assertEquals(mapOf(low to 51L, high to 50L), Split.equal(101, listOf(high, low), anna))
        assertEquals(mapOf(low to 51L, high to 50L), Split.weighted(101, mapOf(high to 1, low to 1), anna))
    }

    @Test fun weightedSplitsProportionally() {
        assertEquals(mapOf(anna to 6667L, ben to 3333L), Split.weighted(10000, mapOf(anna to 2, ben to 1), anna))
        assertEquals(mapOf(anna to 300L, clara to 600L), Split.weighted(900, mapOf(anna to 1, ben to 0, clara to 2), anna))
    }

    @Test fun weightedSharesAlwaysAddUp() {
        for (amount in listOf(0L, 1, 7, 99, 1001, 12345, 99_999)) {
            assertEquals(amount, Split.weighted(amount, mapOf(anna to 3, ben to 2, clara to 7), ben).values.sum())
        }
    }

    @Test fun weightedTiesGoToThePayerFirst() =
        assertEquals(mapOf(anna to 0L, ben to 0L, clara to 1L), Split.weighted(1, mapOf(anna to 1, ben to 1, clara to 1), clara))

    @Test fun equalWeightsMatchTheEqualSplit() {
        for (amount in listOf(1L, 2, 100, 1001)) {
            assertEquals(
                Split.equal(amount, listOf(anna, ben, clara), anna),
                Split.weighted(amount, mapOf(anna to 1, ben to 1, clara to 1), anna),
            )
        }
    }

    @Test fun expenseUsesItsSplit() {
        val exact = expense(36000, ben, listOf(ben, clara), SplitMode.Exact(mapOf(ben to 24000, clara to 12000)))
        assertEquals(mapOf(ben to 24000L, clara to 12000L), exact.shares)
        assertEquals(listOf(24000L, 12000L), exact.splitValues)
        val couple = expense(9000, anna, listOf(anna, ben), SplitMode.Shares(mapOf(anna to 1, ben to 2)))
        assertEquals(mapOf(anna to 6000L, ben to -6000L), Balances.compute(listOf(anna, ben), listOf(couple)))
    }

    @Test fun serverValuesRoundTrip() {
        assertEquals(SplitMode.Shares(mapOf(anna to 2, ben to 1)), SplitMode.of("shares", listOf(2, 1), listOf(anna, ben)))
        assertEquals(SplitMode.Equal, SplitMode.of("exact", listOf(5), listOf(anna, ben)))
        assertEquals(SplitMode.Equal, SplitMode.of("equal", null, listOf(anna)))
    }

    // Balances

    @Test fun balancesOfAnEqualSplit() = assertEquals(
        mapOf(anna to 6000L, ben to -3000L, clara to -3000L),
        Balances.compute(listOf(anna, ben, clara), listOf(expense(9000, anna, listOf(anna, ben, clara)))),
    )

    @Test fun payerNotParticipating() =
        assertEquals(mapOf(anna to 2000L, ben to -2000L), Balances.compute(listOf(anna, ben), listOf(expense(2000, anna, listOf(ben)))))

    @Test fun settlementEvensOut() {
        val expenses = listOf(expense(5000, anna, listOf(anna, ben)), expense(2500, ben, listOf(anna), settlement = true))
        assertTrue(Balances.compute(listOf(anna, ben), expenses).values.all { it == 0L })
    }

    // Settlement

    @Test fun evenGroupNeedsNothing() = assertTrue(Settlement.transfers(mapOf(anna to 0, ben to 0)).isEmpty())

    @Test fun chainCollapses() {
        // Anna owes Ben 10 €, Ben owes Clara 10 € → Anna pays Clara directly.
        val expenses = listOf(expense(1000, ben, listOf(anna)), expense(1000, clara, listOf(ben)))
        val balances = Balances.compute(listOf(anna, ben, clara), expenses)
        assertEquals(listOf(Transfer(anna, clara, 1000)), Settlement.transfers(balances))
        assertEquals(2, Settlement.directTransferCount(expenses))
        val circle = expenses + expense(1000, anna, listOf(clara))
        assertTrue(Settlement.transfers(Balances.compute(listOf(anna, ben, clara), circle)).isEmpty())
    }

    @Test fun beatsPlainGreedy() {
        // Matching largest debtor with largest creditor alone needs 5 transfers here;
        // spotting that David (+3) and Fiona (−3) cancel out gets it down to 4.
        val balances = mapOf(anna to -800L, ben to 600L, clara to -200L, david to 300L, emil to 400L, fiona to -300L)
        val transfers = Settlement.transfers(balances)
        assertEquals(4, transfers.size)
        assertTrue(Transfer(fiona, david, 300) in transfers)
        assertTrue(transfers.settle(balances))
    }

    @Test fun settlementWorksWithMixedSplits() {
        val expenses = listOf(
            expense(9000, anna, listOf(anna, ben, clara), SplitMode.Shares(mapOf(anna to 1, ben to 1, clara to 1))),
            expense(5000, ben, listOf(anna, clara), SplitMode.Exact(mapOf(anna to 1000, clara to 4000))),
        )
        val balances = Balances.compute(listOf(anna, ben, clara), expenses)
        assertEquals(mapOf(anna to 5000L, ben to 2000L, clara to -7000L), balances)
        assertEquals(2, Settlement.transfers(balances).size)
    }

    @Test fun randomGroupsSettleOptimally() {
        val random = Random(42)
        repeat(300) {
            val people = List(random.nextInt(2, 9)) { UUID.randomUUID() }
            val balances = people.dropLast(1).associateWith { random.nextLong(-12, 13) * 100 }.toMutableMap()
            balances[people.last()] = -balances.values.sum()
            val transfers = Settlement.transfers(balances)
            assertTrue(transfers.settle(balances))
            assertTrue(transfers.all { it.amountCents > 0 && it.from != it.to })
            val open = balances.values.filter { it != 0L }
            assertEquals(open.size - mostZeroSumBlocks(open), transfers.size)
        }
    }

    @Test fun largeGroupStillSettles() {
        val balances = List(30) { UUID.randomUUID() to (if (it % 2 == 0) 1L else -1L) * (it + 1) * 100 }.toMap().toMutableMap()
        balances[UUID.randomUUID()] = -balances.values.sum()
        val transfers = Settlement.transfers(balances)
        assertTrue(transfers.settle(balances))
        assertTrue(transfers.size < balances.size)
    }

    /** Reference: the most zero-sum blocks over all set partitions (recursive, slow). */
    private fun mostZeroSumBlocks(rest: List<Long>): Int {
        val first = rest.firstOrNull() ?: return 0
        val others = rest.drop(1)
        return (0 until (1 shl others.size)).maxOf { mask ->
            val (chosen, remaining) = others.withIndex().partition { mask shr it.index and 1 == 1 }
            if (first + chosen.sumOf { it.value } == 0L) 1 + mostZeroSumBlocks(remaining.map { it.value }) else 0
        }
    }
}

/** The same random groups through the iPhone app's Swift code (android/scripts/ledger-vectors.sh) and this one. */
class LedgerVectorsTest {
    @Test fun matchesTheIphoneApp() {
        val lines = checkNotNull(javaClass.getResource("/ledger-vectors.txt")).readText().lines().filter { it.isNotEmpty() }
        assertEquals(200, lines.size)
        for (line in lines) {
            val (memberText, expenseText, shares, balances, transfers, direct) = line.split('|').let { Fields(it) }
            val members = memberText.split(',').map(UUID::fromString)
            fun people(text: String) = text.split(',').map { members[it.toInt()] }
            fun print(values: Map<UUID, Long>) =
                members.withIndex().filter { it.value in values }.joinToString(",") { "${it.index}=${values[it.value]}" }

            val expenses = expenseText.split(';').filter { it.isNotEmpty() }.map { text ->
                val (amount, payer, participants, kind, values) = text.split(':')
                val ids = people(participants)
                val split = SplitMode.of(kind, values.split(',').filter { it.isNotEmpty() }.map { it.toLong() }, ids)
                expense(amount.toLong(), members[payer.toInt()], ids, split)
            }
            assertEquals(shares, expenses.joinToString(";") { print(it.shares) })
            val computed = Balances.compute(members, expenses)
            assertEquals(balances, print(computed))
            assertEquals(
                transfers,
                Settlement.transfers(computed).joinToString(",") { "${members.indexOf(it.from)}>${members.indexOf(it.to)}=${it.amountCents}" },
            )
            assertEquals(direct.toInt(), Settlement.directTransferCount(expenses))
        }
    }

    private class Fields(private val parts: List<String>) {
        operator fun component1() = parts[0]
        operator fun component2() = parts[1]
        operator fun component3() = parts[2]
        operator fun component4() = parts[3]
        operator fun component5() = parts[4]
        operator fun component6() = parts[5]
    }
}
