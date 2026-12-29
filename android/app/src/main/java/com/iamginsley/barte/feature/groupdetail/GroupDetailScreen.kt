package com.iamginsley.barte.feature.groupdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.ChatRoute
import com.iamginsley.barte.app.ExpenseRoute
import com.iamginsley.barte.app.GroupEditorRoute
import com.iamginsley.barte.app.HistoryRoute
import com.iamginsley.barte.app.SettleUpRoute
import com.iamginsley.barte.app.message
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.ExpenseIcon
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.model.trCount
import com.iamginsley.barte.core.repository.GroupRepository
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteTopBar
import com.iamginsley.barte.design.ColorChip
import com.iamginsley.barte.design.ConfirmDialog
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.GroupCard
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.SectionTitle
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.listPadding
import com.iamginsley.barte.design.tint
import com.iamginsley.barte.design.vector
import kotlinx.coroutines.launch
import java.util.UUID

class GroupDetailViewModel(private val app: AppState) : ViewModel() {
    var error by mutableStateOf<String?>(null)
    var confirmsLeave by mutableStateOf(false)
    var settlementToDelete by mutableStateOf<Expense?>(null)

    /** Set when the group is put away or left; the screen goes back to the overview. */
    var isDone by mutableStateOf(false)
        private set

    private fun perform(leaves: Boolean = false, work: suspend (GroupRepository) -> Unit) {
        viewModelScope.launch {
            error = app.run(work).message
            if (error == null && leaves) isDone = true
        }
    }

    fun delete(expense: Expense) = perform { it.deleteExpense(expense.id) }

    /** Closing goes back to the overview, where the group now sits under "Abgeschlossen". */
    fun setClosed(closed: Boolean, group: SplitGroup) = perform(leaves = closed) { it.setClosed(closed, group.id) }

    fun leave(group: SplitGroup) = perform(leaves = true) { it.leaveGroup(group.id) }

    /** With open amounts and others still in, leaving is explained instead of offered. */
    fun requestLeave(group: SplitGroup) {
        if (group.canLeave(app.userId)) confirmsLeave = true else error = BarteException.Server("open_balance").text
    }
}

/** Expenses by month, newest first. */
fun months(expenses: List<Expense>): Map<String, List<Expense>> = expenses.groupBy { Dates.month(it.date) }

/** One group: its card, the way to settle up, and all expenses by month. */
@Composable
fun GroupDetailScreen(app: AppState, group: SplitGroup, startsWithInvite: Boolean, onBack: () -> Unit, navigate: (Any) -> Unit) {
    val model = viewModel { GroupDetailViewModel(app) }
    val me = group.me(app.userId)
    val id = group.id.toString()
    var showsInvite by rememberSaveable { mutableStateOf(startsWithInvite) }

    if (model.isDone) {
        LaunchedEffect(Unit) { onBack() }
    }

    Scaffold(
        topBar = {
            BarteTopBar(group.name, Leave.Back, onBack) {
                // Always there; until someone else uses the app, the chat leads to the invite.
                ChatButton(group.unreadMessages) { navigate(ChatRoute(id)) }
                IconButton(onClick = { showsInvite = true }) { Icon(Icons.Outlined.PersonAdd, stringResource(R.string.invite)) }
                MoreMenu(group, model, onEdit = { navigate(GroupEditorRoute(id)) }, onHistory = { navigate(HistoryRoute(id)) })
            }
        },
        floatingActionButton = {
            // A closed group is done; reopening it is one tap in the row above.
            if (!group.isClosed && group.members.isNotEmpty()) {
                // TalkBack reads the icon's label; Material leaves the text out.
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.expense)) }, icon = { Icon(Icons.Filled.Add, stringResource(R.string.expense)) },
                    onClick = { navigate(ExpenseRoute(id)) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = Barte.maxWidth).fillMaxSize(), contentPadding = listPadding(padding, bottom = 104)) {
                item(key = "card") {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        GroupCard(group, me, Modifier.widthIn(max = 480.dp), showsUnread = false)
                    }
                }
                item(key = "settle") {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { SettleRow(group, model) { navigate(SettleUpRoute(id)) } }
                }
                if (group.expenses.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(Icons.Outlined.CreditCard, stringResource(R.string.no_expenses_yet), stringResource(R.string.no_expenses_text))
                    }
                }
                for ((month, expenses) in months(group.expenses)) {
                    item(key = "month-$month") { SectionTitle(month, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) }
                    items(expenses, key = { it.id.toString() }) { expense ->
                        ExpenseRow(expense, group, me, Modifier.animateItem()) {
                            if (expense.isSettlement) model.settlementToDelete = expense else navigate(ExpenseRoute(id, expense.id.toString()))
                        }
                    }
                }
            }
        }
    }

    if (showsInvite) InviteSheet(group) { showsInvite = false }
    ErrorDialog(model.error) { model.error = null }
    if (model.confirmsLeave) {
        ConfirmDialog(
            stringResource(R.string.leave_group_question),
            stringResource(if (group.leavingDeletes(app.userId)) R.string.leave_message_last else R.string.leave_message),
            stringResource(R.string.leave), onDismiss = { model.confirmsLeave = false },
        ) { model.leave(group) }
    }
    model.settlementToDelete?.let { settlement ->
        val to = settlement.participantIds.firstOrNull() ?: settlement.payerId
        ConfirmDialog(
            stringResource(R.string.delete_settlement_question),
            stringResource(
                R.string.delete_settlement_message, group.name(settlement.payerId, me), group.name(to, me),
                Money.format(settlement.amountCents, group.currency),
            ),
            stringResource(R.string.delete), onDismiss = { model.settlementToDelete = null },
        ) { model.delete(settlement) }
    }
}

@Composable
private fun ChatButton(unread: Int, onClick: () -> Unit) {
    val label = stringResource(R.string.chat) + if (unread > 0) ", " + trCount(R.plurals.new_messages, unread) else ""
    IconButton(onClick = onClick) {
        BadgedBox(badge = { if (unread > 0) Badge(Modifier.clearAndSetSemantics { }) {
                // The badge has a fixed height, so its number doesn't grow with the system font size.
                Text(if (unread > 99) "99+" else "$unread", fontSize = with(LocalDensity.current) { 11.dp.toSp() })
            } }) {
            Icon(Icons.AutoMirrored.Outlined.Chat, label)
        }
    }
}

@Composable
private fun MoreMenu(group: SplitGroup, model: GroupDetailViewModel, onEdit: () -> Unit, onHistory: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun Entry(text: Int, icon: ImageVector, color: Color = Color.Unspecified, action: () -> Unit) {
        DropdownMenuItem(
            text = { Text(stringResource(text), color = color) },
            leadingIcon = { if (color == Color.Unspecified) Icon(icon, null) else Icon(icon, null, tint = color) },
            onClick = {
                isOpen = false
                action()
            },
        )
    }

    Box {
        IconButton(onClick = { isOpen = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            Entry(R.string.edit_group, Icons.Outlined.Edit, action = onEdit)
            Entry(R.string.history, Icons.Outlined.History, action = onHistory)
            if (group.isClosed) {
                Entry(R.string.reopen, Icons.AutoMirrored.Filled.Undo) { model.setClosed(false, group) }
            } else if (group.expenses.isNotEmpty() && group.isSettled) {
                // Only once everyone is square: open amounts must not vanish from the overview.
                Entry(R.string.close_group, Icons.Outlined.Inventory2) { model.setClosed(true, group) }
            }
            HorizontalDivider()
            Entry(R.string.leave_group, Icons.AutoMirrored.Filled.Logout, Barte.colors.negative) { model.requestLeave(group) }
        }
    }
}

/** What to do next with the balances: settle up, close, reopen, or nothing yet. */
@Composable
private fun SettleRow(group: SplitGroup, model: GroupDetailViewModel, onSettle: () -> Unit) {
    val date = group.closedDateText
    FormSection {
        when {
            date != null -> FormRow(stringResource(R.string.closed), detail = stringResource(R.string.on_date, date), icon = Icons.Outlined.Inventory2) {
                OutlinedButton(onClick = { model.setClosed(false, group) }) { Text(stringResource(R.string.reopen)) }
            }
            group.isSettled && group.expenses.isNotEmpty() ->
                FormRow(stringResource(R.string.everyone_square), icon = Icons.Filled.Verified, color = Barte.colors.positive) {
                    OutlinedButton(onClick = { model.setClosed(true, group) }) { Text(stringResource(R.string.close)) }
                }
            group.isSettled -> FormRow(stringResource(R.string.nothing_to_settle), icon = Icons.Filled.Verified)
            else -> FormRow(
                stringResource(R.string.settle_up), detail = trCount(R.plurals.transfer_count, group.transfers.size),
                icon = Icons.AutoMirrored.Filled.CompareArrows, onClick = onSettle,
            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** One expense: icon, title, who paid, the amount and what it means for me. */
@Composable
private fun ExpenseRow(expense: Expense, group: SplitGroup, me: UUID?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ColorChip(if (expense.isSettlement) SettlementGreen else group.color.tint) {
            Icon(ExpenseIcon.of(expense.title, expense.isSettlement).vector, null)
        }
        Column(Modifier.weight(1f)) {
            Text(if (expense.isSettlement) tr(R.string.settlement) else expense.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(expenseSubtitle(expense, group, me), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Money.format(expense.amountCents, group.currency), style = MaterialTheme.typography.bodyLarge.amount())
            expenseImpact(expense, group, me)?.let { (text, cents) ->
                Text(text, color = Barte.balance(cents), style = MaterialTheme.typography.bodySmall.amount(MaterialTheme.typography.bodySmall.fontWeight!!))
            }
        }
    }
}

/** Dark enough for a white symbol, in light and dark mode. */
private val SettlementGreen = Color(0xFF1E7A37)

internal fun expenseSubtitle(expense: Expense, group: SplitGroup, me: UUID?): String {
    val day = Dates.short(expense.date)
    if (expense.isSettlement) {
        return "${group.name(expense.payerId, me)} → ${group.name(expense.participantIds.firstOrNull(), me)} · $day"
    }
    val paid = if (expense.payerId == me) tr(R.string.paid_by_me, day) else tr(R.string.paid_by_other, group.member(expense.payerId)?.name ?: "?", day)
    // Edits are part of the history; the row says so, the details are one tap away.
    return if (expense.id in group.editedExpenseIds) "$paid · ${tr(R.string.edited)}" else paid
}

/** The text below the amount, and the sign that colors it. */
internal fun expenseImpact(expense: Expense, group: SplitGroup, me: UUID?): Pair<String, Long>? {
    if (me == null || expense.isSettlement) return null
    val share = expense.shares[me] ?: 0
    val lent = expense.amountCents - share
    return when {
        expense.payerId == me && lent > 0 -> tr(R.string.you_get_amount, Money.format(lent, group.currency)) to lent
        expense.payerId == me -> tr(R.string.just_for_you) to 0
        share > 0 -> tr(R.string.your_share, Money.format(share, group.currency)) to -share
        else -> tr(R.string.not_involved) to 0
    }
}
