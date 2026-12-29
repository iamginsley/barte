package com.iamginsley.barte.feature.chat

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.NoConnection
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.ChatTimeline
import com.iamginsley.barte.core.model.ChatTimeline.Delivery
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.ExpenseIcon
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.Legal
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.listed
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteTopBar
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.design.MemberAvatar
import com.iamginsley.barte.design.SectionTitle
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.copy
import com.iamginsley.barte.design.dismissKeyboardOnTap
import com.iamginsley.barte.design.openLink
import com.iamginsley.barte.design.tint
import com.iamginsley.barte.design.vector
import com.iamginsley.barte.feature.groupdetail.InviteSheet
import java.util.UUID

private val AvatarSize = 28.dp
private val BubbleShape = RoundedCornerShape(18.dp)

/**
 * A group's chat. The history runs through it as small lines, so a question sits right below the
 * change it is about. Own messages are in the group's card color.
 */
@Composable
fun ChatScreen(app: AppState, group: SplitGroup, referenceId: UUID?, onBack: () -> Unit, onOpenExpense: (UUID) -> Unit) {
    val model = viewModel { ChatViewModel(app, group.id, group.expenses.firstOrNull { it.id == referenceId }) }
    val lifecycle = LocalLifecycleOwner.current
    var showsInvite by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow() } }

    Scaffold(
        topBar = {
            BarteTopBar(stringResource(R.string.chat), Leave.Back, onBack, subtitle = group.name) {
                if (group.isShared) MuteButton(group.chatMuted) { model.setMuted(!group.chatMuted) }
            }
        },
        bottomBar = { if (group.isShared) Composer(model, group, startsFocused = referenceId != null) },
    ) { padding ->
        // Opened from an expense, tapping it again would only stack another editor.
        val open = if (referenceId == null) onOpenExpense else null
        Messages(app, model, group, open, onInvite = { showsInvite = true }, Modifier.padding(padding))
    }

    if (showsInvite) InviteSheet(group) { showsInvite = false }
    ErrorDialog(model.actionError) { model.actionError = null }
}

@Composable
private fun MuteButton(isMuted: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (isMuted) R.string.muted else R.string.notifications_on)
    IconButton(onClick = onClick, Modifier.semantics { stateDescription = state }) {
        if (isMuted) Icon(Icons.Outlined.NotificationsOff, stringResource(R.string.turn_on_notifications))
        else Icon(Icons.Outlined.Notifications, stringResource(R.string.mute))
    }
}

@Composable
private fun Messages(app: AppState, model: ChatViewModel, group: SplitGroup, onOpen: ((UUID) -> Unit)?, onInvite: () -> Unit, modifier: Modifier) {
    val list = rememberLazyListState()
    // Newest first, because the list grows from the bottom.
    val entries = model.entries.asReversed()
    val newest = entries.firstOrNull()
    val isMine = (newest as? ChatTimeline.Entry.Bubble)?.isMine == true

    // Stay at the bottom for new messages, unless someone is reading further up. Asked for before the
    // list is laid out, because it would hold on to the message that was at the bottom until now.
    val lastSeen = remember { arrayOfNulls<String>(1) }
    SideEffect {
        if (newest?.key != lastSeen[0] && (isMine || list.firstVisibleItemIndex <= 1)) list.requestScrollToItem(0)
        lastSeen[0] = newest?.key
    }

    Box(modifier.fillMaxSize().dismissKeyboardOnTap(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = Barte.maxWidth).fillMaxSize().padding(horizontal = 12.dp), list, reverseLayout = true,
            verticalArrangement = Arrangement.Top,
        ) {
            items(entries, key = { it.key }) { entry ->
                when (entry) {
                    is ChatTimeline.Entry.Day -> SectionTitle(entry.title, Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp).padding(horizontal = 8.dp))
                    is ChatTimeline.Entry.Event -> EventLine(entry.event, group, app.userId, onOpen)
                    is ChatTimeline.Entry.Bubble -> Bubble(entry, group, model, onOpen)
                }
            }
            item(key = "intro") {
                val error = model.loadError
                Column {
                    if (group.isShared) Intro(group) else Lonely(app, group, onInvite)
                    if (!model.hasLoaded) Loading() else if (error != null && entries.isEmpty()) NoConnection(error) { model.refresh() }
                }
            }
        }
    }
}

@Composable
private fun Intro(group: SplitGroup) {
    Text(
        stringResource(R.string.chat_intro, group.name), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
    )
}

/** Nobody else in the group uses the app yet: nothing to write to, so the way there instead. */
@Composable
private fun Lonely(app: AppState, group: SplitGroup, onInvite: () -> Unit) {
    val others = group.members.filter { it.userId != app.userId }.map { it.name }
    val text = when {
        others.isEmpty() -> stringResource(R.string.chat_lonely, group.name)
        else -> stringResource(R.string.chat_lonely_named, if (others.size <= 2) others.listed(R.string.list_and) else stringResource(R.string.the_others))
    }
    EmptyState(Icons.Outlined.Forum, stringResource(R.string.nobody_chatting), text) {
        Button(onClick = onInvite) { Text(stringResource(R.string.invite)) }
    }
}

/** A history entry in the chat: one quiet line. Edits and deletions read a bit stronger. */
@Composable
private fun EventLine(event: GroupEvent, group: SplitGroup, userId: UUID?, onOpen: ((UUID) -> Unit)?) {
    val color = if (event.isNotable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val expense = group.expenses.firstOrNull { it.id == event.subjectId && !it.isSettlement }
    val click = if (expense != null && onOpen != null) {
        Modifier.clickable(onClickLabel = stringResource(R.string.opens_expense)) { onOpen(expense.id) }.heightIn(min = Barte.minTap)
    } else Modifier
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(click).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(event.kind.vector, null, Modifier.size(14.dp), tint = color)
        Text(eventLine(event, group, userId), color = color, style = MaterialTheme.typography.bodySmall.amount(FontWeight.Normal), textAlign = TextAlign.Center)
    }
}

/** Edits show what changed; added and deleted expenses just their amount (the details are a tap away). */
internal fun eventLine(event: GroupEvent, group: SplitGroup, userId: UUID?): String {
    val wording = event.wording(group, userId)
    val first = wording.details.firstOrNull() ?: return wording.headline
    val detail = when (event.kind) {
        GroupEvent.Kind.ExpenseAdded, GroupEvent.Kind.ExpenseDeleted -> first.substringBefore(" · ")
        else -> first
    }
    return "${wording.headline} · $detail"
}

/** One message: a bubble, the author's name and avatar for others, and the time after a run. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(bubble: ChatTimeline.Entry.Bubble, group: SplitGroup, model: ChatViewModel, onOpen: ((UUID) -> Unit)?) {
    val message = bubble.message
    val author = group.member(message.memberId)?.name ?: stringResource(R.string.removed_person)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val besideAvatar = AvatarSize + 8.dp
    Column(
        Modifier.fillMaxWidth().padding(top = if (bubble.startsRun) 10.dp else 2.dp),
        horizontalAlignment = if (bubble.isMine) Alignment.End else Alignment.Start,
    ) {
        if (bubble.startsRun && !bubble.isMine && group.members.count { it.usesApp } > 2) {
            Text(author, Modifier.padding(start = besideAvatar + 12.dp), color = muted, style = MaterialTheme.typography.labelMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            when {
                bubble.isMine -> Spacer(Modifier.width(52.dp))
                bubble.endsRun -> MemberAvatar(author, size = AvatarSize)
                else -> Spacer(Modifier.width(AvatarSize))
            }
            Box(Modifier.weight(1f, fill = false).padding(end = if (bubble.isMine) 0.dp else 40.dp)) {
                if (message.isDeleted) DeletedBubble(bubble.isMine, author) else BubbleContent(bubble, author, group, model, onOpen)
            }
        }
        when (bubble.delivery) {
            Delivery.Sending -> Text(stringResource(R.string.sending), color = muted, style = MaterialTheme.typography.labelSmall)
            Delivery.Failed -> TextButton(onClick = { model.retry(message) }) {
                Icon(Icons.Filled.ErrorOutline, null, Modifier.padding(end = 6.dp).size(16.dp), tint = Barte.colors.negative)
                Text(stringResource(R.string.not_sent), color = Barte.colors.negative)
            }
            Delivery.Sent -> if (bubble.endsRun) {
                Text(
                    Dates.time(message.createdAt), Modifier.padding(start = if (bubble.isMine) 0.dp else besideAvatar + 4.dp, end = 4.dp),
                    color = muted, style = MaterialTheme.typography.labelSmall.amount(FontWeight.Normal),
                )
            }
        }
    }
}

@Composable
private fun DeletedBubble(isMine: Boolean, author: String) {
    val label = if (isMine) stringResource(R.string.my_message_deleted) else stringResource(R.string.message_deleted_by, author)
    Text(
        stringResource(R.string.message_deleted),
        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, BubbleShape).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = label },
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontStyle = FontStyle.Italic,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BubbleContent(bubble: ChatTimeline.Entry.Bubble, author: String, group: SplitGroup, model: ChatViewModel, onOpen: ((UUID) -> Unit)?) {
    val message = bubble.message
    val expense = group.expenses.firstOrNull { it.id == message.expenseId }
    val label = listOfNotNull(
        if (bubble.isMine) tr(R.string.you) else author, expense?.let { tr(R.string.about_expense, it.title) }, message.body, Dates.time(message.createdAt),
    ).joinToString(", ")
    var showsMenu by remember { mutableStateOf(false) }
    Surface(
        Modifier.alpha(if (bubble.delivery == Delivery.Sending) 0.6f else 1f), BubbleShape,
        color = if (bubble.isMine) group.color.tint else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (bubble.isMine) Color.White else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.combinedClickable(
                onLongClickLabel = stringResource(R.string.message_actions), onLongClick = { showsMenu = true },
                onClickLabel = if (expense != null && onOpen != null) stringResource(R.string.opens_expense) else null,
                onClick = { if (expense != null && !expense.isSettlement) onOpen?.invoke(expense.id) },
            ).semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (expense != null) Reference(expense, group, onTint = bubble.isMine)
            Text(message.body.orEmpty())
        }
    }
    MessageMenu(showsMenu, { showsMenu = false }, bubble, group, model)
}

@Composable
private fun MessageMenu(isOpen: Boolean, onDismiss: () -> Unit, bubble: ChatTimeline.Entry.Bubble, group: SplitGroup, model: ChatViewModel) {
    val context = LocalContext.current
    val message = bubble.message

    @Composable
    fun Entry(text: Int, isDestructive: Boolean = false, action: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(text), color = if (isDestructive) Barte.colors.negative else Color.Unspecified) },
        onClick = {
            onDismiss()
            action()
        },
    )

    DropdownMenu(isOpen, onDismissRequest = onDismiss) {
        Entry(R.string.copy) { context.copy(message.body.orEmpty()) }
        when {
            bubble.delivery == Delivery.Failed -> {
                Entry(R.string.send_again) { model.retry(message) }
                Entry(R.string.discard, isDestructive = true) { model.discard(message) }
            }
            bubble.isMine && bubble.delivery == Delivery.Sent -> Entry(R.string.delete, isDestructive = true) { model.delete(message) }
            !bubble.isMine -> Entry(R.string.report) { context.openLink(reportLink(message, group)) }
        }
    }
}

/** A prepared email; the address is the contact from the privacy policy, and nothing goes out by itself. */
private fun reportLink(message: ChatMessage, group: SplitGroup): String {
    val body = tr(R.string.report_body, group.name, message.id.toString(), message.body.orEmpty())
    return "mailto:${Legal.CONTACT}?subject=${Uri.encode(tr(R.string.report_subject))}&body=${Uri.encode(body)}"
}

/** "Einkauf Spar · 186,40 €" with the expense's icon, inside a bubble or above the text field. */
@Composable
private fun Reference(expense: Expense, group: SplitGroup, onTint: Boolean, modifier: Modifier = Modifier) {
    val title = if (expense.isSettlement) stringResource(R.string.settlement) else expense.title
    val amount = Money.format(expense.amountCents, group.currency)
    val label = stringResource(R.string.reference_label, title, amount)
    Row(
        // Black at 18 % keeps white text at 4.5:1 on every card color.
        modifier.background(if (onTint) Color.Black.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp).semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ExpenseIcon.of(expense.title, expense.isSettlement).vector, null, Modifier.size(16.dp), tint = LocalContentColor.current)
        Text("$title · $amount", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.amount(FontWeight.Medium))
    }
}

@Composable
private fun Composer(model: ChatViewModel, group: SplitGroup, startsFocused: Boolean) {
    val focus = remember { FocusRequester() }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = Barte.maxWidth).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                model.reference?.let { reference ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Reference(reference, group, onTint = false) }
                            IconButton(onClick = { model.reference = null }) { Icon(Icons.Filled.Close, stringResource(R.string.no_reference)) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    OutlinedTextField(
                        model.draft, model::write, Modifier.weight(1f).focusRequester(focus), placeholder = { Text(stringResource(R.string.message)) },
                        maxLines = 6, shape = RoundedCornerShape(28.dp), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    FilledIconButton(
                        onClick = model::send, Modifier.padding(bottom = 4.dp).size(Barte.minTap), enabled = model.canSend,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = group.color.tint, contentColor = Color.White),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send)) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (startsFocused) focus.requestFocus() }
}
