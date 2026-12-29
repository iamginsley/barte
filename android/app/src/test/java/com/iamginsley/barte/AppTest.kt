package com.iamginsley.barte

import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.Destination
import com.iamginsley.barte.app.Outcome
import com.iamginsley.barte.core.demo.DemoAccountService
import com.iamginsley.barte.core.demo.DemoData
import com.iamginsley.barte.core.demo.DemoGroupRepository
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatTimeline
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent.Kind
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.repository.GroupRepository
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.Preferences
import com.iamginsley.barte.core.service.WidgetSnapshot
import com.iamginsley.barte.feature.chat.ChatViewModel
import com.iamginsley.barte.feature.expense.ExpenseEditorViewModel
import com.iamginsley.barte.feature.groups.GroupEditorViewModel
import com.iamginsley.barte.feature.join.JoinViewModel
import com.iamginsley.barte.feature.payment.PaymentDetailsViewModel
import com.iamginsley.barte.feature.settleup.SettleUpViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** The app state and the forms, against the demo repository, which follows the server's rules. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppTest {
    @get:Rule val phone = Phone()
    private val dispatcher = UnconfinedTestDispatcher()
    private var widget: WidgetSnapshot? = null

    @Before fun setMain() = Dispatchers.setMain(dispatcher)
    @After fun resetMain() = Dispatchers.resetMain()

    private fun test(work: suspend TestScope.() -> Unit) = runTest(dispatcher) { work() }

    private suspend fun TestScope.app(repository: GroupRepository = DemoGroupRepository(), name: String = DemoData.ME): AppState {
        val app = AppState(repository, DemoAccountService(true), CoroutineScope(backgroundScope.coroutineContext + dispatcher), Preferences().apply { myName = name }, showInWidget = { widget = it })
        app.start()
        app.reload()
        return app
    }

    private fun AppState.ski() = groups.first { it.name == "Skiurlaub" }

    private suspend fun fails(hint: String, work: suspend () -> Unit) {
        val error = runCatching { work() }.exceptionOrNull()
        assertEquals(BarteException.Server(hint), error)
    }

    // App state

    @Test fun loadsGroupsAndFeedsTheWidget() = test {
        val app = app()
        assertEquals(AppState.Phase.Ready, app.phase)
        assertEquals(4, app.groups.size)
        assertTrue(app.hasLoaded && app.loadError == null)
        assertEquals(setOf("EUR", "GBP"), widget!!.totals.map { it.currency }.toSet())
        assertFalse("closed groups stay out", widget!!.groups.any { it.name == "Pizza-Abende" })
    }

    @Test fun failedWritesReturnTheReason() = test {
        val app = app()
        val result = app.run { it.leaveGroup(app.ski().id) }
        assertEquals(BarteException.Server("open_balance").text, (result as Outcome.Failed).message)
        assertEquals(4, app.groups.size)
    }

    @Test fun linksBecomeDestinations() {
        val id = id()
        assertEquals(Destination.Join("SKI2FUN7"), Destination.of("barte://join/ski2fun7"))
        assertEquals(Destination.Group(id, chat = true, settle = false), Destination.of("barte://group/$id/chat"))
        assertEquals(Destination.Group(id, chat = false, settle = true), Destination.of("barte://group/$id/settle"))
        assertEquals(Destination.Home, Destination.of("barte://home"))
        assertNull(Destination.of("https://example.com"))
    }

    @Test fun renamingChangesMeInEveryGroup() = test {
        val app = app()
        assertNull(app.setMyName("  Dodo "))
        assertEquals("Dodo", app.myName)
        assertTrue(app.groups.all { group -> group.members.single { it.userId == DemoData.userId }.name == "Dodo" })
        assertEquals(BarteException.Server("empty_name").text, app.setMyName("  "))
        assertEquals("Dodo", app.myName)
    }

    @Test fun repliesFromANotification() = test {
        val app = app()
        val id = app.ski().id
        assertTrue(app.sendReply(" Passt! ", id))
        assertFalse("nothing to send", app.sendReply("  ", id))
        assertEquals("Passt!", app.repository!!.fetchChat(id).last().body)
        assertFalse("not in that group", app.sendReply("Hallo", id()))
    }

    // Demo repository: the server's rules

    @Test fun historyOfChanges() = test {
        val members = listOf(Member(id(), "Ich", DemoData.userId), Member(id(), "Anna"))
        val group = testGroup(members)
        val repository = DemoGroupRepository(listOf(group))
        val taxi = Expense(id(), "Taxi", 1000, LocalDate.now(), members[1].id, listOf(members[1].id))
        repository.save(taxi, group.id)
        repository.save(taxi, group.id) // unchanged: no entry
        repository.save(taxi.copy(amountCents = 800), group.id)
        repository.deleteExpense(taxi.id)
        val history = repository.fetchHistory(group.id, taxi.id)
        assertEquals(listOf(Kind.ExpenseDeleted, Kind.ExpenseChanged, Kind.ExpenseAdded), history.map { it.kind })
        assertTrue("deleted expenses aren't listed as edited", repository.fetchGroups().single().editedExpenseIds.isEmpty())
        repository.save(history.first().restoredExpense(repository.fetchGroups().single())!!, group.id)
        assertEquals(listOf(taxi.id), repository.fetchGroups().single().expenses.map { it.id })
    }

    @Test fun closingNeedsEveryoneSquareAndExpensesReopen() = test {
        val app = app()
        val repository = app.repository!!
        fails("open_balances") { repository.setClosed(true, app.ski().id) }
        val closed = app.groups.single { it.isClosed }
        repository.setClosed(true, closed.id)
        assertEquals("closing again keeps the date", closed.closedAt, repository.fetchGroups().first { it.id == closed.id }.closedAt)
        repository.deleteExpense(closed.expenses.first().id)
        assertFalse(repository.fetchGroups().first { it.id == closed.id }.isClosed)
    }

    @Test fun currencyIsLockedOnceThereAreExpenses() = test {
        val app = app()
        val group = app.ski()
        fails("currency_locked") { app.repository!!.updateGroup(group.id, group.name, "GBP", group.color) }
        assertTrue(GroupEditorViewModel(app, group).isCurrencyLocked)
        val id = app.repository!!.createGroup("Leer", "EUR", CardColor.Blue, "Dominik", listOf("Anna"))
        app.repository!!.updateGroup(id, "Leer", "GBP", CardColor.Green)
        assertEquals("GBP", app.repository!!.fetchGroups().first { it.id == id }.currency)
    }

    // Group editor

    @Test fun onlyTypedInNamesCanBeEdited() = test {
        val app = app()
        val model = GroupEditorViewModel(app, app.ski())
        assertEquals(listOf("Dominik", "Anna", "Ben"), model.rows.filter { it.isFixed }.map { it.name })
        assertEquals(listOf("Clara", "David"), model.rows.filterNot { it.isFixed }.map { it.name })
        assertTrue("everyone is in expenses", model.rows.none { it.canRemove })
    }

    @Test fun newGroupKeepsNamedPeopleOnly() = test {
        val app = app()
        val model = GroupEditorViewModel(app, null)
        assertFalse(model.canSave)
        model.name = "  Wandern "
        model.rename(model.addRow(), " Eva ")
        var saved: java.util.UUID? = null
        model.save { saved = it }
        advanceUntilIdle()
        val group = app.group(saved)!!
        assertEquals("Wandern", group.name)
        assertEquals(listOf("Dominik", "Eva"), group.members.map { it.name })
    }

    // Expense editor

    private val anna = Member(id(), "Anna", DemoData.userId)
    private val ben = Member(id(), "Ben")
    private val clara = Member(id(), "Clara")
    private val trio = testGroup(listOf(anna, ben, clara))

    private suspend fun TestScope.editor(expense: Expense? = null, group: SplitGroup = trio) = ExpenseEditorViewModel(app(DemoGroupRepository(listOf(group))), group, expense)

    @Test fun switchingToExactStartsFromTheEqualShares() = test {
        val model = editor()
        model.amountText = "10"
        model.changeMode(ExpenseEditorViewModel.Mode.Exact)
        assertEquals("3,34", model.exactTexts[anna.id])
        assertEquals(0L, model.exactDifference)
        assertTrue(model.canSave)
    }

    @Test fun exactNeedsToAddUp() = test {
        val model = editor()
        model.amountText = "30"
        model.changeMode(ExpenseEditorViewModel.Mode.Exact)
        model.setExact(anna.id, "5")
        model.setExact(clara.id, "")
        assertEquals(-1500L, model.exactDifference)
        assertEquals("Noch 15,00 € zu verteilen.", model.footer!!.plain())
        assertFalse(model.canSave)
        model.assignRest(clara.id)
        assertEquals("15,00", model.exactTexts[clara.id])
        assertEquals(listOf(anna.id, ben.id, clara.id), model.makeExpense()!!.participantIds)
    }

    @Test fun sharesKeepTheSelection() = test {
        val model = editor()
        model.amountText = "40"
        model.toggle(clara.id)
        model.changeMode(ExpenseEditorViewModel.Mode.Shares)
        model.setWeight(ben.id, 3)
        val expense = model.makeExpense()!!
        assertEquals(SplitMode.Shares(mapOf(anna.id to 1, ben.id to 3)), expense.split)
        assertEquals(mapOf(anna.id to 1000L, ben.id to 3000L), expense.shares)
        assertEquals("4 Anteile, etwa 10,00 € pro Anteil. Ein Paar zählt zum Beispiel doppelt.", model.footer!!.plain())
    }

    @Test fun editingRestoresTheModeAndSaves() = test {
        val existing = Expense(id(), "Essen", 9000, LocalDate.of(2026, 11, 8), ben.id, listOf(anna.id, ben.id), split = SplitMode.Shares(mapOf(anna.id to 1, ben.id to 2)))
        val group = trio.copy(expenses = listOf(existing))
        val model = editor(existing, group)
        assertEquals(ExpenseEditorViewModel.Mode.Shares, model.mode)
        assertEquals(listOf(1L, 2L, 0L), group.members.map { model.weights[it.id] })
        assertEquals("90,00", model.amountText)
        assertEquals("unchanged, it is the same expense", existing, model.makeExpense())
    }

    @Test fun expensesWithoutATitleGetOne() = test {
        val model = editor()
        assertFalse("no amount yet", model.canSave)
        model.amountText = "5"
        assertEquals("Ausgabe", model.makeExpense()!!.title)
        var isDone = false
        model.save { isDone = true }
        advanceUntilIdle()
        assertTrue(isDone && model.error == null)
    }

    // Settling up

    @Test fun remindsOnceAndOnlyWhoOwesMe() = test {
        val me = Member(id(), "Ich", DemoData.userId)
        val withApp = Member(id(), "Ben", id())
        val group = testGroup(listOf(me, withApp, clara), listOf(Expense(id(), "Hütte", 6000, LocalDate.now(), me.id, listOf(me.id, withApp.id, clara.id))))
        val app = app(DemoGroupRepository(listOf(group)))
        val model = SettleUpViewModel(app, group.id)
        val (fromBen, fromClara) = listOf(withApp, clara).map { person -> group.transfers.first { it.from == person.id } }
        assertEquals(SettleUpViewModel.Remind.Push, model.remind(fromBen, group))
        val share = model.remind(fromClara, group) as SettleUpViewModel.Remind.Share
        assertTrue(share.text.startsWith("Hallo Clara"))
        model.sendReminder(fromBen)
        advanceUntilIdle()
        assertNull(model.remindError)
        assertEquals(SettleUpViewModel.Remind.Sent, model.remind(fromBen, group))
        fails("reminded_recently") { app.repository!!.remind(withApp.id, 2000, group.id) }
        fails("no_app") { app.repository!!.remind(clara.id, 2000, group.id) }

        model.record(fromBen)
        advanceUntilIdle()
        assertEquals(1, app.group(group.id)!!.transfers.size)
    }

    // Chat

    @Test fun sendingClearsTheDraftAndLands() = test {
        val app = app()
        val group = app.ski()
        assertEquals(2, group.unreadMessages)
        val chat = ChatViewModel(app, group.id, group.expenses.first())
        chat.refresh()
        assertEquals("opening counts as reading", 0, app.group(group.id)!!.unreadMessages)
        chat.write("  Ich nehm 20 € mit \n")
        assertTrue(chat.canSend)
        chat.send()
        advanceUntilIdle()
        assertTrue(chat.draft.isEmpty() && chat.reference == null)
        val mine = chat.entries.last() as ChatTimeline.Entry.Bubble
        assertEquals("Ich nehm 20 € mit", mine.message.body)
        assertEquals(group.expenses.first().id, mine.message.expenseId)
        assertEquals(ChatTimeline.Delivery.Sent, mine.delivery)
        chat.delete(mine.message)
        advanceUntilIdle()
        assertTrue((chat.entries.last() as ChatTimeline.Entry.Bubble).message.isDeleted)
    }

    @Test fun failedMessagesCanBeSentAgain() = test {
        val demo = DemoGroupRepository()
        var isOffline = true
        val flaky = object : GroupRepository by demo {
            override suspend fun sendMessage(id: java.util.UUID, body: String, expenseId: java.util.UUID?, groupId: java.util.UUID) {
                if (isOffline) throw BarteException.Offline
                demo.sendMessage(id, body, expenseId, groupId)
            }
        }
        val app = app(flaky)
        val chat = ChatViewModel(app, app.ski().id, null)
        chat.write("Hallo")
        chat.send()
        advanceUntilIdle()
        val failed = chat.entries.last() as ChatTimeline.Entry.Bubble
        assertEquals(ChatTimeline.Delivery.Failed, failed.delivery)
        isOffline = false
        chat.retry(failed.message)
        advanceUntilIdle()
        val sent = chat.entries.filterIsInstance<ChatTimeline.Entry.Bubble>().filter { it.message.id == failed.message.id }
        assertEquals(listOf(ChatTimeline.Delivery.Sent), sent.map { it.delivery })
    }

    // Joining

    @Test fun joiningSuggestsMyNameAndTakesItOver() = test {
        val app = app()
        val model = JoinViewModel(app, DemoData.OTHER_INVITE_CODE)
        advanceUntilIdle()
        val me = DemoData.invitePreview.members.single { it.name == DemoData.ME }
        assertEquals(JoinViewModel.Choice.Existing(me.id), model.choice)
        var joined: java.util.UUID? = null
        model.join { joined = it }
        advanceUntilIdle()
        assertEquals(me.id, app.group(joined)!!.me(DemoData.userId))
    }

    @Test fun codesThatDontWork() = test {
        val app = app()
        val model = JoinViewModel(app, null)
        model.codeText = "abc"
        model.lookUp()
        assertNotNull(model.error)
        model.codeText = "FALSCH23"
        model.lookUp()
        advanceUntilIdle()
        assertEquals(BarteException.Server("invalid_code").text, model.error)
        assertEquals(JoinViewModel.Step.EnterCode, model.step)
        model.codeText = DemoData.INVITE_CODE
        model.lookUp()
        advanceUntilIdle()
        assertEquals(JoinViewModel.Step.AlreadyMember(app.ski().id), model.step)
    }

    // Payment details

    @Test fun formOnlySavesValidChanges() = test {
        val app = app()
        val model = PaymentDetailsViewModel(app)
        assertFalse(model.canSave)
        model.ibanText = "DE89 3704 0044 0532 0130 01"
        assertTrue(model.ibanError != null && !model.canSave)
        model.ibanText = "DE89 3704 0044 0532 0130 00"
        assertNull(model.ibanError)
        assertEquals(PaymentDetails(iban = "DE89370400440532013000", accountHolder = "Dominik"), model.details)
        model.paypalText = "paypal.me/dominik"
        model.save { }
        advanceUntilIdle()
        assertEquals("dominik", app.myPayment?.paypal)
    }
}
