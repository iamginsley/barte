package com.iamginsley.barte.core.demo

import android.content.Context
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.GroupEvent.Kind
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.repository.GroupRepository
import com.iamginsley.barte.core.service.AccountService
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.SignInResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.util.UUID

private fun fail(hint: String): Nothing = throw BarteException.Server(hint)

/** Signs the demo person in and out without a server. */
class DemoAccountService(signedIn: Boolean) : AccountService {
    override val userId = MutableStateFlow(if (signedIn) DemoData.userId else null)

    override suspend fun signIn(activity: Context): SignInResult {
        userId.value = DemoData.userId
        return SignInResult.SignedIn(DemoData.ME)
    }

    override suspend fun signOut(context: Context) {
        userId.value = null
    }

    override fun usesApple() = false
}

/** In-memory repository with the server's rules: no server, changes live until the app quits. */
class DemoGroupRepository(private var groups: List<SplitGroup> = DemoData.groups()) : GroupRepository {
    private val reminded = HashSet<UUID>()
    private val muted = HashSet<UUID>()

    /** Newest last, like they happened, by group. */
    private val events = groups.associateTo(HashMap()) { it.id to DemoData.history(it) }
    private val messages = HashMap<UUID, List<ChatMessage>>()
    private val readAt = HashMap<UUID, Instant>()
    private val signals = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** Everyone else with the app has PayPal and a bank account; Dominik has nothing yet. */
    private val payments = groups.flatMap { it.members }.filter { it.usesApp && it.userId != DemoData.userId }.associateTo(HashMap()) {
        it.userId!! to PaymentDetails(it.name.lowercase() + "demo", "DE89370400440532013000", tr(R.string.demo_holder, it.name))
    }

    init {
        for (group in groups) {
            val chat = DemoData.chat(group)
            messages[group.id] = chat.messages
            readAt[group.id] = chat.readAt
        }
    }

    override fun changes(): Flow<Unit> = signals
    override fun chatChanges(groupId: UUID): Flow<Unit> = signals

    private fun find(groupId: UUID): SplitGroup = groups.firstOrNull { it.id == groupId } ?: fail("not_member")

    private fun update(groupId: UUID, change: (SplitGroup) -> SplitGroup) {
        find(groupId)
        groups = groups.map { if (it.id == groupId) change(it) else it }
        signals.tryEmit(Unit)
    }

    private fun log(kind: Kind, groupId: UUID, subject: UUID, old: GroupEvent.Snapshot? = null, new: GroupEvent.Snapshot? = null) {
        val event = GroupEvent(UUID.randomUUID(), kind, DemoData.userId, DemoData.ME, subject, old, new, Instant.now())
        events[groupId] = events[groupId].orEmpty() + event
    }

    override suspend fun fetchGroups(): List<SplitGroup> = groups.map { group ->
        val current = group.expenses.map { it.id }.toSet()
        val read = readAt[group.id] ?: Instant.EPOCH
        group.copy(
            editedExpenseIds = events[group.id].orEmpty().filter { it.kind == Kind.ExpenseChanged }.mapNotNull { it.subjectId }.toSet() intersect current,
            unreadMessages = messages[group.id].orEmpty().count { !it.isDeleted && it.authorId != DemoData.userId && it.createdAt > read },
            chatMuted = group.id in muted,
        )
    }

    // Groups

    override suspend fun createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: List<String>): UUID {
        val members = listOf(Member(UUID.randomUUID(), myName, DemoData.userId)) + otherNames.map { Member(UUID.randomUUID(), it) }
        val group = SplitGroup(UUID.randomUUID(), name, currency, color, Instant.now(), members, emptyList(), inviteCode = "NEU23456")
        groups = listOf(group) + groups
        signals.tryEmit(Unit)
        return group.id
    }

    override suspend fun updateGroup(id: UUID, name: String, currency: String, color: CardColor) = update(id) { group ->
        // Amounts aren't converted, so the currency stays once there are expenses.
        if (group.currency != currency && group.expenses.isNotEmpty()) fail("currency_locked")
        group.copy(name = name, currency = currency, color = color)
    }

    override suspend fun leaveGroup(id: UUID) {
        if (!find(id).canLeave(DemoData.userId)) fail("open_balance")
        groups = groups.filterNot { it.id == id }
        signals.tryEmit(Unit)
    }

    /** Nothing is pushed in the demo. */
    override suspend fun remind(memberId: UUID, amountCents: Long, groupId: UUID) {
        val group = find(groupId)
        val member = group.member(memberId) ?: fail("not_member")
        if (!member.usesApp) fail("no_app")
        if (group.balance(memberId) >= 0 || amountCents <= 0) fail("nothing_owed")
        if (!reminded.add(memberId)) fail("reminded_recently")
    }

    override suspend fun setClosed(closed: Boolean, groupId: UUID) {
        update(groupId) { group ->
            if (closed && !group.isClosed && !group.isSettled) fail("open_balances")
            group.copy(closedAt = if (closed) group.closedAt ?: Instant.now() else null)
        }
        log(if (closed) Kind.GroupClosed else Kind.GroupReopened, groupId, groupId)
    }

    // Members

    override suspend fun addMember(name: String, groupId: UUID): UUID {
        val member = Member(UUID.randomUUID(), name)
        update(groupId) { it.copy(members = it.members + member) }
        return member.id
    }

    private fun groupOf(memberId: UUID): SplitGroup = groups.firstOrNull { it.member(memberId) != null } ?: fail("member_not_found")

    override suspend fun renameMember(id: UUID, name: String) = update(groupOf(id).id) { group ->
        group.copy(members = group.members.map { if (it.id == id) it.copy(name = name) else it })
    }

    override suspend fun removeMember(id: UUID) = update(groupOf(id).id) { group ->
        if (group.isInvolved(id)) fail("member_involved")
        group.copy(members = group.members.filterNot { it.id == id })
    }

    // Expenses

    override suspend fun save(expense: Expense, groupId: UUID) {
        val old = find(groupId).expenses.firstOrNull { it.id == expense.id }?.let(DemoData::snapshot)
        val new = DemoData.snapshot(expense)
        val kind = if (old != null) Kind.ExpenseChanged else if (expense.isSettlement) Kind.SettlementAdded else Kind.ExpenseAdded
        if (old != new) log(kind, groupId, expense.id, old, new)
        update(groupId) { group ->
            val others = group.expenses.filterNot { it.id == expense.id }
            group.copy(expenses = (listOf(expense) + others).sortedByDescending { it.date }, closedAt = null)
        }
    }

    override suspend fun deleteExpense(id: UUID) {
        val group = groups.firstOrNull { group -> group.expenses.any { it.id == id } } ?: return
        val expense = group.expenses.first { it.id == id }
        log(if (expense.isSettlement) Kind.SettlementDeleted else Kind.ExpenseDeleted, group.id, id, old = DemoData.snapshot(expense))
        update(group.id) { it.copy(expenses = it.expenses - expense, closedAt = null) }
    }

    // Joining

    override suspend fun previewInvite(code: String): InvitePreview = when (code) {
        DemoData.INVITE_CODE -> groups.firstOrNull { it.inviteCode == code }
            ?.let { InvitePreview(it.id, it.name, it.currency, it.color.ordinal, isMember = true, members = emptyList()) } ?: fail("invalid_code")
        DemoData.OTHER_INVITE_CODE -> DemoData.invitePreview
        else -> fail("invalid_code")
    }

    override suspend fun joinGroup(code: String, memberId: UUID?, name: String?): UUID {
        val preview = previewInvite(code)
        if (preview.isMember || groups.any { it.id == preview.groupId }) return preview.groupId
        val members = preview.members.map { Member(it.id, it.name, if (it.isClaimed) UUID.randomUUID() else if (it.id == memberId) DemoData.userId else null) }
        val me = if (memberId == null) listOf(Member(UUID.randomUUID(), name ?: tr(R.string.demo_me), DemoData.userId)) else emptyList()
        groups = listOf(preview.card.copy(members = members + me, createdAt = Instant.now(), inviteCode = code)) + groups
        signals.tryEmit(Unit)
        return preview.groupId
    }

    // Payment details and account

    override suspend fun fetchPaymentDetails(): Map<UUID, PaymentDetails> = payments.toMap()

    override suspend fun savePaymentDetails(details: PaymentDetails) {
        if (details.isEmpty) payments.remove(DemoData.userId) else payments[DemoData.userId] = details
        signals.tryEmit(Unit)
    }

    override suspend fun deleteAccount() {
        groups = emptyList()
    }

    override suspend fun setMyName(name: String): String {
        val clean = name.trim().ifEmpty { fail("empty_name") }
        groups = groups.map { group -> group.copy(members = group.members.map { if (it.userId == DemoData.userId) it.copy(name = clean) else it }) }
        signals.tryEmit(Unit)
        return clean
    }

    override suspend fun syncMyName(fallback: String?): String = DemoData.ME

    // History and chat

    override suspend fun fetchHistory(groupId: UUID, subjectId: UUID?): List<GroupEvent> =
        events[groupId].orEmpty().filter { subjectId == null || it.subjectId == subjectId }.asReversed()

    override suspend fun fetchChat(groupId: UUID): List<ChatMessage> = messages[groupId].orEmpty()

    override suspend fun sendMessage(id: UUID, body: String, expenseId: UUID?, groupId: UUID) {
        val text = ChatMessage.cleaned(body) ?: fail("empty_message")
        val me = find(groupId).me(DemoData.userId)
        if (messages[groupId].orEmpty().any { it.id == id }) return
        delay(250)
        messages[groupId] = messages[groupId].orEmpty() + ChatMessage(id, me, DemoData.userId, text, expenseId, Instant.now())
        readAt[groupId] = Instant.now()
        signals.tryEmit(Unit)
    }

    override suspend fun deleteMessage(id: UUID) {
        val (groupId, list) = messages.entries.firstOrNull { (_, list) -> list.any { it.id == id && it.authorId == DemoData.userId && !it.isDeleted } }
            ?: fail("message_not_found")
        messages[groupId] = list.map { if (it.id == id) it.copy(body = null, expenseId = null, deletedAt = Instant.now()) else it }
        signals.tryEmit(Unit)
    }

    override suspend fun markChatRead(groupId: UUID) {
        readAt[groupId] = Instant.now()
        signals.tryEmit(Unit)
    }

    override suspend fun setChatMuted(muted: Boolean, groupId: UUID) {
        if (muted) this.muted += groupId else this.muted -= groupId
        signals.tryEmit(Unit)
    }
}
