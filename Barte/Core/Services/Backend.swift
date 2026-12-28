import Foundation
import Supabase

/// The Supabase project this build talks to. Address and publishable key come from Config.xcconfig
/// through the Info.plist, so moving to another project or an own server needs no code change.
enum Backend {
    /// Nil when Config.xcconfig is missing (tests, a fresh checkout). The demo works without it.
    static let client = makeClient(
        host: Bundle.main.object(forInfoDictionaryKey: "SupabaseHost") as? String,
        key: Bundle.main.object(forInfoDictionaryKey: "SupabaseAnonKey") as? String
    )

    static func makeClient(host: String?, key: String?) -> SupabaseClient? {
        guard let host = configured(host), let key = configured(key), let url = URL(string: "https://\(host)") else { return nil }
        return SupabaseClient(
            supabaseURL: url,
            supabaseKey: key,
            options: SupabaseClientOptions(
                db: .init(decoder: Wire.decoder),
                auth: .init(
                    storage: KeychainLocalStorage(service: "com.iamginsley.barte.session"),
                    // A stored session counts as signed in, also offline; it is renewed when needed.
                    emitLocalSessionAsInitialSession: true
                )
            )
        )
    }

    /// Unresolved build settings and the placeholders of the example file count as missing.
    static func configured(_ value: String?) -> String? {
        guard let value = value?.trimmingCharacters(in: .whitespacesAndNewlines),
              !value.isEmpty, !value.contains("$("), !value.hasPrefix("your-") else { return nil }
        return value
    }
}

/// Errors with a message for the UI, in the device language. Server errors carry the hint the SQL functions raise.
enum BarteError: LocalizedError, Equatable {
    case notSignedIn
    case offline
    case server(hint: String?)
    case appleRevocationFailed

    var errorDescription: String? {
        switch self {
        case .notSignedIn:
            String(localized: "Du bist nicht mehr angemeldet. Bitte melde dich erneut an.")
        case .offline:
            String(localized: "Keine Verbindung. Prüf dein Internet und versuch es noch einmal.")
        case .appleRevocationFailed:
            String(localized: "Die Verbindung zu deiner Apple-ID konnte nicht getrennt werden. Dein Konto ist noch da. Versuch es gleich noch einmal.")
        case .server(let hint):
            switch hint {
            case "invalid_code": String(localized: "Diesen Einladungscode gibt es nicht. Vielleicht wurde ein neuer Link erstellt?")
            case "member_taken": String(localized: "Diesen Namen hat schon jemand anderes gewählt.")
            case "member_involved": String(localized: "Diese Person kommt in Ausgaben vor und kann nicht entfernt werden.")
            case "member_linked": String(localized: "Diese Person nutzt Barte selbst. Nur sie kann ihren Namen ändern oder die Gruppe verlassen.")
            case "currency_locked": String(localized: "Die Währung lässt sich nicht mehr ändern, weil die Gruppe schon Ausgaben hat. Beträge würden nicht umgerechnet.")
            case "open_balance": String(localized: "Du kannst die Gruppe erst verlassen, wenn du quitt bist. Sonst bliebe offen, wer wem etwas schuldet.")
            case "open_balances": String(localized: "Abschließen geht erst, wenn alle quitt sind.")
            case "reminded_recently": String(localized: "Du hast heute schon erinnert. Morgen geht es wieder.")
            case "nothing_owed", "invalid_amount": String(localized: "Hier ist nichts mehr offen. Vielleicht hat schon jemand gezahlt?")
            case "no_app": String(localized: "Diese Person nutzt Barte nicht. Schick ihr die Erinnerung lieber als Nachricht.")
            case "not_member": String(localized: "Du bist nicht mehr in dieser Gruppe.")
            case "unknown_member", "member_not_found": String(localized: "Jemand aus dieser Ausgabe ist nicht mehr in der Gruppe.")
            case "empty_name": String(localized: "Bitte gib einen Namen ein.")
            case "invalid_split": String(localized: "Die Beträge ergeben nicht die Summe der Ausgabe.")
            case "invalid_paypal": String(localized: "Das sieht nicht nach einem PayPal.me-Namen aus.")
            case "invalid_iban": String(localized: "Bitte prüfe die IBAN.")
            case "not_signed_in": String(localized: "Du bist nicht mehr angemeldet. Bitte melde dich erneut an.")
            default: String(localized: "Das hat nicht geklappt. Versuch es noch einmal.")
            }
        }
    }

    /// Turns any thrown error into one the UI can show.
    static func from(_ error: Error) -> BarteError {
        if let error = error as? BarteError { return error }
        if error is URLError { return .offline }
        if let error = error as? PostgrestError { return .server(hint: error.hint) }
        if let error = error as? AuthError, error == .sessionMissing { return .notSignedIn }
        return .server(hint: nil)
    }
}
