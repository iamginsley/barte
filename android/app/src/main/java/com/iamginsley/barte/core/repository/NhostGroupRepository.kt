package com.iamginsley.barte.core.repository

import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.NhostApi
import com.iamginsley.barte.core.service.arguments
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** The same queries and SQL functions as in Barte/Core/Repositories/GroupRepository.swift. */
class NhostGroupRepository(private val api: NhostApi) : GroupRepository {
    /** The id an SQL function returned, or an error when it unexpectedly returned none. */
    private fun id(result: NhostApi.Result?): UUID = result?.id ?: throw BarteException.Server(null)

    override suspend fun fetchGroups(): List<SplitGroup> =
        api.query("query Groups { groups(order_by: { created_at: desc }) { ${GroupDocument.FIELDS} } }", type = GroupsAnswer.serializer())
            .groups.map { it.group() }

    // Groups

    override suspend fun createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: List<String>): UUID = id(
        api.call(
            "create_group", "p_name" to name, "p_currency" to currency, "p_color" to color.ordinal,
            "p_my_name" to myName, "p_other_names" to otherNames,
        ),
    )

    override suspend fun updateGroup(id: UUID, name: String, currency: String, color: CardColor) {
        api.call("update_group", "p_group_id" to id, "p_name" to name, "p_currency" to currency, "p_color" to color.ordinal)
    }

    override suspend fun leaveGroup(id: UUID) {
        api.call("leave_group", "p_group_id" to id)
    }

    override suspend fun remind(memberId: UUID, amountCents: Long, groupId: UUID) {
        api.call("remind", "p_group_id" to groupId, "p_member_id" to memberId, "p_amount_cents" to amountCents)
    }

    override suspend fun setClosed(closed: Boolean, groupId: UUID) {
        api.call("set_group_closed", "p_group_id" to groupId, "p_closed" to closed)
    }

    // Members

    override suspend fun addMember(name: String, groupId: UUID): UUID = id(api.call("add_member", "p_group_id" to groupId, "p_name" to name))

    override suspend fun renameMember(id: UUID, name: String) {
        api.call("rename_member", "p_member_id" to id, "p_name" to name)
    }

    override suspend fun removeMember(id: UUID) {
        api.call("remove_member", "p_member_id" to id)
    }

    // Expenses

    override suspend fun save(expense: Expense, groupId: UUID) {
        api.call(
            "save_expense",
            "p_id" to expense.id,
            "p_group_id" to groupId,
            "p_title" to expense.title,
            "p_amount_cents" to expense.amountCents,
            "p_spent_on" to expense.date.toString(),
            "p_payer_id" to expense.payerId,
            "p_participant_ids" to expense.participantIds,
            "p_is_settlement" to expense.isSettlement,
            "p_split_kind" to expense.split.kind,
            "p_split_values" to expense.splitValues,
        )
    }

    override suspend fun deleteExpense(id: UUID) {
        api.call("delete_expense", "p_id" to id)
    }

    // Joining

    override suspend fun previewInvite(code: String): InvitePreview =
        api.call("preview_invite", "p_code" to code)?.preview ?: throw BarteException.Server("invalid_code")

    override suspend fun joinGroup(code: String, memberId: UUID?, name: String?): UUID =
        id(api.call("join_group", "p_code" to code, "p_member_id" to memberId, "p_name" to name))

    // Payment details

    override suspend fun fetchPaymentDetails(): Map<UUID, PaymentDetails> =
        api.query("query Payments { payment_details { ${PaymentRow.FIELDS} } }", type = PaymentsAnswer.serializer())
            .rows.associate { it.userId to it.details() }

    override suspend fun savePaymentDetails(details: PaymentDetails) {
        api.call("set_payment_details", "p_paypal" to details.paypal, "p_iban" to details.iban, "p_account_holder" to details.accountHolder)
    }

    // Account

    override suspend fun deleteAccount() {
        api.call("delete_my_account")
    }

    override suspend fun setMyName(name: String): String = api.call("set_my_name", "p_name" to name)?.code ?: throw BarteException.Server(null)

    override suspend fun syncMyName(fallback: String?): String? = api.call("sync_my_name", "p_fallback" to fallback)?.code

    // History and chat

    override suspend fun fetchHistory(groupId: UUID, subjectId: UUID?): List<GroupEvent> {
        val variable = if (subjectId == null) "" else ", \$subject: uuid!"
        val filter = if (subjectId == null) "" else ", subject_id: { _eq: \$subject }"
        val variables = if (subjectId == null) arguments("group" to groupId) else arguments("group" to groupId, "subject" to subjectId)
        return api.query(
            "query History(\$group: uuid!$variable) { group_events(where: { group_id: { _eq: \$group }$filter }, " +
                "order_by: { created_at: desc }, limit: 300) { ${EventRow.FIELDS} } }",
            variables, HistoryAnswer.serializer(),
        ).rows.map { it.event() }
    }

    override suspend fun fetchChat(groupId: UUID): List<ChatMessage> = api.query(
        "query Chat(\$group: uuid!) { chat_messages(where: { group_id: { _eq: \$group } }, order_by: { created_at: desc }, limit: 300) { ${MessageRow.FIELDS} } }",
        arguments("group" to groupId), ChatAnswer.serializer(),
    ).rows.map { it.message() }.asReversed()

    override suspend fun sendMessage(id: UUID, body: String, expenseId: UUID?, groupId: UUID) {
        api.call("send_message", "p_id" to id, "p_group_id" to groupId, "p_body" to body, "p_expense_id" to expenseId)
    }

    override suspend fun deleteMessage(id: UUID) {
        api.call("delete_message", "p_id" to id)
    }

    override suspend fun markChatRead(groupId: UUID) {
        api.call("mark_chat_read", "p_group_id" to groupId)
    }

    override suspend fun setChatMuted(muted: Boolean, groupId: UUID) {
        api.call("set_chat_muted", "p_group_id" to groupId, "p_muted" to muted)
    }

    // Live updates. Hasura's permissions decide which rows these see, so they cover exactly this
    // person's groups. A UUID can't break out of the string, so it goes straight into the query.

    override fun chatChanges(groupId: UUID): Flow<Unit> = api.changes(
        listOf(
            """subscription { chat_messages(where: { group_id: { _eq: "$groupId" } }, order_by: { created_at: desc }, limit: 100) { id deleted_at } }""",
            """subscription { group_events(where: { group_id: { _eq: "$groupId" } }, order_by: { created_at: desc }, limit: 1) { id } }""",
        ),
    )

    override fun changes(): Flow<Unit> = api.changes(
        listOf(
            "subscription Groups { groups { id name currency color invite_code closed_at unread_messages members { id name user_id } expenses { id updated_at } } }",
            "subscription Payments { payment_details { user_id updated_at } }",
        ),
    )
}
