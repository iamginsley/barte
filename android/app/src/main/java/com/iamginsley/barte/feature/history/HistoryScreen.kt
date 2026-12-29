package com.iamginsley.barte.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.NoConnection
import com.iamginsley.barte.app.message
import com.iamginsley.barte.core.model.Dates
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.byDay
import com.iamginsley.barte.core.model.restorableIds
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteTopBar
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.design.SectionTitle
import com.iamginsley.barte.design.amount
import com.iamginsley.barte.design.listPadding
import com.iamginsley.barte.design.tint
import com.iamginsley.barte.design.vector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

class HistoryViewModel(private val app: AppState, private val groupId: UUID, private val expenseId: UUID?) : ViewModel() {
    /** Null until the first fetch worked. */
    var events by mutableStateOf<List<GroupEvent>?>(null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var restoring by mutableStateOf<UUID?>(null)
        private set
    var restoreError by mutableStateOf<String?>(null)

    suspend fun load() {
        val repository = app.repository ?: return
        try {
            events = repository.fetchHistory(groupId, expenseId)
            loadError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            loadError = BarteException.from(error).text
        }
    }

    /** Saves the deleted expense again under its old id; the history then shows who brought it back. */
    fun restore(event: GroupEvent, group: SplitGroup) {
        val expense = event.restoredExpense(group) ?: return
        if (restoring != null) return
        viewModelScope.launch {
            restoring = event.id
            restoreError = app.run { it.save(expense, group.id) }.message
            restoring = null
            load()
        }
    }
}

/**
 * What happened in a group, newest first, by day. With [expenseId], only one expense.
 * Nobody can change or delete these entries, so edits and deletions stay visible to everyone.
 */
@Composable
fun HistoryScreen(app: AppState, group: SplitGroup, expenseId: UUID?, onBack: () -> Unit) {
    val model = viewModel { HistoryViewModel(app, group.id, expenseId) }
    // Someone else changing something while this is open shows up here too.
    LaunchedEffect(group) { model.load() }

    Scaffold(topBar = { BarteTopBar(stringResource(R.string.history), Leave.Back, onBack, subtitle = group.name) }) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = Barte.maxWidth).fillMaxSize(), contentPadding = listPadding(padding)) {
                val events = model.events
                val error = model.loadError
                if (events == null) {
                    item { if (error == null) Loading() else NoConnection(error) { model.load() } }
                } else if (events.isEmpty()) {
                    item {
                        EmptyState(
                            Icons.Outlined.History, stringResource(R.string.no_history_yet),
                            stringResource(if (expenseId == null) R.string.history_empty else R.string.history_empty_expense),
                        )
                    }
                } else {
                    val restorable = if (group.isClosed) emptySet() else events.restorableIds(group)
                    for ((day, entries) in events.byDay()) {
                        item(key = "day-$day") { SectionTitle(day, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) }
                        items(entries, key = { it.id.toString() }) { event ->
                            EventRow(
                                event, group, app.userId, isRestoring = model.restoring != null,
                                onRestore = if (event.id in restorable) ({ model.restore(event, group) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
    ErrorDialog(model.restoreError, stringResource(R.string.not_restored)) { model.restoreError = null }
}

@Composable
private fun EventRow(event: GroupEvent, group: SplitGroup, userId: UUID?, isRestoring: Boolean, onRestore: (() -> Unit)?) {
    val wording = event.wording(group, userId)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Edits and deletions stand out: they are what someone might want to double-check.
        Box(
            Modifier.size(32.dp).background(if (event.isNotable) group.color.tint else colors.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(event.kind.vector, null, Modifier.size(16.dp), tint = if (event.isNotable) Color.White else colors.onSurfaceVariant) }
        Column(Modifier.weight(1f)) {
            Column(Modifier.semantics(mergeDescendants = true) { }) {
                Text(wording.headline)
                for (line in wording.details) {
                    Text(line, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium.amount(FontWeight.Normal))
                }
            }
            if (onRestore != null) {
                TextButton(onClick = onRestore, enabled = !isRestoring) {
                    Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.restore))
                }
            }
        }
        Text(Dates.time(event.createdAt), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.amount(FontWeight.Normal))
    }
}
