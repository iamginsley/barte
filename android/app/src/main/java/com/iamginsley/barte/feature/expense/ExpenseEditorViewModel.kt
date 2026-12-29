package com.iamginsley.barte.feature.expense

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.message
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.SplitMode
import com.iamginsley.barte.core.model.authorship
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.model.trCount
import com.iamginsley.barte.core.repository.GroupRepository
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/** Form state for adding or editing an expense: equally, by shares, or with fixed amounts per person. */
class ExpenseEditorViewModel(private val app: AppState, val group: SplitGroup, val existing: Expense?) : ViewModel() {
    enum class Mode(val title: Int) {
        Equal(R.string.split_mode_equal),
        Shares(R.string.split_mode_shares),
        Exact(R.string.split_mode_exact),
    }

    /** Fixed for the whole form, so saving twice after a lost connection doesn't add it twice. */
    private val id: UUID = existing?.id ?: UUID.randomUUID()
    val me: UUID? = group.me(app.userId)
    private val memberIds = group.members.map { it.id }

    var amountText by mutableStateOf(existing?.let { Money.editString(it.amountCents) }.orEmpty())
    var title by mutableStateOf(existing?.title.orEmpty())
    var payerId by mutableStateOf(existing?.payerId ?: me ?: memberIds.first())
    var date: LocalDate by mutableStateOf(existing?.date ?: LocalDate.now())
    var mode by mutableStateOf(
        when (existing?.split) {
            is SplitMode.Shares -> Mode.Shares
            is SplitMode.Exact -> Mode.Exact
            else -> Mode.Equal
        },
    )
        private set

    /** Who shares the expense in equal mode. */
    var participants by mutableStateOf((existing?.participantIds ?: memberIds).toSet())
        private set

    /** Weights in shares mode; 0 means not part of it. */
    var weights by mutableStateOf(memberIds.associateWith { if (it in participants) 1L else 0L } + (existing?.split as? SplitMode.Shares)?.weights.orEmpty())
        private set

    /** Typed amounts in exact mode. */
    var exactTexts by mutableStateOf((existing?.split as? SplitMode.Exact)?.amounts.orEmpty().texts())
        private set

    var isSaving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** Who added this expense and who changed it last; empty until the history is here. */
    var authorship by mutableStateOf<List<String>>(emptyList())
        private set

    init {
        if (existing != null) viewModelScope.launch {
            // Extra information: without it the form works just the same.
            authorship = app.fetch { it.fetchHistory(group.id, id) }.orEmpty().authorship(app.userId)
        }
    }

    private fun Map<UUID, Long>.texts(): Map<UUID, String> = filterValues { it > 0 }.mapValues { (_, cents) -> Money.editString(cents) }

    val amountCents: Long? get() = Money.parse(amountText)

    /** The people who pay part of this expense, in group order. */
    val selectedIds: List<UUID>
        get() = memberIds.filter { id ->
            when (mode) {
                Mode.Equal -> id in participants
                Mode.Shares -> (weights[id] ?: 0) > 0
                Mode.Exact -> (exactCents(id) ?: 0) > 0
            }
        }

    val allSelected: Boolean get() = participants.size == memberIds.size

    fun exactCents(id: UUID): Long? = exactTexts[id]?.let(Money::parse)

    /** Typed amounts minus the total: negative while something is missing. */
    val exactDifference: Long?
        get() = if (mode == Mode.Exact) amountCents?.let { amount -> memberIds.sumOf { exactCents(it) ?: 0 } - amount } else null

    private val split: SplitMode
        get() = when (mode) {
            Mode.Equal -> SplitMode.Equal
            Mode.Shares -> SplitMode.Shares(weights.filterValues { it > 0 })
            Mode.Exact -> SplitMode.Exact(selectedIds.associateWith { exactCents(it) ?: 0 })
        }

    val canSave: Boolean
        get() = (amountCents ?: 0) > 0 && selectedIds.isNotEmpty() && group.member(payerId) != null && (mode != Mode.Exact || exactDifference == 0L)

    private val draft: Expense
        get() = Expense(id, title.trim().ifEmpty { tr(R.string.expense) }, amountCents ?: 0, date, payerId, selectedIds, split = split)

    /** What each selected person pays, live while typing. */
    val shares: Map<UUID, Long> get() = draft.shares

    val footer: String?
        get() {
            val selected = selectedIds
            if (selected.isEmpty()) return tr(R.string.pick_someone)
            val amount = amountCents?.takeIf { it > 0 } ?: return null
            return when (mode) {
                Mode.Equal -> tr(
                    if (shares.values.toSet().size == 1) R.string.each_exactly else R.string.each_about,
                    Money.format(amount / selected.size, group.currency),
                )
                Mode.Shares -> {
                    val total = weights.values.filter { it > 0 }.sum()
                    tr(R.string.shares_hint, trCount(R.plurals.share_count, total.toInt()), Money.format(amount / total, group.currency))
                }
                Mode.Exact -> {
                    val difference = exactDifference ?: return null
                    val text = Money.format(abs(difference), group.currency)
                    if (difference == 0L) tr(R.string.exact_ok) else tr(if (difference < 0) R.string.exact_left else R.string.exact_too_much, text)
                }
            }
        }

    // Editing

    fun changeMode(newMode: Mode) {
        if (newMode == mode) return
        val current = selectedIds.toSet()
        val currentShares = shares
        when (newMode) {
            Mode.Equal -> participants = current
            Mode.Shares -> weights = memberIds.associateWith { if (it in current) max(weights[it] ?: 0, 1) else 0 }
            // Start from what each person pays now, so only the differences need typing.
            Mode.Exact -> exactTexts = currentShares.texts()
        }
        mode = newMode
    }

    fun toggle(id: UUID) {
        when (mode) {
            Mode.Equal -> participants = if (id in participants) participants - id else participants + id
            Mode.Shares -> setWeight(id, if ((weights[id] ?: 0) > 0) 0 else 1)
            Mode.Exact -> Unit
        }
    }

    fun toggleAll() {
        participants = if (allSelected) emptySet() else memberIds.toSet()
    }

    fun setWeight(id: UUID, weight: Long) {
        weights = weights + (id to weight.coerceIn(0, MAX_WEIGHT))
    }

    fun setExact(id: UUID, text: String) {
        exactTexts = exactTexts + (id to text)
    }

    /** True when the "Rest" button does something for this person. */
    fun canTakeRest(id: UUID): Boolean {
        val difference = exactDifference ?: return false
        return difference < 0 || (difference > 0 && (exactCents(id) ?: 0) > 0)
    }

    /** Puts what's still missing on this person (or takes off what's too much). */
    fun assignRest(id: UUID) {
        val value = max(0, (exactCents(id) ?: 0) - (exactDifference ?: return))
        setExact(id, if (value > 0) Money.editString(value) else "")
    }

    fun makeExpense(): Expense? = if (canSave) draft else null

    // Saving

    fun save(onDone: () -> Unit) {
        val expense = makeExpense() ?: return
        write(onDone) { it.save(expense, group.id) }
    }

    fun delete(onDone: () -> Unit) = write(onDone) { it.deleteExpense(id) }

    private fun write(onDone: () -> Unit, work: suspend (GroupRepository) -> Unit) {
        if (isSaving) return
        viewModelScope.launch {
            isSaving = true
            error = app.run(work).message
            isSaving = false
            if (error == null) onDone()
        }
    }

    companion object {
        const val MAX_WEIGHT = 20L
    }
}
