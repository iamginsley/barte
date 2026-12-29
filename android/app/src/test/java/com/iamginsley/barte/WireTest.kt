package com.iamginsley.barte

import com.iamginsley.barte.core.model.InvitePreview
import com.iamginsley.barte.core.model.InstantSerializer
import com.iamginsley.barte.core.repository.EventRow
import com.iamginsley.barte.core.repository.GroupsAnswer
import com.iamginsley.barte.core.repository.MessageRow
import com.iamginsley.barte.core.service.Backend
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.PushMessage
import com.iamginsley.barte.core.service.PushTokens
import com.iamginsley.barte.core.service.arguments
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** What goes over the wire to Nhost and back. */
class WireTest {
    @get:Rule val phone = Phone()

    /** "No IBAN" must arrive as null, and arrays as Postgres literals, which is how Hasura takes them. */
    @Test fun argumentsForTheSqlFunctions() {
        val id = UUID.fromString("AAAAAAAA-0000-0000-0000-000000000001")
        val json = arguments("p_member_id" to null, "p_group_id" to id, "p_values" to listOf(2L, 1L), "p_ids" to listOf(id), "p_closed" to true, "p_names" to listOf("Al \"Bo\"", "C\\D"), "p_none" to emptyList<String>())
        assertEquals(JsonNull, json["p_member_id"])
        fun text(name: String) = json.getValue(name).jsonPrimitive.content
        assertEquals("aaaaaaaa-0000-0000-0000-000000000001", text("p_group_id"))
        assertEquals("{2,1}", text("p_values"))
        assertEquals("""{"aaaaaaaa-0000-0000-0000-000000000001"}""", text("p_ids"))
        assertEquals("""{"Al \"Bo\"","C\\D"}""", text("p_names"))
        assertEquals("{}", text("p_none"))
        assertEquals("true", json["p_closed"].toString())
    }

    @Test fun postgresTimestamps() {
        fun time(text: String) = Backend.json.decodeFromString(InstantSerializer, "\"$text\"")
        assertEquals(Instant.parse("2026-11-07T16:31:06.123456Z"), time("2026-11-07T16:31:06.123456+00:00"))
        assertEquals(Instant.parse("2026-11-07T16:31:06Z"), time("2026-11-07T17:31:06+01:00"))
        assertEquals(Instant.parse("2026-11-07T16:31:06.5Z"), time("2026-11-07T16:31:06.5Z"))
    }

    /** Hasura returns arrays as JSON, older setups as the text literal; both must read the same. */
    @Test fun groupsDecodeFromHasura() {
        val (ben, anna) = listOf("a1d8b38b-ce02-4311-a777-8624116a346c", "3d5932e1-a376-416c-a8fc-5a1b8dd56b7c")
        for ((ids, values) in listOf("""["$ben","$anna"]""" to "[2,1]", "\"{$ben,$anna}\"" to "\"{2,1}\"")) {
            val group = Backend.json.decodeFromString<GroupsAnswer>(
                """
                {"groups": [{"id": "a4a2e5b0-a911-49ee-94a7-66e395f01dac", "name": "Ski", "color": 0, "currency": "EUR", "invite_code": "AMSCU9FY",
                  "created_at": "2026-12-28T15:54:28.173561+01:00", "closed_at": null, "unread_messages": 3, "chat_states": [{"muted": true}],
                  "events": [{"subject_id": "c7720917-d3ca-4c50-a832-ec373090f1ed"}],
                  "members": [
                    {"id": "$ben", "name": "Ben", "user_id": null, "created_at": "2026-12-28T15:54:28.174698+01:00"},
                    {"id": "$anna", "name": "Anna", "user_id": "aaaaaaaa-0000-0000-0000-000000000991", "created_at": "2026-12-28T15:54:28.174261+01:00"}],
                  "expenses": [{"id": "c7720917-d3ca-4c50-a832-ec373090f1ed", "title": "Pizza", "payer_id": "$anna", "spent_on": "2026-11-08",
                    "created_at": "2026-12-28T15:54:28.174896+01:00", "split_kind": "shares", "amount_cents": 3600, "split_values": $values,
                    "is_settlement": false, "participant_ids": $ids}]}]}
                """,
            ).groups.single().group()
            assertEquals(listOf("Anna", "Ben"), group.members.map { it.name })
            val expense = group.expenses.single()
            assertEquals(LocalDate.of(2026, 11, 8), expense.date)
            // The order of participants carries the shares: Ben counts twice.
            assertEquals(mapOf(group.members[1].id to 2400L, group.members[0].id to 1200L), expense.shares)
            assertEquals(listOf(2L, 1L), expense.splitValues)
            assertEquals(setOf(expense.id), group.editedExpenseIds)
            assertTrue(group.chatMuted && !group.isClosed && group.unreadMessages == 3)
        }
    }

    @Test fun rowsDecode() {
        val id = "aaaaaaaa-0000-0000-0000-000000000001"
        val time = "2026-11-07T16:31:06+00:00"
        val event = Backend.json.decodeFromString<EventRow>(
            """{"id":"$id","kind":"expense_added","actor_id":null,"actor_name":null,"subject_id":"$id","old":null,"created_at":"$time",
               "new":{"title":"Pizza","amount_cents":4200,"participant_ids":["$id"],"split_values":[2]}}""",
        ).event()
        assertEquals(4200L, event.new?.amountCents)
        val message = Backend.json.decodeFromString<MessageRow>(
            """{"id":"$id","member_id":null,"author_id":"$id","body":null,"expense_id":null,"created_at":"$time","deleted_at":"$time"}""",
        ).message()
        assertTrue(message.isDeleted)
        val preview = Backend.json.decodeFromString<InvitePreview>(
            """{"group_id":"$id","name":"Ski","currency":"EUR","color":1,"is_member":false,"members":[{"id":"$id","name":"Anna","is_claimed":true}]}""",
        )
        assertTrue(preview.members.single().isClaimed)
        assertNull(Backend.json.decodeFromString<String?>("null"))
    }

    @Test fun serverHintsBecomeMessages() {
        assertTrue("Einladungscode" in BarteException.Server("invalid_code").text)
        assertTrue("Währung" in BarteException.Server("currency_locked").text)
        assertEquals("Das hat nicht geklappt. Versuch es noch einmal.", BarteException.Server(null).text)
        assertEquals(BarteException.Offline, BarteException.from(IOException()))
        assertEquals(BarteException.NotSignedIn, BarteException.from(BarteException.NotSignedIn))
    }

    /** The data of a push, as functions/_lib/fcm.ts sends it. */
    @Test fun pushesFindTheirChannel() {
        val base = mapOf("title" to "Ski", "body" to "Hi", "threadId" to "x", "passive" to "false")
        fun channel(link: String, category: String? = null) =
            PushMessage.of(base + ("link" to link) + (category?.let { mapOf("category" to it) } ?: emptyMap()))?.channel
        val group = "barte://group/aaaaaaaa-0000-0000-0000-000000000001"
        assertEquals("changes", channel(group))
        assertEquals("reminders", channel("$group/settle"))
        assertEquals("chat", channel("$group/chat", "CHAT_MESSAGE"))
        assertNull(PushMessage.of(base))
    }

    @Test fun pushLanguageTag() {
        assertEquals("en-GB", PushTokens.language(Locale.UK))
        assertEquals("de-AT", PushTokens.language(Locale.forLanguageTag("de-AT")))
        assertEquals("de-FR", PushTokens.language(Locale.FRANCE))
        assertEquals("de", PushTokens.language(Locale.GERMAN))
    }
}
