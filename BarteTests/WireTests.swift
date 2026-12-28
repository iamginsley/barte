import Foundation
import Supabase
import Testing
@testable import Barte

/// What goes over the wire to Supabase and back.
@Suite("Supabase wire format")
struct WireTests {
    @Test func argumentsEncodeNullsExplicitly() throws {
        // The API finds a function by its argument names, so "no IBAN" must arrive as null, not as a missing key.
        let id = UUID(uuidString: "AAAAAAAA-0000-0000-0000-000000000001")!
        let arguments: [String: AnyJSON] = [
            "p_member_id": .uuid(nil), "p_group_id": .uuid(id), "p_iban": .optional(nil), "p_name": .optional("Ben"),
            "p_split_values": .list(nil as [Int]?), "p_participant_ids": .list([id]), "p_other_names": .list([#"Al "Bo""#]),
        ]
        let data = try JSONEncoder().encode(arguments)
        let object = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
        #expect(object.count == 7)
        #expect(object["p_member_id"] is NSNull)
        #expect(object["p_iban"] is NSNull)
        #expect(object["p_split_values"] is NSNull)
        #expect(object["p_group_id"] as? String == "aaaaaaaa-0000-0000-0000-000000000001")
        #expect(object["p_participant_ids"] as? [String] == ["aaaaaaaa-0000-0000-0000-000000000001"])
        #expect(object["p_other_names"] as? [String] == [#"Al "Bo""#])
    }

    @Test func postgresTimestamps() {
        let micro = Wire.date(from: "2026-11-07T16:31:06.123456+00:00")
        let plain = Wire.date(from: "2026-11-07T16:31:06+00:00")
        let zulu = Wire.date(from: "2026-11-07T16:31:06.5Z")
        #expect(micro != nil && plain != nil && zulu != nil)
        #expect(abs(micro!.timeIntervalSince(plain!) - 0.123) < 0.001)
        #expect(Wire.date(from: "2026-11-07T17:31:06+01:00") == plain)
        #expect(Wire.date(from: "gestern") == nil)
    }

    /// A real answer of `my_groups()` from the migrations in this repo.
    @Test func groupsDecodeFromTheServersDocument() throws {
        let json = """
    [
        {
            "id": "a4a2e5b0-a911-49ee-94a7-66e395f01dac",
            "name": "Ski",
            "color": 0,
            "members": [
                {
                    "id": "3d5932e1-a376-416c-a8fc-5a1b8dd56b7c",
                    "name": "Anna",
                    "user_id": "aaaaaaaa-0000-0000-0000-000000000991",
                    "created_at": "2026-12-28T15:54:28.174261+01:00"
                },
                {
                    "id": "a1d8b38b-ce02-4311-a777-8624116a346c",
                    "name": "Ben",
                    "user_id": "bbbbbbbb-0000-0000-0000-000000000992",
                    "created_at": "2026-12-28T15:54:28.174698+01:00"
                }
            ],
            "currency": "EUR",
            "expenses": [
                {
                    "id": "c7720917-d3ca-4c50-a832-ec373090f1ed",
                    "title": "Pizza",
                    "payer_id": "3d5932e1-a376-416c-a8fc-5a1b8dd56b7c",
                    "spent_on": "2026-11-08",
                    "created_at": "2026-12-28T15:54:28.174896+01:00",
                    "split_kind": "shares",
                    "amount_cents": 3600,
                    "split_values": [
                        2,
                        1
                    ],
                    "is_settlement": false,
                    "participant_ids": [
                        "a1d8b38b-ce02-4311-a777-8624116a346c",
                        "3d5932e1-a376-416c-a8fc-5a1b8dd56b7c"
                    ]
                }
            ],
            "closed_at": null,
            "chat_muted": true,
            "created_at": "2026-12-28T15:54:28.173561+01:00",
            "created_by": "aaaaaaaa-0000-0000-0000-000000000991",
            "invite_code": "AMSCU9FY",
            "unread_messages": 0,
            "edited_expense_ids": [
                "c7720917-d3ca-4c50-a832-ec373090f1ed"
            ]
        }
    ]
    """
        let groups = try Wire.decoder.decode([GroupDocument].self, from: Data(json.utf8)).map(\.group)
        let group = try #require(groups.first)
        #expect(group.name == "Ski")
        #expect(group.currency == "EUR")
        #expect(group.closedAt == nil)
        #expect(group.members.map(\.name) == ["Anna", "Ben"])
        let expense = try #require(group.expenses.first)
        #expect(expense.amountCents == 3600)
        #expect(LocalDay.string(from: expense.date) == "2026-11-08")
        // The order of participants carries the shares: Ben counts twice.
        #expect(expense.participantIDs == [group.members[1].id, group.members[0].id])
        #expect(expense.splitValues == [2, 1])
        #expect(group.editedExpenseIDs == [expense.id])
        #expect(group.chatMuted)
        #expect(group.unreadMessages == 0)
    }

    @Test func invitePreview() throws {
        let body = """
        {"group_id": "aaaaaaaa-0000-0000-0000-000000000001", "name": "Ski", "currency": "EUR", "color": 1, "is_member": false,
         "members": [{"id": "bbbbbbbb-0000-0000-0000-000000000002", "name": "Anna", "is_claimed": true}]}
        """
        let preview = try Wire.decoder.decode(InvitePreview.self, from: Data(body.utf8))
        #expect(preview.name == "Ski")
        #expect(preview.members.first?.isClaimed == true)
    }

    @Test func accountNameMayBeMissing() throws {
        #expect(try Wire.decoder.decode(String?.self, from: Data("null".utf8)) == nil)
        #expect(try Wire.decoder.decode(String?.self, from: Data(#""Anna""#.utf8)) == "Anna")
    }

    @Test func serverHintsBecomeGermanMessages() {
        #expect(BarteError.server(hint: "invalid_code").errorDescription?.contains("Einladungscode") == true)
        #expect(BarteError.server(hint: nil).errorDescription == "Das hat nicht geklappt. Versuch es noch einmal.")
    }

    @Test func databaseErrorsKeepTheirHint() throws {
        // As the API reports what private.fail() raises.
        let body = #"{"code": "P0001", "details": null, "hint": "open_balance", "message": "open_balance"}"#
        let error = try JSONDecoder().decode(PostgrestError.self, from: Data(body.utf8))
        #expect(BarteError.from(error) == .server(hint: "open_balance"))
        #expect(BarteError.from(AuthError.sessionMissing) == .notSignedIn)
        #expect(BarteError.from(URLError(.notConnectedToInternet)) == .offline)
    }

    @Test func backendNeedsRealConfiguration() {
        #expect(Backend.configured("abc.supabase.co") == "abc.supabase.co")
        for missing in [nil, "", " ", "$(SUPABASE_HOST)", "your-project-ref.supabase.co"] {
            #expect(Backend.configured(missing) == nil)
        }
        #expect(Backend.makeClient(host: nil, key: "key") == nil)
    }
}
