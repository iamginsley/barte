package com.iamginsley.barte.feature.groups

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.Outcome
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.tr
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/** Form state for creating a group or editing its name, color, currency and people. */
class GroupEditorViewModel(private val app: AppState, val existing: SplitGroup?) : ViewModel() {
    data class Row(
        val id: UUID,
        /** The stored member, null for people added in this form. */
        val memberId: UUID?,
        val name: String,
        val isMe: Boolean,
        val usesApp: Boolean = false,
        val canRemove: Boolean,
        /** People with the app carry their account name; only typed-in names can be changed here. */
        val isFixed: Boolean = false,
    )

    var name by mutableStateOf(existing?.name.orEmpty())
    var color by mutableStateOf(existing?.color ?: CardColor.entries.random())
    var currency by mutableStateOf(existing?.currency ?: "EUR")
    var rows by mutableStateOf(existing?.let(::rowsOf) ?: newRows())
        private set
    private val removed = mutableListOf<UUID>()

    var isSaving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    private fun rowsOf(group: SplitGroup): List<Row> {
        val me = group.me(app.userId)
        return group.members.map {
            Row(it.id, it.id, it.name, isMe = it.id == me, usesApp = it.usesApp, canRemove = !it.usesApp && !group.isInvolved(it.id), isFixed = it.usesApp)
        }
    }

    private fun newRows(): List<Row> = listOf(
        // Only an account without a name yet types one here; it becomes the account name.
        Row(UUID.randomUUID(), null, app.myName, isMe = true, canRemove = false, isFixed = app.myName.isNotEmpty()),
        emptyRow(),
    )

    private fun emptyRow() = Row(UUID.randomUUID(), null, "", isMe = false, canRemove = true)

    val isNew: Boolean get() = existing == null

    /**
     * Amounts are stored without a currency, so changing it would only relabel them. Once a group has
     * an expense or settlement, its currency stays (the server enforces this too).
     */
    val isCurrencyLocked: Boolean get() = existing?.expenses.orEmpty().isNotEmpty()

    private val namedRows: List<Row> get() = rows.filter { it.name.isNotBlank() }

    val canSave: Boolean
        get() = name.isNotBlank() && namedRows.isNotEmpty() &&
            // A new group needs my own name, so balances can say "Du".
            (!isNew || rows.first().name.isNotBlank())

    /** Live preview of the card while editing. */
    val preview: SplitGroup
        get() = SplitGroup(
            id = existing?.id ?: PREVIEW_ID, name = name.ifBlank { tr(R.string.new_group) }, currency = currency, color = color,
            createdAt = Instant.EPOCH, members = namedRows.map { Member(it.id, it.name, existing?.member(it.id)?.userId) },
            expenses = existing?.expenses.orEmpty(),
        )

    val previewMe: UUID? get() = rows.firstOrNull { it.isMe }?.id

    fun rename(id: UUID, name: String) {
        rows = rows.map { if (it.id == id && !it.isFixed) it.copy(name = name) else it }
    }

    /** Returns the new row, so it can get the focus. */
    fun addRow(): UUID = emptyRow().also { rows = rows + it }.id

    fun remove(row: Row) {
        if (!row.canRemove) return
        row.memberId?.let(removed::add)
        rows = rows - row
    }

    fun save(onSaved: (UUID) -> Unit) {
        if (!canSave || isSaving) return
        viewModelScope.launch {
            isSaving = true
            when (val result = write()) {
                is Outcome.Done -> onSaved(result.value)
                is Outcome.Failed -> error = result.message
            }
            isSaving = false
        }
    }

    private suspend fun write(): Outcome<UUID> {
        val name = name.trim()
        val people = namedRows.map { it.copy(name = it.name.trim()) }
        if (existing != null) {
            val renamed = people.filter { row -> !row.isFixed && row.memberId != null && existing.member(row.memberId)?.name != row.name }
            return app.run { repository ->
                repository.updateGroup(existing.id, name, if (isCurrencyLocked) existing.currency else currency, color)
                for (id in removed) repository.removeMember(id)
                for (row in renamed) repository.renameMember(row.memberId!!, row.name)
                for (row in people) if (row.memberId == null) repository.addMember(row.name, existing.id)
                existing.id
            }
        }
        val (me, others) = people.partition { it.isMe }
        return app.run { it.createGroup(name, currency, color, me.first().name, others.map { row -> row.name }) }
            .also { if (it is Outcome.Done) app.syncMyName() }
    }

    private companion object {
        val PREVIEW_ID: UUID = UUID(0, 0)
    }
}
