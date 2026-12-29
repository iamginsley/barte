package com.iamginsley.barte.feature.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.GroupCard
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.MemberAvatar
import com.iamginsley.barte.design.PickerRow
import com.iamginsley.barte.design.SaveAction
import com.iamginsley.barte.design.gradient
import com.iamginsley.barte.design.tint
import java.util.UUID

@Composable
fun GroupEditorScreen(app: AppState, group: SplitGroup?, onClose: () -> Unit, onSaved: (UUID) -> Unit) {
    val model = viewModel { GroupEditorViewModel(app, group) }
    val focus = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }

    FormScreen(
        stringResource(if (model.isNew) R.string.new_group else R.string.edit_group), Leave.Close, onClose,
        actions = {
            SaveAction(stringResource(if (model.isNew) R.string.create else R.string.save), model.canSave, model.isSaving) {
                focus.clearFocus()
                model.save(onSaved)
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            GroupCard(model.preview, model.previewMe, Modifier.widthIn(max = 480.dp))
        }

        FormSection(footer = if (model.isCurrencyLocked) stringResource(R.string.currency_locked_help) else null) {
            OutlinedTextField(
                model.name, { model.name = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(nameFocus),
                label = { Text(stringResource(R.string.name)) }, placeholder = { Text(stringResource(R.string.group_name_hint)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            )
            ColorPicker(model.color) { model.color = it }
            if (model.isCurrencyLocked) {
                FormRow(stringResource(R.string.currency)) { Text(Money.nameAndSymbol(model.currency), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                PickerRow(stringResource(R.string.currency), model.currency, Money.currencies, Money::nameAndSymbol) { model.currency = it }
            }
        }

        People(model)
    }

    LaunchedEffect(Unit) { if (model.isNew && model.name.isEmpty()) nameFocus.requestFocus() }
    ErrorDialog(model.error, stringResource(R.string.not_saved)) { model.error = null }
}

@Composable
private fun People(model: GroupEditorViewModel) {
    var added by remember { mutableStateOf<UUID?>(null) }
    FormSection(
        stringResource(R.string.who_is_in),
        footer = stringResource(if (model.isNew) R.string.people_help_new else R.string.people_help_edit),
    ) {
        for (row in model.rows) {
            key(row.id) {
                PersonRow(model, row, takesFocus = row.id == added) { added = model.addRow() }
            }
        }
        FormRow(stringResource(R.string.add_person), icon = Icons.Filled.PersonAdd, color = MaterialTheme.colorScheme.primary, onClick = { added = model.addRow() })
    }
}

@Composable
private fun PersonRow(model: GroupEditorViewModel, row: GroupEditorViewModel.Row, takesFocus: Boolean, onNext: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        MemberAvatar(row.name, isMe = row.isMe)
        if (row.isFixed) {
            Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        } else {
            val focus = remember { FocusRequester() }
            val isLast = row.id == model.rows.last().id
            val manager = LocalFocusManager.current
            OutlinedTextField(
                row.name, { model.rename(row.id, it) }, Modifier.weight(1f).padding(vertical = 4.dp).focusRequester(focus),
                label = { Text(stringResource(if (row.isMe) R.string.your_name else R.string.name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = {
                    if (!isLast) manager.moveFocus(FocusDirection.Next)
                    else if (row.name.isNotBlank()) onNext()
                    else manager.clearFocus()
                }),
            )
            LaunchedEffect(takesFocus) { if (takesFocus) focus.requestFocus() }
        }
        when {
            row.isMe -> Text(stringResource(R.string.me), Modifier.padding(end = 12.dp), color = muted, style = MaterialTheme.typography.labelLarge)
            row.usesApp -> Icon(Icons.Filled.PhoneAndroid, stringResource(R.string.uses_barte), Modifier.padding(end = 12.dp).size(18.dp), tint = muted)
            row.canRemove -> IconButton(onClick = { model.remove(row) }) {
                Icon(Icons.Filled.Close, stringResource(R.string.remove_person, row.name.ifBlank { stringResource(R.string.name) }), tint = muted)
            }
        }
    }
}

@Composable
private fun ColorPicker(selected: CardColor, onSelect: (CardColor) -> Unit) {
    Row(Modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp)) {
        for (color in CardColor.entries) {
            val isSelected = color == selected
            val name = stringResource(color.title)
            Box(
                Modifier.size(Barte.minTap).clip(CircleShape).selectable(isSelected, role = Role.RadioButton) { onSelect(color) }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(40.dp).border(2.dp, if (isSelected) color.tint else Color.Transparent, CircleShape).padding(5.dp)
                        .background(color.gradient, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (isSelected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = Color.White) }
            }
        }
    }
}
