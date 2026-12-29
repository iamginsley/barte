package com.iamginsley.barte.core.repository

import com.iamginsley.barte.core.model.CardColor
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.service.Backend
import com.iamginsley.barte.core.service.LiveUpdates
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

/**
 * Arguments for the SQL functions. Missing values are sent as an explicit null: the API finds a
 * function by its argument names, so leaving one out could mean "no such function".
 */
internal fun arguments(vararg values: Pair<String, Any?>): JsonObject = JsonObject(values.associate { (name, value) -> name to json(value) })

private fun json(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Iterable<*> -> JsonArray(value.map(::json))
    is String, is UUID -> JsonPrimitive(value.toString())
    else -> error("No JSON for ${value::class}")
}

class SupabaseGroupRepository(private val client: SupabaseClient) : GroupRepository {
    /** Calls one of the SQL functions in supabase/migrations and returns its JSON answer. */
    private suspend fun call(function: String, vararg values: Pair<String, Any?>): String =
        client.postgrest.rpc(function, arguments(*values)).data

    private inline fun <reified T> decode(json: String): T = Backend.json.decodeFromString(json)

    private fun uuid(json: String): UUID = UUID.fromString(decode<String>(json))

    override suspend fun fetchGroups(): List<SplitGroup> = decode<List<GroupDocument>>(call("my_groups")).map { it.group() }

    // Groups

    override suspend fun createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: List<String>): UUID = uuid(
        call(
            "create_group", "p_name" to name, "p_currency" to currency, "p_color" to color.ordinal,
            "p_my_name" to myName, "p_other_names" to otherNames,
        ),
    )

    override suspend fun updateGroup(id: UUID, name: String, currency: String, color: CardColor) {
        call("update_group", "p_group_id" to id, "p_name" to name, "p_currency" to currency, "p_color" to color.ordinal)
    }

    override suspend fun leaveGroup(id: UUID) {
        call("leave_group", "p_group_id" to id)
    }

    override suspend fun remind(memberId: UUID, amountCents: Long, groupId: UUID) {
        call("remind", "p_group_id" to groupId, "p_member_id" to memberId, "p_amount_cents" to amountCents)
    }

    override suspend fun setClosed(closed: Boolean, groupId: UUID) {
        call("set_group_closed", "p_group_id" to groupId, "p_closed" to closed)
    }

    // Members

    override suspend fun addMember(name: String, groupId: UUID): UUID = uuid(call("add_member", "p_group_id" to groupId, "p_name" to name))

    override suspend fun renameMember(id: UUID, name: String) {
        call("rename_member", "p_member_id" to id, "p_name" to name)
    }

    override suspend fun removeMember(id: UUID) {
        call("remove_member", "p_member_id" to id)
    }

    // Expenses

    override suspend fun save(expense: Expense, groupId: UUID) {
        call(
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
        call("delete_expense", "p_id" to id)
    }

    // Joining

    override suspend fun previewInvite(code: String): InvitePreview = decode(call("preview_invite", "p_code" to code))

    override suspend fun joinGroup(code: String, memberId: UUID?, name: String?): UUID =
        uuid(call("join_group", "p_code" to code, "p_member_id" to memberId, "p_name" to name))

    // Payment details

    override suspend fun fetchPaymentDetails(): Map<UUID, PaymentDetails> {
        val rows = client.from("payment_details").select(Columns.raw(PaymentRow.COLUMNS)).data
        return decode<List<PaymentRow>>(rows).associate { it.userId to it.details() }
    }

    override suspend fun savePaymentDetails(details: PaymentDetails) {
        call("set_payment_details", "p_paypal" to details.paypal, "p_iban" to details.iban, "p_account_holder" to details.accountHolder)
    }

    // Account

    override suspend fun deleteAccount() {
        call("delete_my_account")
    }

    override suspend fun setMyName(name: String): String = decode(call("set_my_name", "p_name" to name))

    override suspend fun syncMyName(fallback: String?): String? = decode(call("sync_my_name", "p_fallback" to fallback))

    // History and chat

    override suspend fun fetchHistory(groupId: UUID, subjectId: UUID?): List<GroupEvent> {
        val rows = client.from("group_events").select(Columns.raw(EventRow.COLUMNS)) {
            filter {
                eq("group_id", groupId.toString())
                if (subjectId != null) eq("subject_id", subjectId.toString())
            }
            order("created_at", Order.DESCENDING)
            limit(300)
        }.data
        return decode<List<EventRow>>(rows).map { it.event() }
    }

    override suspend fun fetchChat(groupId: UUID): List<ChatMessage> {
        val rows = client.from("chat_messages").select(Columns.raw(MessageRow.COLUMNS)) {
            filter { eq("group_id", groupId.toString()) }
            order("created_at", Order.DESCENDING)
            limit(300)
        }.data
        return decode<List<MessageRow>>(rows).map { it.message() }.asReversed()
    }

    override suspend fun sendMessage(id: UUID, body: String, expenseId: UUID?, groupId: UUID) {
        call("send_message", "p_id" to id, "p_group_id" to groupId, "p_body" to body, "p_expense_id" to expenseId)
    }

    override suspend fun deleteMessage(id: UUID) {
        call("delete_message", "p_id" to id)
    }

    override suspend fun markChatRead(groupId: UUID) {
        call("mark_chat_read", "p_group_id" to groupId)
    }

    override suspend fun setChatMuted(muted: Boolean, groupId: UUID) {
        call("set_chat_muted", "p_group_id" to groupId, "p_muted" to muted)
    }

    // Live updates

    override fun chatChanges(groupId: UUID): Flow<Unit> = LiveUpdates(client).changes(
        listOf(LiveUpdates.Table("chat_messages", groupId), LiveUpdates.Table("group_events", groupId)),
    )

    /** Every change to an expense or member also adds a row to `group_events`. */
    override fun changes(): Flow<Unit> = LiveUpdates(client).changes(
        listOf("groups", "group_events", "chat_messages", "chat_states", "payment_details").map { LiveUpdates.Table(it) },
    )
}
