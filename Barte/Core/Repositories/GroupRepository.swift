import Foundation
import Supabase

/// Groups, their people and expenses. Reads are limited by Row Level Security, writes go through SQL functions.
protocol GroupRepository: Sendable {
    func fetchGroups() async throws -> [SplitGroup]

    func createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: [String]) async throws -> UUID
    func updateGroup(_ id: UUID, name: String, currency: String, color: CardColor) async throws
    func leaveGroup(_ id: UUID) async throws
    /// Pushes a reminder to someone who owes me `amountCents`; at most once a day per person.
    func remind(_ memberID: UUID, amountCents: Int, in groupID: UUID) async throws
    /// Puts a group away for everyone in it, or brings it back.
    func setClosed(_ closed: Bool, group id: UUID) async throws

    func addMember(named name: String, to groupID: UUID) async throws -> UUID
    func renameMember(_ id: UUID, to name: String) async throws
    func removeMember(_ id: UUID) async throws

    func save(_ expense: Expense, in groupID: UUID) async throws
    func deleteExpense(_ id: UUID) async throws

    func previewInvite(code: String) async throws -> InvitePreview
    /// Joins as an unclaimed member, or as a new person when `memberID` is nil.
    func joinGroup(code: String, memberID: UUID?, name: String?) async throws -> UUID

    /// Payment details of everyone this person shares a group with, and their own, by user id.
    func fetchPaymentDetails() async throws -> [UUID: PaymentDetails]
    /// Empty details remove them.
    func savePaymentDetails(_ details: PaymentDetails) async throws

    func deleteAccount(appleAuthorizationCode: String) async throws
    /// The account name, used in every group; changing it renames this person everywhere.
    func setMyName(_ name: String) async throws -> String
    /// The account name after signing in; `fallback` names accounts that don't have one yet.
    func syncMyName(fallback: String?) async throws -> String?

    /// The group's history, newest first; only what concerns one expense or member with `subjectID`.
    func fetchHistory(groupID: UUID, subjectID: UUID?) async throws -> [GroupEvent]

    // MARK: Chat

    /// The newest messages, oldest first.
    func fetchChat(groupID: UUID) async throws -> [ChatMessage]
    /// `id` comes from the app, so sending again after a lost connection doesn't duplicate it.
    func sendMessage(_ id: UUID, body: String, expenseID: UUID?, in groupID: UUID) async throws
    /// Only own messages; a placeholder stays.
    func deleteMessage(_ id: UUID) async throws
    func markChatRead(groupID: UUID) async throws
    func setChatMuted(_ muted: Bool, group id: UUID) async throws
    /// Signals new and deleted messages and new history entries in one group.
    func chatChanges(groupID: UUID) -> AsyncStream<Void>

    /// Signals whenever something in this person's groups changes, also from other people.
    func changes() -> AsyncStream<Void>
}

/// One group as `my_groups()` returns it.
struct GroupDocument: Decodable, Sendable {
    struct MemberRow: Decodable, Sendable {
        let id: UUID
        let name: String
        let userID: UUID?
        let createdAt: Date

        enum CodingKeys: String, CodingKey {
            case id, name
            case userID = "user_id"
            case createdAt = "created_at"
        }
    }

    struct ExpenseRow: Decodable, Sendable {
        let id: UUID
        let title: String
        let amountCents: Int
        let spentOn: String
        let payerID: UUID
        let participantIDs: [UUID]
        let isSettlement: Bool
        let splitKind: String
        let splitValues: [Int]?
        let createdAt: Date

        enum CodingKeys: String, CodingKey {
            case id, title
            case splitKind = "split_kind"
            case splitValues = "split_values"
            case amountCents = "amount_cents"
            case spentOn = "spent_on"
            case payerID = "payer_id"
            case participantIDs = "participant_ids"
            case isSettlement = "is_settlement"
            case createdAt = "created_at"
        }
    }

    let id: UUID
    let name: String
    let currency: String
    let color: Int
    let inviteCode: String
    let createdBy: UUID?
    let createdAt: Date
    let closedAt: Date?
    let members: [MemberRow]
    let expenses: [ExpenseRow]
    let editedExpenseIDs: [UUID]
    let unreadMessages: Int
    let chatMuted: Bool

    enum CodingKeys: String, CodingKey {
        case id, name, currency, color, members, expenses
        case editedExpenseIDs = "edited_expense_ids"
        case unreadMessages = "unread_messages"
        case chatMuted = "chat_muted"
        case inviteCode = "invite_code"
        case createdBy = "created_by"
        case createdAt = "created_at"
        case closedAt = "closed_at"
    }

    var group: SplitGroup {
        let members = members
            .sorted { ($0.createdAt, $0.id.uuidString) < ($1.createdAt, $1.id.uuidString) }
            .map { Member(id: $0.id, name: $0.name, userID: $0.userID) }
        let expenses = expenses
            .map { (row: $0, day: LocalDay.date(from: $0.spentOn) ?? $0.createdAt) }
            .sorted { ($0.day, $0.row.createdAt) > ($1.day, $1.row.createdAt) }
            .map { item in
                Expense(
                    id: item.row.id,
                    title: item.row.title,
                    amountCents: item.row.amountCents,
                    date: item.day,
                    payerID: item.row.payerID,
                    participantIDs: item.row.participantIDs,
                    isSettlement: item.row.isSettlement,
                    split: SplitMode(kind: item.row.splitKind, values: item.row.splitValues, participants: item.row.participantIDs)
                )
            }
        return SplitGroup(
            id: id,
            name: name,
            currency: currency,
            color: CardColor(rawValue: color) ?? .blue,
            createdAt: createdAt,
            members: members,
            expenses: expenses,
            inviteCode: inviteCode,
            createdBy: createdBy,
            closedAt: closedAt,
            editedExpenseIDs: Set(editedExpenseIDs),
            unreadMessages: unreadMessages,
            chatMuted: chatMuted
        )
    }
}

struct SupabaseGroupRepository: GroupRepository {
    let client: SupabaseClient

    /// Calls one of the SQL functions in supabase/migrations.
    private func call(_ function: String, _ arguments: [String: AnyJSON] = [:]) async throws {
        try await client.rpc(function, params: arguments).execute()
    }

    /// Like `call`, for functions that return something.
    private func value<T: Decodable & Sendable>(_ function: String, _ arguments: [String: AnyJSON] = [:]) async throws -> T {
        try await client.rpc(function, params: arguments).execute().value
    }

    func fetchGroups() async throws -> [SplitGroup] {
        let documents: [GroupDocument] = try await value("my_groups")
        return documents.map(\.group)
    }

    // MARK: Groups

    func createGroup(name: String, currency: String, color: CardColor, myName: String, otherNames: [String]) async throws -> UUID {
        try await value("create_group", [
            "p_name": .string(name),
            "p_currency": .string(currency),
            "p_color": .integer(color.rawValue),
            "p_my_name": .string(myName),
            "p_other_names": .list(otherNames),
        ])
    }

    func updateGroup(_ id: UUID, name: String, currency: String, color: CardColor) async throws {
        try await call("update_group", [
            "p_group_id": .uuid(id), "p_name": .string(name), "p_currency": .string(currency), "p_color": .integer(color.rawValue),
        ])
    }

    func leaveGroup(_ id: UUID) async throws {
        try await call("leave_group", ["p_group_id": .uuid(id)])
    }

    func remind(_ memberID: UUID, amountCents: Int, in groupID: UUID) async throws {
        try await call("remind", ["p_group_id": .uuid(groupID), "p_member_id": .uuid(memberID), "p_amount_cents": .integer(amountCents)])
    }

    func setClosed(_ closed: Bool, group id: UUID) async throws {
        try await call("set_group_closed", ["p_group_id": .uuid(id), "p_closed": .bool(closed)])
    }

    // MARK: Members

    func addMember(named name: String, to groupID: UUID) async throws -> UUID {
        try await value("add_member", ["p_group_id": .uuid(groupID), "p_name": .string(name)])
    }

    func renameMember(_ id: UUID, to name: String) async throws {
        try await call("rename_member", ["p_member_id": .uuid(id), "p_name": .string(name)])
    }

    func removeMember(_ id: UUID) async throws {
        try await call("remove_member", ["p_member_id": .uuid(id)])
    }


    // MARK: Expenses

    func save(_ expense: Expense, in groupID: UUID) async throws {
        try await call("save_expense", [
            "p_id": .uuid(expense.id),
            "p_group_id": .uuid(groupID),
            "p_title": .string(expense.title),
            "p_amount_cents": .integer(expense.amountCents),
            "p_spent_on": .string(LocalDay.string(from: expense.date)),
            "p_payer_id": .uuid(expense.payerID),
            "p_participant_ids": .list(expense.participantIDs),
            "p_is_settlement": .bool(expense.isSettlement),
            "p_split_kind": .string(expense.split.kind),
            "p_split_values": .list(expense.splitValues),
        ])
    }

    func deleteExpense(_ id: UUID) async throws {
        try await call("delete_expense", ["p_id": .uuid(id)])
    }

    // MARK: Joining

    func previewInvite(code: String) async throws -> InvitePreview {
        try await value("preview_invite", ["p_code": .string(code)])
    }

    func joinGroup(code: String, memberID: UUID?, name: String?) async throws -> UUID {
        try await value("join_group", ["p_code": .string(code), "p_member_id": .uuid(memberID), "p_name": .optional(name)])
    }

    // MARK: Payment details

    private struct PaymentRow: Decodable, Sendable {
        let userID: UUID
        let paypal: String?
        let iban: String?
        let accountHolder: String?

        enum CodingKeys: String, CodingKey {
            case paypal, iban
            case userID = "user_id"
            case accountHolder = "account_holder"
        }
    }

    func fetchPaymentDetails() async throws -> [UUID: PaymentDetails] {
        let rows: [PaymentRow] = try await client.from("payment_details")
            .select("user_id, paypal, iban, account_holder").execute().value
        return Dictionary(rows.map { ($0.userID, PaymentDetails(paypal: $0.paypal, iban: $0.iban, accountHolder: $0.accountHolder)) },
                          uniquingKeysWith: { first, _ in first })
    }

    func savePaymentDetails(_ details: PaymentDetails) async throws {
        try await call("set_payment_details", [
            "p_paypal": .optional(details.paypal), "p_iban": .optional(details.iban), "p_account_holder": .optional(details.accountHolder),
        ])
    }

    // MARK: Account

    func deleteAccount(appleAuthorizationCode: String) async throws {
        do {
            try await client.functions.invoke("apple-revoke", options: .init(body: ["authorization_code": appleAuthorizationCode]))
        } catch {
            throw BarteError.appleRevocationFailed
        }
        try await call("delete_my_account")
        // The account is gone, so only the session on this phone is left to clear.
        try? await client.auth.signOut(scope: .local)
    }

    func setMyName(_ name: String) async throws -> String {
        try await value("set_my_name", ["p_name": .string(name)])
    }

    func syncMyName(fallback: String?) async throws -> String? {
        try await value("sync_my_name", ["p_fallback": .optional(fallback)])
    }

    // MARK: History

    private struct EventRow: Decodable, Sendable {
        let id: UUID
        let kind: String
        let actorID: UUID?
        let actorName: String?
        let subjectID: UUID?
        let old: GroupEvent.Snapshot?
        let new: GroupEvent.Snapshot?
        let createdAt: Date

        enum CodingKeys: String, CodingKey {
            case id, kind, old, new
            case actorID = "actor_id"
            case actorName = "actor_name"
            case subjectID = "subject_id"
            case createdAt = "created_at"
        }
    }

    func fetchHistory(groupID: UUID, subjectID: UUID?) async throws -> [GroupEvent] {
        var query = client.from("group_events")
            .select("id, kind, actor_id, actor_name, subject_id, old, new, created_at")
            .eq("group_id", value: groupID)
        if let subjectID { query = query.eq("subject_id", value: subjectID) }
        let rows: [EventRow] = try await query.order("created_at", ascending: false).limit(300).execute().value
        return rows.map {
            GroupEvent(id: $0.id, kind: GroupEvent.Kind(rawValue: $0.kind) ?? .unknown, actorID: $0.actorID, actorName: $0.actorName,
                       subjectID: $0.subjectID, old: $0.old, new: $0.new, createdAt: $0.createdAt)
        }
    }

    // MARK: Chat

    private struct MessageRow: Decodable, Sendable {
        let id: UUID
        let memberID: UUID?
        let authorID: UUID
        let body: String?
        let expenseID: UUID?
        let createdAt: Date
        let deletedAt: Date?

        enum CodingKeys: String, CodingKey {
            case id, body
            case memberID = "member_id"
            case authorID = "author_id"
            case expenseID = "expense_id"
            case createdAt = "created_at"
            case deletedAt = "deleted_at"
        }
    }

    func fetchChat(groupID: UUID) async throws -> [ChatMessage] {
        let rows: [MessageRow] = try await client.from("chat_messages")
            .select("id, member_id, author_id, body, expense_id, created_at, deleted_at")
            .eq("group_id", value: groupID)
            .order("created_at", ascending: false).limit(300).execute().value
        return rows.reversed().map {
            ChatMessage(id: $0.id, memberID: $0.memberID, authorID: $0.authorID, body: $0.body,
                        expenseID: $0.expenseID, createdAt: $0.createdAt, deletedAt: $0.deletedAt)
        }
    }

    func sendMessage(_ id: UUID, body: String, expenseID: UUID?, in groupID: UUID) async throws {
        try await call("send_message", [
            "p_id": .uuid(id), "p_group_id": .uuid(groupID), "p_body": .string(body), "p_expense_id": .uuid(expenseID),
        ])
    }

    func deleteMessage(_ id: UUID) async throws {
        try await call("delete_message", ["p_id": .uuid(id)])
    }

    func markChatRead(groupID: UUID) async throws {
        try await call("mark_chat_read", ["p_group_id": .uuid(groupID)])
    }

    func setChatMuted(_ muted: Bool, group id: UUID) async throws {
        try await call("set_chat_muted", ["p_group_id": .uuid(id), "p_muted": .bool(muted)])
    }

    func chatChanges(groupID: UUID) -> AsyncStream<Void> {
        LiveUpdates(client: client).changes(in: [
            .init(name: "chat_messages", groupID: groupID),
            .init(name: "group_events", groupID: groupID),
        ])
    }

    // MARK: Live updates

    /// Every change to an expense or member also adds a row to `group_events`.
    func changes() -> AsyncStream<Void> {
        LiveUpdates(client: client).changes(in: [
            .init(name: "groups"), .init(name: "group_events"), .init(name: "chat_messages"),
            .init(name: "chat_states"), .init(name: "payment_details"),
        ])
    }
}
