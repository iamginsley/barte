package com.iamginsley.barte.feature.expense

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.ChatRoute
import com.iamginsley.barte.app.HistoryRoute
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.ExpenseIcon
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.model.trCount
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.ColorChip
import com.iamginsley.barte.design.ConfirmDialog
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.MemberAvatar
import com.iamginsley.barte.design.PickerRow
import com.iamginsley.barte.design.SaveAction
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.tint
import com.iamginsley.barte.design.vector
import com.iamginsley.barte.feature.expense.ExpenseEditorViewModel.Mode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

private val AmountKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)

@Composable
fun ExpenseEditorScreen(app: AppState, group: SplitGroup, expenseId: UUID?, onClose: () -> Unit, navigate: (Any) -> Unit) {
    val model = viewModel { ExpenseEditorViewModel(app, group, group.expenses.firstOrNull { it.id == expenseId }) }
    val focus = LocalFocusManager.current
    var confirmsDelete by remember { mutableStateOf(false) }
    val existing = model.existing

    // Leaving halfway through saving would hide whether it worked.
    BackHandler(enabled = model.isSaving) { }

    FormScreen(
        stringResource(if (existing == null) R.string.new_expense else R.string.expense), Leave.Close,
        onLeave = { if (!model.isSaving) onClose() }, subtitle = group.name,
        actions = {
            SaveAction(stringResource(R.string.save), model.canSave, model.isSaving) {
                focus.clearFocus()
                model.save(onClose)
            }
        },
    ) {
        AmountField(model, startsFocused = existing == null)

        FormSection {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                ColorChip(group.color.tint) { Icon(ExpenseIcon.of(model.title).vector, null) }
                OutlinedTextField(
                    model.title, { model.title = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.what_for)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
            }
            PickerRow(stringResource(R.string.paid_by), model.payerId, group.members.map { it.id }, { memberName(group.member(it), model.me) }) { model.payerId = it }
            DateRow(model.date) { model.date = it }
        }

        SplitSection(model, focus)

        if (existing != null) {
            FormSection(footer = stringResource(R.string.changes_visible)) {
                val id = group.id.toString()
                val isEdited = existing.id in group.editedExpenseIds
                FormRow(
                    stringResource(if (isEdited) R.string.history_edited else R.string.history),
                    detail = model.authorship.joinToString("\n").ifEmpty { null }, icon = Icons.Outlined.History,
                    onClick = { navigate(HistoryRoute(id, existing.id.toString())) },
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (group.isShared) {
                    FormRow(
                        stringResource(R.string.bring_up_in_chat), icon = Icons.AutoMirrored.Outlined.Chat,
                        onClick = { navigate(ChatRoute(id, existing.id.toString())) },
                    ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            FormSection {
                FormRow(
                    stringResource(R.string.delete_expense), icon = Icons.Outlined.Delete, color = Barte.colors.negative,
                    enabled = !model.isSaving, onClick = { confirmsDelete = true },
                )
            }
        }
    }

    if (confirmsDelete) {
        ConfirmDialog(stringResource(R.string.delete_expense_question), null, stringResource(R.string.delete), { confirmsDelete = false }) { model.delete(onClose) }
    }
    ErrorDialog(model.error) { model.error = null }
}

fun memberName(member: Member?, me: UUID?): String = when {
    member == null -> tr(R.string.unknown)
    member.id == me -> tr(R.string.name_me, member.name)
    else -> member.name
}

@Composable
private fun AmountField(model: ExpenseEditorViewModel, startsFocused: Boolean) {
    val focus = remember { FocusRequester() }
    val label = stringResource(R.string.amount)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.displayMedium.amount(FontWeight.Bold)
    // As wide as its text, so amount and currency stay centered together while typing.
    val shown = model.amountText.ifEmpty { Money.editString(0) }
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { measurer.measure(shown, style, maxLines = 1, softWrap = false).size.width.toDp() } + 4.dp
    Row(
        Modifier.fillMaxWidth().clickable(null, indication = null) { focus.requestFocus() }.padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            model.amountText, { if (it.length <= 14) model.amountText = it },
            Modifier.weight(1f, fill = false).width(width).focusRequester(focus).semantics { contentDescription = label },
            textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End), singleLine = true,
            keyboardOptions = AmountKeyboard, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (model.amountText.isEmpty()) Text(Money.editString(0), color = muted.copy(alpha = 0.6f), style = style, maxLines = 1, softWrap = false)
                    field()
                }
            },
        )
        Text(Money.symbol(model.group.currency), color = muted, style = MaterialTheme.typography.headlineMedium)
    }
    LaunchedEffect(Unit) { if (startsFocused && model.amountText.isEmpty()) focus.requestFocus() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRow(date: LocalDate, onChange: (LocalDate) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    FormRow(stringResource(R.string.date), onClick = { isOpen = true }) {
        Text(Dates.shortWithYear(date), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!isOpen) return
    // The picker counts in UTC days; a day here has no time zone at all.
    val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = { isOpen = false },
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                isOpen = false
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = { isOpen = false }) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitSection(model: ExpenseEditorViewModel, focus: FocusManager) {
    val isWrong = (model.exactDifference ?: 0L) != 0L
    FormSection(
        stringResource(R.string.split_between), footer = model.footer, error = model.footer.takeIf { isWrong },
        headerAction = {
            if (model.mode == Mode.Equal) {
                TextButton(onClick = model::toggleAll) { Text(stringResource(if (model.allSelected) R.string.none else R.string.all)) }
            }
        },
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Mode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = model.mode == mode,
                    onClick = {
                        focus.clearFocus()
                        model.changeMode(mode)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, Mode.entries.size),
                ) { Text(stringResource(mode.title), maxLines = 1) }
            }
        }
        val shares = model.shares
        for (member in model.group.members) {
            when (model.mode) {
                Mode.Equal -> EqualRow(model, member, shares[member.id] ?: 0)
                Mode.Shares -> SharesRow(model, member, shares[member.id] ?: 0)
                Mode.Exact -> ExactRow(model, member)
            }
        }
    }
}

@Composable
private fun EqualRow(model: ExpenseEditorViewModel, member: Member, share: Long) {
    val selected = member.id in model.participants
    Row(
        Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) { model.toggle(member.id) }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(selected, onCheckedChange = null)
        MemberAvatar(member.name, isMe = member.id == model.me)
        Text(memberName(member, model.me), Modifier.weight(1f))
        if (selected && share > 0) {
            Text(Money.format(share, model.group.currency), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge.amount())
        }
    }
}

/** Shares mode: 2 for a couple, 0 for someone who isn't part of it. */
@Composable
private fun SharesRow(model: ExpenseEditorViewModel, member: Member, share: Long) {
    val weight = model.weights[member.id] ?: 0
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val amount = Money.format(share, model.group.currency)
    val state = if (weight == 0L) stringResource(R.string.not_involved)
    else stringResource(R.string.share_count_amount, trCount(R.plurals.share_count, weight.toInt()), amount)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MemberAvatar(member.name, isMe = member.id == model.me)
        Column(Modifier.weight(1f).padding(start = 8.dp).semantics(mergeDescendants = true) { stateDescription = state }) {
            Text(memberName(member, model.me), color = if (weight > 0) MaterialTheme.colorScheme.onSurface else muted)
            if (share > 0) Text(amount, color = muted, style = MaterialTheme.typography.bodyMedium.amount(FontWeight.Normal))
        }
        IconButton(onClick = { model.setWeight(member.id, weight - 1) }, enabled = weight > 0) {
            Icon(Icons.Filled.Remove, stringResource(R.string.fewer_shares, member.name))
        }
        Text(if (weight == 0L) "–" else "$weight×", Modifier.widthIn(min = 32.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge.amount())
        IconButton(onClick = { model.setWeight(member.id, weight + 1) }, enabled = weight < ExpenseEditorViewModel.MAX_WEIGHT) {
            Icon(Icons.Filled.Add, stringResource(R.string.more_shares, member.name))
        }
    }
}

/** Exact mode: a fixed amount per person. "Rest" puts what is still missing on them. */
@Composable
private fun ExactRow(model: ExpenseEditorViewModel, member: Member) {
    val label = stringResource(R.string.amount_for, member.name)
    val rest = stringResource(R.string.rest_to, member.name)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MemberAvatar(member.name, isMe = member.id == model.me)
        Text(memberName(member, model.me), Modifier.weight(1f))
        if (model.canTakeRest(member.id)) {
            TextButton(onClick = { model.assignRest(member.id) }, Modifier.semantics { contentDescription = rest }) { Text(stringResource(R.string.rest)) }
        }
        OutlinedTextField(
            model.exactTexts[member.id].orEmpty(), { model.setExact(member.id, it) }, Modifier.width(128.dp).semantics { contentDescription = label },
            placeholder = { Text(Money.editString(0), Modifier.fillMaxWidth(), textAlign = TextAlign.End) },
            suffix = { Text(Money.symbol(model.group.currency)) }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.amount().copy(textAlign = TextAlign.End), keyboardOptions = AmountKeyboard,
        )
    }
}
