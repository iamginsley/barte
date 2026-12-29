import Foundation

// Prints one line per random group, see ledger-vectors.sh:
// member ids | expenses | shares per expense | balances | transfers | direct transfer count
// People after the first column are positions in it, to keep the file small.

/// SplitMix64, so every run gives the same file.
struct Random: RandomNumberGenerator {
    var state: UInt64
    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }

    /// Ids over the whole range, also with the high bit set.
    mutating func uuid() -> UUID {
        let (a, b) = (next(), next())
        let bytes = (0..<8).map { UInt8(truncatingIfNeeded: a >> ($0 * 8)) } + (0..<8).map { UInt8(truncatingIfNeeded: b >> ($0 * 8)) }
        return bytes.withUnsafeBytes { UUID(uuid: $0.load(as: uuid_t.self)) }
    }
}

func text(_ values: [UUID: Int], _ members: [UUID]) -> String {
    members.indices.compactMap { index in values[members[index]].map { "\(index)=\($0)" } }.joined(separator: ",")
}

var random = Random(state: 2026)
for round in 0..<200 {
    // Mostly small groups; some beyond the limit of the exact algorithm (16 people).
    let count = round % 40 == 39 ? 20 : Int.random(in: 1...9, using: &random)
    let members = (0..<count).map { _ in random.uuid() }
    var expenses: [Expense] = []
    for _ in 0..<Int.random(in: 0...12, using: &random) {
        let payer = members.randomElement(using: &random)!
        let people = Array(members.shuffled(using: &random).prefix(Int.random(in: 1...count, using: &random)))
        var amount = Int.random(in: 1...(round % 3 == 0 ? 20 : 250_000), using: &random)
        var split = SplitMode.equal
        switch Int.random(in: 0...3, using: &random) {
        case 0:
            split = .shares(Dictionary(uniqueKeysWithValues: people.map { ($0, Int.random(in: 0...4, using: &random)) }))
        case 1:
            let parts = people.map { ($0, Int.random(in: 0...5000, using: &random)) }
            split = .exact(Dictionary(uniqueKeysWithValues: parts))
            amount = parts.reduce(0) { $0 + $1.1 }
        default: break
        }
        // Weights that are all zero can't be saved, and wouldn't add up.
        if case .shares(let weights) = split, weights.values.allSatisfy({ $0 == 0 }) { split = .equal }
        expenses.append(Expense(id: random.uuid(), title: "", amountCents: amount, date: Date(timeIntervalSince1970: 0),
                                payerID: payer, participantIDs: people, split: split))
    }
    let at = { (id: UUID) in String(members.firstIndex(of: id)!) }
    let balances = Balances.compute(members: members, expenses: expenses)
    print([
        members.map(\.uuidString).joined(separator: ","),
        expenses.map { e in
            [String(e.amountCents), at(e.payerID), e.participantIDs.map(at).joined(separator: ","), e.split.kind,
             (e.splitValues ?? []).map(String.init).joined(separator: ",")].joined(separator: ":")
        }.joined(separator: ";"),
        expenses.map { text($0.shares, members) }.joined(separator: ";"),
        text(balances, members),
        Settlement.transfers(for: balances).map { "\(at($0.from))>\(at($0.to))=\($0.amountCents)" }.joined(separator: ","),
        String(Settlement.directTransferCount(expenses: expenses)),
    ].joined(separator: "|"))
}
