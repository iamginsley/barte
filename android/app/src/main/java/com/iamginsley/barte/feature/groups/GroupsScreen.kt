package com.iamginsley.barte.feature.groups

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.NoConnection
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteLogo
import com.iamginsley.barte.design.ColorChip
import com.iamginsley.barte.design.GroupCard
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.rememberReduceMotion
import com.iamginsley.barte.design.tint
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

/** Home: all groups as a stack of cards, like in a wallet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(app: AppState, onOpen: (UUID) -> Unit, onNew: () -> Unit, onJoin: () -> Unit, onAbout: () -> Unit) {
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onJoin) { Icon(Icons.Outlined.GroupAdd, stringResource(R.string.join_with_code)) }
                    IconButton(onClick = onAbout) { Icon(Icons.Outlined.Info, stringResource(R.string.about)) }
                },
            )
        },
        floatingActionButton = {
            if (app.groups.isNotEmpty()) {
                // TalkBack reads the icon's label; Material leaves the text out.
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.new_group)) }, icon = { Icon(Icons.Filled.Add, stringResource(R.string.new_group)) }, onClick = onNew,
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    app.reload()
                    isRefreshing = false
                }
            },
            Modifier.fillMaxSize().padding(padding),
        ) {
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    val error = app.loadError
                    when {
                        !app.hasLoaded -> Loading()
                        app.groups.isNotEmpty() -> Content(app, onOpen)
                        error != null -> NoConnection(error) { app.reload() }
                        else -> NoGroups(onNew, onJoin)
                    }
                }
            }
        }
    }
}

@Composable
private fun Content(app: AppState, onOpen: (UUID) -> Unit) {
    val open = app.groups.filterNot { it.isClosed }
    val closed = app.groups.filter { it.isClosed }.sortedByDescending { it.closedAt }
    Summary(app, open)
    CardStack(open, app.userId, onOpen)
    if (closed.isNotEmpty()) ClosedGroups(app, closed, onOpen)
}

/** One line per currency: what I get or owe across all groups that are still open. */
@Composable
private fun Summary(app: AppState, open: List<SplitGroup>) {
    val totals = open.groupBy { it.currency }.mapValues { (_, groups) -> groups.sumOf { it.balance(it.me(app.userId)) } }
        .filterValues { it != 0L }.toSortedMap()
    if (totals.isEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Verified, null, tint = Barte.colors.positive)
            Text(stringResource(R.string.square_everywhere), color = Barte.colors.positive, style = MaterialTheme.typography.titleSmall)
        }
        return
    }
    Column(Modifier.semantics(mergeDescendants = true) { }) {
        for ((currency, total) in totals) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (total > 0) R.string.total_you_get else R.string.total_you_owe),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(Money.format(abs(total), currency), color = Barte.balance(total), style = MaterialTheme.typography.titleMedium.amount())
            }
        }
    }
}

/** Later cards lie on top, so each covers all but the top strip of the one before. */
@Composable
private fun CardStack(groups: List<SplitGroup>, userId: UUID?, onOpen: (UUID) -> Unit) {
    // Enough for the name and my balance, also with large fonts.
    val peek = 40.dp + 46.dp * LocalDensity.current.fontScale
    val reduceMotion = rememberReduceMotion()
    Layout({
        for (group in groups) {
            val touch = remember(group.id) { MutableInteractionSource() }
            val pressed by touch.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed && !reduceMotion) 0.97f else 1f, label = "press")
            Box(
                Modifier.scale(scale).clip(RoundedCornerShape(Barte.cardRadius))
                    .clickable(touch, indication = null, role = Role.Button) { onOpen(group.id) },
            ) { GroupCard(group, group.me(userId)) }
        }
    }) { measurables, constraints ->
        val cards = measurables.map { it.measure(constraints.copy(minWidth = constraints.maxWidth, minHeight = 0)) }
        var y = 0
        val tops = cards.map { card -> y.also { y += min(peek.roundToPx(), card.height) } }
        layout(constraints.maxWidth, if (cards.isEmpty()) 0 else tops.last() + cards.last().height) {
            cards.forEachIndexed { index, card -> card.place(0, tops[index]) }
        }
    }
}

/** Put-away groups, folded under the stack so the cards stay about what is going on now. */
@Composable
private fun ClosedGroups(app: AppState, groups: List<SplitGroup>, onOpen: (UUID) -> Unit) {
    var isOpen by remember { mutableStateOf(app.preferences.showsClosedGroups) }
    val rotation by animateFloatAsState(if (isOpen) 180f else 0f, label = "chevron")
    val state = stringResource(if (isOpen) R.string.expanded else R.string.collapsed)
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                isOpen = !isOpen
                app.preferences.showsClosedGroups = isOpen
            }.semantics { stateDescription = state }.heightIn(min = Barte.minTap).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.closed), style = MaterialTheme.typography.titleMedium)
            Text("${groups.size}", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Filled.ExpandMore, null, Modifier.rotate(rotation), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(isOpen) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(vertical = 4.dp)) { for (group in groups) ClosedRow(group) { onOpen(group.id) } }
            }
        }
    }
}

@Composable
private fun ClosedRow(group: SplitGroup, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ColorChip(group.color.tint) { Icon(Icons.Filled.Check, null) }
        Column {
            Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            group.closedDateText?.let {
                Text(stringResource(R.string.closed_on, it), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun NoGroups(onNew: () -> Unit, onJoin: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BarteLogo(Modifier.padding(bottom = 8.dp), size = 120.dp)
        Text(stringResource(R.string.no_groups_yet), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.no_groups_text), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(onClick = onNew, Modifier.widthIn(min = 240.dp).heightIn(min = Barte.minTap)) { Text(stringResource(R.string.create_group)) }
        TextButton(onClick = onJoin) { Text(stringResource(R.string.join_with_code)) }
    }
}
