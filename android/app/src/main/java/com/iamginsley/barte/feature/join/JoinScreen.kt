package com.iamginsley.barte.feature.join

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.Outcome
import com.iamginsley.barte.core.model.InviteLink
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.GroupCard
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.design.MemberAvatar
import com.iamginsley.barte.design.SaveAction
import com.iamginsley.barte.feature.about.rememberNotificationRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/** Joining a group with an invite code: look it up, pick who I am, join. */
class JoinViewModel(private val app: AppState, code: String?) : ViewModel() {
    sealed interface Step {
        data object EnterCode : Step
        data object Loading : Step
        data class Choose(val preview: InvitePreview) : Step
        data class AlreadyMember(val groupId: UUID) : Step
    }

    /** Which name I'll be: an unclaimed member, or a new person. */
    sealed interface Choice {
        data class Existing(val memberId: UUID) : Choice
        data object New : Choice
    }

    var step by mutableStateOf<Step>(if (code == null) Step.EnterCode else Step.Loading)
        private set
    var codeText by mutableStateOf(code.orEmpty())
    var choice by mutableStateOf<Choice?>(null)
    var newName by mutableStateOf(app.myName)

    /** The account already has a name, so joining as a new person needs no typing. */
    val hasAccountName = app.myName.isNotEmpty()
    var isJoining by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        if (code != null) lookUp()
    }

    val code: String? get() = InviteLink.normalize(codeText)

    val canJoin: Boolean
        get() = when (choice) {
            is Choice.Existing -> true
            Choice.New -> newName.isNotBlank()
            null -> false
        }

    fun lookUp() {
        val repository = app.repository
        val code = code
        if (repository == null || code == null) {
            step = Step.EnterCode
            error = tr(R.string.not_a_code)
            return
        }
        step = Step.Loading
        error = null
        viewModelScope.launch {
            try {
                show(repository.previewInvite(code))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                step = Step.EnterCode
                error = BarteException.from(failure).text
            }
        }
    }

    private fun show(preview: InvitePreview) {
        if (preview.isMember) {
            step = Step.AlreadyMember(preview.groupId)
            return
        }
        val open = preview.members.filterNot { it.isClaimed }
        // Suggest the unclaimed name that matches mine; with nobody to pick, I'm new.
        val match = open.firstOrNull { it.name.equals(app.myName, ignoreCase = true) }
        choice = if (match != null) Choice.Existing(match.id) else if (open.isEmpty()) Choice.New else null
        step = Step.Choose(preview)
    }

    fun join(onJoined: (UUID) -> Unit) {
        val code = code ?: return
        val choice = choice ?: return
        if (isJoining || !canJoin) return
        viewModelScope.launch {
            isJoining = true
            val memberId = (choice as? Choice.Existing)?.memberId
            when (val result = app.run { it.joinGroup(code, memberId, if (memberId == null) newName.trim() else null) }) {
                is Outcome.Done -> {
                    app.syncMyName()
                    onJoined(result.value)
                }
                is Outcome.Failed -> error = result.message
            }
            isJoining = false
        }
    }
}

/** Opens from an invite link or "Mit Code beitreten": shows the group's card and asks who I am. */
@Composable
fun JoinScreen(app: AppState, code: String?, onClose: () -> Unit, onJoined: (UUID) -> Unit) {
    val model = viewModel { JoinViewModel(app, code) }
    val focus = LocalFocusManager.current
    val askForNotifications = rememberNotificationRequest()
    val join = {
        focus.clearFocus()
        model.join { id ->
            // Now the others' expenses matter: ask once whether Barte may tell about them.
            askForNotifications()
            onJoined(id)
        }
    }
    val step = model.step
    FormScreen(
        stringResource(R.string.join), Leave.Close, onClose,
        actions = { if (step is JoinViewModel.Step.Choose) SaveAction(stringResource(R.string.join), model.canJoin, model.isJoining, join) },
    ) {
        when (step) {
            JoinViewModel.Step.EnterCode -> EnterCode(model)
            JoinViewModel.Step.Loading -> Loading()
            is JoinViewModel.Step.AlreadyMember ->
                EmptyState(Icons.Filled.Verified, stringResource(R.string.already_in), stringResource(R.string.already_in_stack), tint = Barte.colors.positive) {
                    Button(onClick = { onJoined(step.groupId) }) { Text(stringResource(R.string.open_group)) }
                }
            is JoinViewModel.Step.Choose -> Chooser(model, step.preview, join)
        }
    }
}

@Composable
private fun EnterCode(model: JoinViewModel) {
    val focus = remember { FocusRequester() }
    FormSection(footer = stringResource(R.string.code_help), error = model.error) {
        OutlinedTextField(
            model.codeText, { model.codeText = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            label = { Text(stringResource(R.string.invite_code)) }, placeholder = { Text(stringResource(R.string.code_hint)) }, singleLine = true,
            isError = model.error != null, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.lookUp() }),
        )
    }
    Button(onClick = model::lookUp, Modifier.fillMaxWidth().heightIn(min = Barte.minTap), enabled = model.code != null) {
        Text(stringResource(R.string.search_group))
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun Chooser(model: JoinViewModel, preview: InvitePreview, onJoin: () -> Unit) {
    val (taken, open) = preview.members.partition { it.isClaimed }
    val focus = LocalFocusManager.current
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        GroupCard(preview.card, null, Modifier.widthIn(max = 480.dp), showsStatus = false)
    }
    FormSection(
        stringResource(R.string.who_are_you), footer = if (open.isEmpty()) null else stringResource(R.string.claim_help), error = model.error,
    ) {
        Column(Modifier.selectableGroup()) {
            for (person in open) {
                val choice = JoinViewModel.Choice.Existing(person.id)
                ChoiceRow(model.choice == choice, onSelect = {
                    focus.clearFocus()
                    model.choice = choice
                }) {
                    MemberAvatar(person.name, isMe = model.choice == choice)
                    Text(person.name)
                }
            }
            val isNew = model.choice == JoinViewModel.Choice.New
            ChoiceRow(isNew, onSelect = { model.choice = JoinViewModel.Choice.New }) {
                MemberAvatar(model.newName, isMe = isNew)
                if (model.hasAccountName) {
                    Text(if (open.isEmpty()) model.newName else stringResource(R.string.join_as_new, model.newName))
                } else {
                    OutlinedTextField(
                        model.newName, { model.newName = it },
                        Modifier.weight(1f).onFocusChanged { if (it.isFocused) model.choice = JoinViewModel.Choice.New },
                        label = { Text(stringResource(if (open.isEmpty()) R.string.your_name else R.string.not_listed_name)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onJoin() }),
                    )
                }
            }
        }
    }
    if (taken.isNotEmpty()) {
        FormSection(stringResource(R.string.already_using)) {
            for (person in taken) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Barte.minTap).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    MemberAvatar(person.name)
                    Text(person.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(selected: Boolean, onSelect: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        content()
    }
}
