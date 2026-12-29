package com.iamginsley.barte.core.repository

import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Groups, their people and expenses. Reads are limited by Row Level Security, writes go through SQL functions. */
interface GroupRepository {
    suspend fun fetchGroups(): List<SplitGroup>

    suspend fun createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: List<String>): UUID
    suspend fun updateGroup(id: UUID, name: String, currency: String, color: CardColor)
    suspend fun leaveGroup(id: UUID)

    /** Pushes a reminder to someone who owes me [amountCents]; at most once a day per person. */
    suspend fun remind(memberId: UUID, amountCents: Long, groupId: UUID)

    /** Puts a group away for everyone in it, or brings it back. */
    suspend fun setClosed(closed: Boolean, groupId: UUID)

    suspend fun addMember(name: String, groupId: UUID): UUID
    suspend fun renameMember(id: UUID, name: String)
    suspend fun removeMember(id: UUID)

    /** Adds the expense, or changes the one with the same id. */
    suspend fun save(expense: Expense, groupId: UUID)
    suspend fun deleteExpense(id: UUID)

    suspend fun previewInvite(code: String): InvitePreview

    /** Joins as an unclaimed member, or as a new person when [memberId] is null. */
    suspend fun joinGroup(code: String, memberId: UUID?, name: String?): UUID

    /** Payment details of everyone this person shares a group with, and their own, by user id. */
    suspend fun fetchPaymentDetails(): Map<UUID, PaymentDetails>

    /** Empty details remove them. */
    suspend fun savePaymentDetails(details: PaymentDetails)

    suspend fun deleteAccount()

    /** The account name, used in every group; changing it renames this person everywhere. */
    suspend fun setMyName(name: String): String

    /** The account name after signing in; [fallback] names accounts that don't have one yet. */
    suspend fun syncMyName(fallback: String?): String?

    /** The group's history, newest first; only what concerns one expense or member with [subjectId]. */
    suspend fun fetchHistory(groupId: UUID, subjectId: UUID? = null): List<GroupEvent>

    /** The newest messages, oldest first. */
    suspend fun fetchChat(groupId: UUID): List<ChatMessage>

    /** [id] comes from the app, so sending again after a lost connection doesn't duplicate it. */
    suspend fun sendMessage(id: UUID, body: String, expenseId: UUID?, groupId: UUID)

    /** Only own messages; a placeholder stays. */
    suspend fun deleteMessage(id: UUID)
    suspend fun markChatRead(groupId: UUID)
    suspend fun setChatMuted(muted: Boolean, groupId: UUID)

    /** Signals new and deleted messages and new history entries in one group. */
    fun chatChanges(groupId: UUID): Flow<Unit>

    /** Signals whenever something in this person's groups changes, also from other people. */
    fun changes(): Flow<Unit>
}
