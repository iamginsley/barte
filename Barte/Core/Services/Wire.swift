import Foundation
import Supabase

/// How values travel between the app and the database.
enum Wire {
    static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let text = try decoder.singleValueContainer().decode(String.self)
            guard let date = date(from: text) else {
                throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "Unknown date \(text)"))
            }
            return date
        }
        return decoder
    }()

    /// Postgres `timestamptz` in JSON: `2026-11-07T16:31:06.123456+00:00`.
    static func date(from text: String) -> Date? {
        // Foundation parses at most milliseconds, so trim longer fractions.
        let trimmed = text.replacing(/(\.\d{3})\d+/) { $0.output.1 }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: trimmed) { return date }
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.date(from: trimmed)
    }
}

/// Arguments for the SQL functions. Missing values are sent as an explicit null: the API finds a
/// function by its argument names, so leaving one out could mean "no such function".
extension AnyJSON {
    static func uuid(_ id: UUID?) -> AnyJSON { id.map { .string($0.uuidString.lowercased()) } ?? .null }
    static func optional(_ text: String?) -> AnyJSON { text.map(AnyJSON.string) ?? .null }
    static func list(_ values: [String]) -> AnyJSON { .array(values.map(AnyJSON.string)) }
    static func list(_ ids: [UUID]) -> AnyJSON { .array(ids.map(AnyJSON.uuid)) }
    static func list(_ numbers: [Int]?) -> AnyJSON { numbers.map { .array($0.map(AnyJSON.integer)) } ?? .null }
}
