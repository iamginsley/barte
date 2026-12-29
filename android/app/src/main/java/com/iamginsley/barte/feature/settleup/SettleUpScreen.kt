package com.iamginsley.barte.feature.settleup

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.message
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.Iban
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.Reminder
import com.iamginsley.barte.core.model.Settlement
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.Transfer
import com.iamginsley.barte.core.model.trCount
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.ConfirmDialog
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.MemberAvatar
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.copy
import com.iamginsley.barte.design.openLink
import com.iamginsley.barte.design.share
import com.iamginsley.barte.feature.expense.memberName
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

class SettleUpViewModel(private val app: AppState, private val groupId: UUID) : ViewModel() {
    /** How to remind someone who owes me. */
    sealed interface Remind {
        /** Push through Barte. */
        data object Push : Remind

        /** Already reminded while this screen is open. */
        data object Sent : Remind

        /** A message to send myself, for people without the app. */
        data class Share(val text: String) : Remind
    }

    /** The transfer waiting for "Ja, ist bezahlt". */
    var pending by mutableStateOf<Transfer?>(null)
    var recordError by mutableStateOf<String?>(null)
    var remindError by mutableStateOf<String?>(null)

    /** The server allows one reminder a day. */
    private var reminded by mutableStateOf<Set<UUID>>(emptySet())

    /** Only for money coming to me: a push for people with Barte, a message to share for everyone else. */
    fun remind(transfer: Transfer, group: SplitGroup): Remind? {
        if (transfer.to != group.me(app.userId) || group.isClosed) return null
        val debtor = group.member(transfer.from) ?: return null
        if (debtor.usesApp) return if (debtor.id in reminded) Remind.Sent else Remind.Push
        val paypal = app.myPayment?.paypalUrl(transfer.amountCents, group.currency)
        return Remind.Share(Reminder.message(debtor.name, group.name, Money.format(transfer.amountCents, group.currency), paypal))
    }

    fun sendReminder(transfer: Transfer) {
        val debtor = transfer.from
        if (debtor in reminded) return
        reminded = reminded + debtor
        viewModelScope.launch {
            val message = app.run { it.remind(debtor, transfer.amountCents, groupId) }.message ?: return@launch
            remindError = message
            // Already reminded today: the button stays "Erinnert"; anything else can be tried again.
            if (message != BarteException.Server("reminded_recently").text) reminded = reminded - debtor
        }
    }

    fun record(transfer: Transfer) {
        val settlement = Expense(
            // Stored as data; every device shows its own word for settlements.
            UUID.randomUUID(), "Ausgleich", transfer.amountCents, LocalDate.now(), transfer.from, listOf(transfer.to), isSettlement = true,
        )
        viewModelScope.launch { recordError = app.run { it.save(settlement, groupId) }.message }
    }
}

/** The smart part: the fewest payments that make everyone square, plus everyone's balance. */
@Composable
fun SettleUpScreen(app: AppState, group: SplitGroup, onBack: () -> Unit, onPaymentDetails: () -> Unit) {
    val model = viewModel { SettleUpViewModel(app, group.id) }
    val me = group.me(app.userId)
    val transfers = group.transfers
    FormScreen(stringResource(R.string.settle_up), Leave.Back, onBack, subtitle = group.name) {
        if (transfers.isEmpty()) {
            EmptyState(Icons.Filled.Verified, stringResource(R.string.all_square_title), stringResource(R.string.nobody_owes), tint = Barte.colors.positive)
        } else {
            val direct = Settlement.directTransferCount(group.expenses)
            FormSection(
                trCount(R.plurals.square_after, transfers.size),
                footer = if (direct > transfers.size) stringResource(R.string.netted_out, transfers.size, direct) else null,
            ) {
                Column(Modifier.animateContentSize()) {
                    transfers.forEachIndexed { index, transfer ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        TransferRow(app, model, transfer, group, me)
                    }
                }
            }
            if (transfers.any { it.to == me } && app.myPayment == null) {
                FormSection {
                    FormRow(
                        stringResource(R.string.add_payment_details), detail = stringResource(R.string.add_payment_details_help),
                        icon = Icons.Outlined.CreditCard, onClick = onPaymentDetails,
                    )
                }
            }
        }
        Balances(group, me)
    }

    model.pending?.let { transfer ->
        ConfirmDialog(
            stringResource(R.string.mark_paid_question),
            stringResource(
                R.string.transfer_summary, group.name(transfer.from, me), group.name(transfer.to, me),
                Money.format(transfer.amountCents, group.currency),
            ),
            stringResource(R.string.yes_paid), onDismiss = { model.pending = null }, isDestructive = false,
        ) { model.record(transfer) }
    }
    ErrorDialog(model.recordError, stringResource(R.string.not_recorded)) { model.recordError = null }
    ErrorDialog(model.remindError, stringResource(R.string.not_reminded)) { model.remindError = null }
}

@Composable
private fun Balances(group: SplitGroup, me: UUID?) {
    FormSection(stringResource(R.string.balances)) {
        for (member in group.members) {
            val balance = group.balance(member.id)
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.heightIn(min = Barte.minTap).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                MemberAvatar(member.name, isMe = member.id == me)
                Text(memberName(member, me), Modifier.weight(1f))
                Text(
                    if (balance == 0L) stringResource(R.string.square) else Money.format(balance, group.currency, showsSign = true),
                    color = Barte.balance(balance), style = MaterialTheme.typography.bodyLarge.amount(),
                )
            }
        }
    }
}

@Composable
private fun TransferRow(app: AppState, model: SettleUpViewModel, transfer: Transfer, group: SplitGroup, me: UUID?) {
    val from = group.member(transfer.from)?.name ?: "?"
    val to = group.member(transfer.to)?.name ?: "?"
    val isMine = transfer.from == me || transfer.to == me
    val sentence = when (me) {
        transfer.from -> stringResource(R.string.transfer_from_me, to)
        transfer.to -> stringResource(R.string.transfer_to_me, from)
        else -> stringResource(R.string.transfer_other, from, to)
    }
    val markPaid = stringResource(R.string.mark_paid_label, from, to)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(from, isMe = transfer.from == me, size = 28.dp)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                MemberAvatar(to, isMe = transfer.to == me, size = 28.dp)
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(sentence, fontWeight = if (isMine) FontWeight.SemiBold else null)
                Text(
                    Money.format(transfer.amountCents, group.currency), style = MaterialTheme.typography.bodyLarge.amount(),
                    color = Barte.balance(if (transfer.from == me) -1 else if (transfer.to == me) 1 else 0),
                )
            }
            OutlinedButton(onClick = { model.pending = transfer }, Modifier.semantics { contentDescription = markPaid }) { Text(stringResource(R.string.paid)) }
        }
        if (transfer.from == me) {
            app.payment(group.member(transfer.to))?.takeUnless { it.isEmpty }?.let { PayButtons(it, transfer.amountCents, group.currency, to) }
        }
        model.remind(transfer, group)?.let { RemindButton(it, from) { model.sendReminder(transfer) } }
    }
}

@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp))
    Text(text)
}

@Composable
private fun RemindButton(remind: SettleUpViewModel.Remind, name: String, onPush: () -> Unit) {
    val context = LocalContext.current
    val label = stringResource(
        when (remind) {
            SettleUpViewModel.Remind.Push -> R.string.remind_label
            SettleUpViewModel.Remind.Sent -> R.string.reminded_label
            is SettleUpViewModel.Remind.Share -> R.string.send_reminder_label
        },
        name,
    )
    val hint = stringResource(R.string.remind_push_label)
    OutlinedButton(
        onClick = { if (remind is SettleUpViewModel.Remind.Share) context.share(remind.text) else onPush() },
        Modifier.fillMaxWidth().semantics { contentDescription = if (remind == SettleUpViewModel.Remind.Push) "$label. $hint" else label },
        enabled = remind != SettleUpViewModel.Remind.Sent,
    ) {
        when (remind) {
            SettleUpViewModel.Remind.Push -> ButtonLabel(Icons.Outlined.Notifications, stringResource(R.string.remind))
            SettleUpViewModel.Remind.Sent -> ButtonLabel(Icons.Filled.Check, stringResource(R.string.reminded))
            is SettleUpViewModel.Remind.Share -> ButtonLabel(Icons.Filled.Share, stringResource(R.string.remind))
        }
    }
}

/** PayPal with the amount filled in, and the bank details to copy. */
@Composable
private fun PayButtons(payment: PaymentDetails, cents: Long, currency: String, name: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        payment.paypalUrl(cents, currency)?.let { url ->
            val label = stringResource(R.string.pay_with_paypal_label, name, Money.format(cents, currency))
            Button(onClick = { context.openLink(url) }, Modifier.weight(1f).semantics { contentDescription = label }) {
                ButtonLabel(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.paypal))
            }
        }
        payment.iban?.let { BankMenu(it, payment.accountHolder, cents, name) }
    }
}

@Composable
private fun RowScope.BankMenu(iban: String, holder: String?, cents: Long, name: String) {
    val context = LocalContext.current
    val label = stringResource(R.string.bank_details_label, name)
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun Copy(text: Int, value: String) = DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = {
        isOpen = false
        context.copy(value)
    })

    Box(Modifier.weight(1f)) {
        OutlinedButton(onClick = { isOpen = true }, Modifier.fillMaxWidth().semantics { contentDescription = label }) {
            ButtonLabel(Icons.Filled.AccountBalance, stringResource(R.string.bank_transfer))
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(holder ?: name, style = MaterialTheme.typography.titleSmall)
                Text(Iban.formatted(iban), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            Copy(R.string.copy_iban, iban)
            Copy(R.string.copy_amount, Money.editString(cents))
            if (holder != null) Copy(R.string.copy_name, holder)
        }
    }
}
