package com.iamginsley.barte

import com.iamginsley.barte.core.model.BarteLink
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.ChatTimeline
import com.iamginsley.barte.core.model.ChatTimeline.Delivery
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.ExpenseIcon
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.GroupEvent.Kind
import com.iamginsley.barte.core.model.GroupEvent.Snapshot
import com.iamginsley.barte.core.model.Iban
import com.iamginsley.barte.core.model.InviteLink
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.OutgoingMessage
import com.iamginsley.barte.core.model.PayPalMe
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.Reminder
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.model.authorship
import com.iamginsley.barte.core.model.listed
import com.iamginsley.barte.core.service.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** Amounts use a no-break space before the currency sign, so they never wrap. */
internal fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')

internal fun id(): UUID = UUID.randomUUID()

internal fun testGroup(members: List<Member>, expenses: List<Expense> = emptyList(), currency: String = "EUR", name: String = "Urlaub", closedAt: Instant? = null) =
    SplitGroup(id(), name, currency, CardColor.Blue, Instant.now(), members, expenses, closedAt = closedAt)

class InviteAndLinkTest {
    @Test fun codesFromLinks() {
        assertEquals("SKI2FUN7", InviteLink.code("barte://join/ski2fun7"))
        assertEquals("https://iamginsley.github.io/barte/join/?c=SKI2FUN7", InviteLink.url("SKI2FUN7"))
        assertEquals("SKI2FUN7", InviteLink.code(InviteLink.url("SKI2FUN7")))
        assertNull(InviteLink.code("https://example.com/join/?c=SKI2FUN7"))
        assertNull(InviteLink.code("barte://other/SKI2FUN7"))
    }

    @Test fun typedCodes() {
        assertEquals("SKI2FUN7", InviteLink.normalize(" ski2 fun7 "))
        assertEquals("SKI2FUN7", InviteLink.normalize("SKI2-FUN7"))
        assertEquals("ABCD2345", InviteLink.normalize("https://iamginsley.github.io/barte/join/?c=abcd2345"))
        assertNull(InviteLink.normalize("abc"))
        assertNull(InviteLink.normalize("ÄÖÜÄÖÜÄÖ"))
        assertEquals("SKI2 FUN7", InviteLink.spaced("SKI2FUN7"))
    }

    /** The same links as in functions/_lib/messages.ts. */
    @Test fun groupLinksRoundTrip() {
        val id = id()
        assertEquals("barte://group/$id/chat", BarteLink.chat(id))
        assertEquals("barte://group/$id/settle", BarteLink.settle(id))
        for (link in listOf(BarteLink.group(id), BarteLink.chat(id), BarteLink.settle(id))) assertEquals(id, BarteLink.groupId(link))
        assertTrue(BarteLink.opensChat(BarteLink.chat(id)) && !BarteLink.opensSettle(BarteLink.chat(id)))
        assertTrue(BarteLink.opensSettle(BarteLink.settle(id)) && !BarteLink.opensChat(BarteLink.group(id)))
        assertNull(BarteLink.groupId("barte://join/ABCD2345"))
        assertNull(InviteLink.code(BarteLink.group(id)))
    }
}

class DayTest {
    @get:Rule val phone = Phone()

    @Test fun lateEveningStaysOnItsDay() {
        // 23:30 in Vienna is already the next day in Tokyo; the day is the one on this phone.
        val late = LocalDateTime.of(2026, 11, 4, 23, 30).atZone(ZoneId.of("Europe/Vienna")).toInstant()
        assertEquals(LocalDate.of(2026, 11, 4), Dates.day(late))
    }

    @Test fun rejectsInvalidDays() {
        assertEquals(LocalDate.of(2026, 3, 8), Dates.parseDay("2026-03-08"))
        for (bad in listOf("2026-02-30", "2026-13-01", "gestern", null)) assertNull(Dates.parseDay(bad))
    }

    @Test fun headings() {
        val today = LocalDate.of(2026, 11, 8)
        assertEquals(
            listOf("Heute", "Gestern", "Freitag, 6. November", "6. November 2025"),
            listOf(today, today.minusDays(1), today.minusDays(2), LocalDate.of(2025, 11, 6)).map { Dates.heading(it, today) },
        )
        assertEquals("November", Dates.month(today, today))
        assertEquals("Dezember 2025", Dates.month(LocalDate.of(2025, 12, 1), today))
    }
}

class GroupRulesTest {
    private val me = id()
    private val friend = id()
    private fun group(friendUsesApp: Boolean, isOpen: Boolean = false): SplitGroup {
        val members = listOf(Member(id(), "Ich", me), Member(id(), "Lena", friend.takeIf { friendUsesApp }))
        val pizza = Expense(id(), "Pizza", 2000, LocalDate.now(), members[0].id, members.map { it.id })
        return testGroup(members, if (isOpen) listOf(pizza) else emptyList())
    }

    @Test fun findsMyMember() {
        val group = group(friendUsesApp = true)
        assertEquals(group.members[0].id, group.me(me))
        assertNull(group.me(id()))
        assertNull(group.me(null))
    }

    @Test fun onlyTheLastAppUserTakesTheGroupAlong() {
        assertFalse(group(friendUsesApp = true).leavingDeletes(me))
        assertTrue(group(friendUsesApp = false).leavingDeletes(me))
        assertFalse(group(friendUsesApp = false).leavingDeletes(null))
    }

    @Test fun leavingNeedsToBeSquareWhileOthersStay() {
        assertTrue(group(friendUsesApp = true).canLeave(me))
        assertFalse(group(friendUsesApp = true, isOpen = true).canLeave(me))
        assertFalse(group(friendUsesApp = true, isOpen = true).canLeave(friend))
        // Alone with typed-in names, the group goes with them, open amounts or not.
        assertTrue(group(friendUsesApp = false, isOpen = true).canLeave(me))
    }

    @Test fun sharedOnlyWithASecondAppUser() {
        assertTrue(group(friendUsesApp = true).isShared)
        assertFalse(group(friendUsesApp = false).isShared)
    }
}

class PaymentDetailsTest {
    @get:Rule val phone = Phone()

    @Test fun normalizesPayPal() {
        val names = mapOf(
            "annahuber" to "annahuber", "paypal.me/AnnaHuber" to "AnnaHuber", "https://www.paypal.me/annahuber/" to "annahuber",
            "  @anna2 " to "anna2", "https://paypal.me/anna/10EUR" to "anna",
        )
        for ((input, name) in names) assertEquals(PayPalMe.Input.Name(name), PayPalMe.parse(input))
        assertEquals(PayPalMe.Input.Empty, PayPalMe.parse(""))
        for (bad in listOf("anna huber", "anna.huber", "a".repeat(21))) assertEquals(PayPalMe.Input.Invalid, PayPalMe.parse(bad))
    }

    @Test fun paypalLinkCarriesTheAmount() {
        assertEquals("https://paypal.me/annahuber/12.50EUR", PaymentDetails(paypal = "annahuber").paypalUrl(1250, "EUR"))
        assertEquals("https://paypal.me/annahuber/0.05CHF", PaymentDetails(paypal = "annahuber").paypalUrl(5, "CHF"))
        assertNull(PaymentDetails(iban = "DE89370400440532013000").paypalUrl(100, "EUR"))
    }

    @Test fun checksIbans() {
        for (good in listOf("DE89370400440532013000", "AT611904300234573201", "CH9300762011623852957", "GB29NWBK60161331926819")) assertTrue(good, Iban.isValid(good))
        for (bad in listOf("DE89370400440532013001", "DE8937040044", "de89370400440532013000", "1289370400440532013000")) assertFalse(bad, Iban.isValid(bad))
        assertEquals("DE89370400440532013000", Iban.compact(" de89 3704-0044 0532 0130 00 "))
        assertNull(Iban.compact("  "))
        assertEquals("DE89 3704 0044 0532 0130 00", Iban.formatted("DE89370400440532013000"))
    }

    @Test fun reminderForPeopleWithoutTheApp() {
        val text = "Hallo Clara, kleine Erinnerung: Für „Urlaub“ sind noch 20,00 € an mich offen."
        assertEquals(text, Reminder.message("Clara", "Urlaub", "20,00 €", null))
        val link = "https://paypal.me/dominik/20.00EUR"
        assertEquals("$text\nPer PayPal: $link", Reminder.message("Clara", "Urlaub", "20,00 €", link))
    }
}

/** How history entries read: who did what, and exactly what changed. */
class GroupEventTest {
    @get:Rule val phone = Phone()
    private val me = id()
    private val benUser = id()
    private val ben = Member(id(), "Ben", benUser)
    private val anna = Member(id(), "Anna")
    private val group = testGroup(listOf(Member(id(), "Dominik", me), ben, anna))

    private fun snapshot(
        title: String = "Pizza", cents: Long = 4200, payer: UUID = ben.id, people: List<UUID> = listOf(ben.id, anna.id),
        day: String = "2026-11-08", settlement: Boolean = false,
    ) = Snapshot(title, cents, day, payer, people, settlement, splitKind = "equal")

    private fun event(kind: Kind, by: UUID? = benUser, name: String? = "Ben", old: Snapshot? = null, new: Snapshot? = null) =
        GroupEvent(id(), kind, by, name, id(), old, new, Instant.now())

    private fun GroupEvent.headline() = wording(group, me).headline
    private fun GroupEvent.details() = wording(group, me).details.map { it.plain() }

    @Test fun joiningAndLeaving() {
        assertEquals("Ben ist der Gruppe beigetreten", event(Kind.MemberJoined, new = Snapshot(name = "Ben")).headline())
        val claimed = event(Kind.MemberJoined, old = Snapshot(name = "Benni"), new = Snapshot(name = "Ben"))
        assertEquals("Ben ist beigetreten und hat „Benni“ übernommen", claimed.headline())
        assertTrue(claimed.isNotable)
        assertEquals("Du bist der Gruppe beigetreten", event(Kind.MemberJoined, by = me, new = Snapshot(name = "Dominik")).headline())
        assertEquals("Ben hat die Gruppe verlassen", event(Kind.MemberLeft, old = Snapshot(name = "Ben")).headline())
    }

    @Test fun deletedExpensesCanBeRestored() {
        val deleted = event(Kind.ExpenseDeleted, old = snapshot(cents = 4500).copy(splitKind = "shares", splitValues = listOf(2, 1)))
        val expense = deleted.restoredExpense(group)!!
        assertEquals(
            Expense(deleted.subjectId!!, "Pizza", 4500, LocalDate.of(2026, 11, 8), ben.id, listOf(ben.id, anna.id), split = SplitMode.Shares(mapOf(ben.id to 2, anna.id to 1))),
            expense,
        )
        // Back in the group, it can't be restored a second time.
        assertNull(deleted.restoredExpense(group.copy(expenses = listOf(expense))))
        assertTrue(event(Kind.SettlementDeleted, old = snapshot("Ausgleich", settlement = true)).restoredExpense(group)!!.isSettlement)
        assertNull(event(Kind.ExpenseAdded, new = snapshot()).restoredExpense(group))
        assertNull(event(Kind.ExpenseDeleted, old = Snapshot(title = "Pizza")).restoredExpense(group))
    }

    @Test fun editsListEveryChangedField() {
        val changed = event(Kind.ExpenseChanged, old = snapshot("Pasta", day = "2026-11-07"), new = snapshot(cents = 2400, payer = anna.id, people = listOf(anna.id)))
        assertEquals("Ben hat „Pizza“ geändert", changed.headline())
        assertEquals(
            listOf("Titel: „Pasta“ → „Pizza“", "Betrag: 42,00 € → 24,00 €", "Bezahlt von: Ben → Anna", "Für: Ben, Anna → Anna", "Datum: 7. Nov. → 8. Nov."),
            changed.details(),
        )
        val shares = snapshot().copy(splitKind = "shares", splitValues = listOf(2, 1))
        assertEquals(listOf("Aufteilung: gleichmäßig → nach Anteilen", "Ben: 2×", "Anna: 1×"), event(Kind.ExpenseChanged, old = snapshot(), new = shares).details())
        assertEquals(listOf("Aufteilung: nach Anteilen → gleichmäßig"), event(Kind.ExpenseChanged, old = shares, new = snapshot()).details())
    }

    /** Nobody can quietly move money from one person to another within the same kind of split. */
    @Test fun changedValuesNameThePerson() {
        fun split(kind: String, vararg values: Long, people: List<UUID> = listOf(ben.id, anna.id)) =
            snapshot(people = people).copy(splitKind = kind, splitValues = values.toList())
        fun details(old: Snapshot, new: Snapshot) = event(Kind.ExpenseChanged, old = old, new = new).details()
        assertEquals(listOf("Ben: 21,00 € → 10,00 €", "Anna: 21,00 € → 32,00 €"), details(split("exact", 2100, 2100), split("exact", 1000, 3200)))
        assertEquals(listOf("Anna: 1× → 3×"), details(split("shares", 1, 1), split("shares", 1, 3)))
        // Values belong to people, not to positions.
        assertEquals(emptyList<String>(), details(split("shares", 2, 1), split("shares", 1, 2, people = listOf(anna.id, ben.id))))
        assertEquals(
            listOf("Für: Ben, Anna → Anna", "Anna: 21,00 € → 42,00 €", "Ben: 21,00 € → –"),
            details(split("exact", 2100, 2100), split("exact", 4200, people = listOf(anna.id))),
        )
    }

    @Test fun expensesNameWhoAddedAndLastChangedThem() {
        fun at(day: Int, kind: Kind, by: UUID, name: String) =
            event(kind, by, name).copy(createdAt = LocalDateTime.of(2026, 12, day, 19, 5).atZone(ZoneId.of("Europe/Vienna")).toInstant())
        val history = listOf(at(24, Kind.ExpenseChanged, benUser, "Ben"), at(23, Kind.ExpenseChanged, me, "Dominik"), at(22, Kind.ExpenseAdded, me, "Dominik"))
        assertEquals(listOf("Von dir eingetragen · 22. Dez. 2026, 19:05", "Zuletzt geändert von Ben · 24. Dez. 2026, 19:05"), history.authorship(me))
        assertEquals(listOf("Eingetragen von Dominik · 22. Dez. 2026, 19:05"), history.takeLast(1).authorship(benUser))
        assertEquals(emptyList<String>(), emptyList<GroupEvent>().authorship(me))
    }

    @Test fun everythingElse() {
        assertEquals("Du hast „Pizza“ gelöscht", event(Kind.ExpenseDeleted, by = me, old = snapshot()).headline())
        assertEquals(listOf("42,00 € · bezahlt von Ben", "für Ben, Anna"), event(Kind.ExpenseAdded, new = snapshot()).details())
        assertEquals("für alle", event(Kind.ExpenseAdded, new = snapshot(people = group.members.map { it.id })).details().last())
        val settlement = snapshot("Ausgleich", 2000, anna.id, listOf(ben.id), settlement = true)
        assertEquals(listOf("Anna → Ben · 20,00 €"), event(Kind.SettlementDeleted, old = settlement).details())
        assertEquals("Ben hat Clara in Klara umbenannt", event(Kind.MemberRenamed, old = Snapshot(name = "Clara"), new = Snapshot(name = "Klara")).headline())
        val currency = event(Kind.GroupUpdated, old = Snapshot(name = "Urlaub", currency = "EUR"), new = Snapshot(name = "Urlaub", currency = "CHF"))
        assertEquals(listOf("Währung: EUR → CHF"), currency.details())
        assertEquals("42,00 € · bezahlt von Entfernte Person", event(Kind.ExpenseAdded, new = snapshot(payer = id())).details().first())
        assertEquals("Jemand hat die Gruppe wieder geöffnet", event(Kind.GroupReopened, by = null, name = null).headline())
        assertEquals("Ben hat etwas geändert", event(Kind.of("something_new")).headline())
    }
}

class ChatTimelineTest {
    @get:Rule val phone = Phone()
    private val me = id()
    private val anna = id()
    private val today = LocalDate.of(2026, 11, 8)
    private val now = today.atTime(18, 0).atZone(ZoneId.of("Europe/Vienna")).toInstant()

    private fun message(author: UUID, minutesAgo: Long) = ChatMessage(id(), null, author, "Hi", null, now.minusSeconds(minutesAgo * 60))
    private fun event(minutesAgo: Long) = GroupEvent(id(), Kind.ExpenseAdded, anna, "Anna", id(), null, null, now.minusSeconds(minutesAgo * 60))
    private fun entries(messages: List<ChatMessage>, events: List<GroupEvent> = emptyList(), outbox: List<OutgoingMessage> = emptyList()) =
        ChatTimeline.entries(messages, outbox, events, me, today)

    @Test fun messagesAndHistoryShareOneTimelineByDay() {
        val kinds = entries(listOf(message(anna, 24 * 60), message(me, 5)), listOf(event(10))).map {
            when (it) {
                is ChatTimeline.Entry.Day -> it.title
                is ChatTimeline.Entry.Bubble -> if (it.isMine) "mine" else "other"
                is ChatTimeline.Entry.Event -> "event"
            }
        }
        assertEquals(listOf("Gestern", "other", "Heute", "event", "mine"), kinds)
    }

    @Test fun runsGroupMessagesUntilSomethingElseHappens() {
        val bubbles = entries(listOf(30L, 29, 10, 2).map { message(anna, it) }, listOf(event(5))).filterIsInstance<ChatTimeline.Entry.Bubble>()
        // 30 and 29 belong together; 10 is too late; the event splits 10 from 2.
        assertEquals(listOf(true, false, true, true), bubbles.map { it.startsRun })
        assertEquals(listOf(false, true, true, true), bubbles.map { it.endsRun })
    }

    @Test fun waitingMessagesShowUntilTheServerHasThem() {
        val (sent, waiting, failed) = List(3) { message(me, 0) }
        val outbox = listOf(OutgoingMessage(sent, false), OutgoingMessage(waiting, false), OutgoingMessage(failed, true))
        val bubbles = entries(listOf(sent), outbox = outbox).filterIsInstance<ChatTimeline.Entry.Bubble>()
        assertEquals(listOf(Delivery.Sent, Delivery.Sending, Delivery.Failed), bubbles.map { it.delivery })
    }

    @Test fun cleanedTextIsTrimmedAndNeverEmpty() {
        assertEquals("Hallo", ChatMessage.cleaned("  Hallo\n\n"))
        assertNull(ChatMessage.cleaned(" \n "))
        assertEquals(ChatMessage.MAX_LENGTH, ChatMessage.cleaned("x".repeat(2500))?.length)
    }
}

class WidgetTest {
    private val me = id()

    /** I paid for both of us, so I get [share] back (negative: Anna paid). */
    private fun group(name: String, share: Long, currency: String = "EUR", closedAt: Instant? = null): SplitGroup {
        val members = listOf(Member(id(), "Ich", me), Member(id(), "Anna"))
        val payer = members[if (share >= 0) 0 else 1].id
        val expense = Expense(id(), "X", kotlin.math.abs(share) * 2, LocalDate.now(), payer, members.map { it.id })
        return testGroup(members, if (share == 0L) emptyList() else listOf(expense), currency, name, closedAt)
    }

    @Test fun totalsPerCurrencyAndLargestGroupsFirst() {
        val snapshot = WidgetSnapshot.of(listOf(group("Ski", 6500), group("WG", -2500), group("Quitt", 0), group("London", 1000, "GBP")), me)
        assertEquals(listOf(WidgetSnapshot.Total("EUR", 4000), WidgetSnapshot.Total("GBP", 1000)), snapshot.totals)
        assertEquals(listOf("Ski", "WG", "London"), snapshot.groups.map { it.name })
    }

    @Test fun closedAndSettledGroupsAreLeftOut() {
        val snapshot = WidgetSnapshot.of(listOf(group("Pizza", 1200, closedAt = Instant.now()), group("Quitt", 0)), me)
        assertEquals(WidgetSnapshot(emptyList(), emptyList()), snapshot)
    }
}

/** German is the default; English must be complete, with the same placeholders. */
class LocalizationTest {
    @Test fun englishIsComplete() {
        val german = XmlTexts("values")
        val english = XmlTexts("values-en")
        assertEquals(german.strings.keys, english.strings.keys)
        assertEquals(german.plurals.keys, english.plurals.keys)
        val placeholder = Regex("%\\d\\$[sd]")
        for ((name, text) in german.strings) {
            fun used(value: String) = placeholder.findAll(value).map { it.value }.toSet()
            assertEquals(name, used(text), used(english.strings.getValue(name)))
        }
    }

    @Test fun iconsMatchEnglishAndGermanTitles() {
        val icons = mapOf(
            "Gas" to ExpenseIcon.Fuel, "Groceries" to ExpenseIcon.Groceries, "Dinner at Luigi's" to ExpenseIcon.Food, "Train tickets" to ExpenseIcon.Transit,
            "Rent" to ExpenseIcon.House, "Electricity" to ExpenseIcon.Power, "Movie night" to ExpenseIcon.Film, "Pub" to ExpenseIcon.Drinks,
            "Birthday gift" to ExpenseIcon.Gift, "Car rental" to ExpenseIcon.Car, "Oscar statue" to ExpenseIcon.Other, "Parent's gift" to ExpenseIcon.Gift,
            "Tanken" to ExpenseIcon.Fuel, "Dackel" to ExpenseIcon.Dog,
        )
        for ((title, icon) in icons) assertEquals(title, icon, ExpenseIcon.of(title))
        assertNotNull(ExpenseIcon.of("Ausgleich", isSettlement = true))
    }
}

class EnglishPhoneTest {
    @get:Rule val phone = Phone(java.util.Locale.US)

    @Test fun wording() {
        assertEquals("1 new message", com.iamginsley.barte.core.model.trCount(R.plurals.new_messages, 1))
        assertEquals("5 people", com.iamginsley.barte.core.model.trCount(R.plurals.people_count, 5))
        assertEquals("Anna or Ben", listOf("Anna", "Ben").listed(R.string.list_or))
        assertEquals("Hi Clara, just a quick reminder: you still owe me €20.00 for “Ski”.", Reminder.message("Clara", "Ski", "€20.00", null))
    }
}
