import Foundation
import Supabase

/// Signals whenever rows someone may see are added or changed. Screens refetch on each signal; the
/// data sets are small, and this keeps all rules on the server.
struct LiveUpdates: Sendable {
    struct Table: Sendable {
        let name: String
        /// Only rows of this group; nil for all groups.
        var groupID: UUID?

        fileprivate var filter: RealtimePostgresFilter? {
            groupID.map { .eq("group_id", value: $0.uuidString.lowercased()) }
        }
    }

    let client: SupabaseClient

    /// Row Level Security decides which rows arrive. Deletions are left out on purpose: Realtime can't
    /// check them against the rules and would tell everyone. The history covers them, as new rows.
    func changes(in tables: [Table]) -> AsyncStream<Void> {
        let client = client
        return AsyncStream { continuation in
            let task = Task {
                var delay = Duration.seconds(1)
                while !Task.isCancelled {
                    // A name of its own each time: joining a topic twice would reuse the old channel.
                    let channel = client.channel("barte-\(UUID().uuidString)")
                    let subscriptions = tables.flatMap { table in
                        [
                            channel.onPostgresChange(InsertAction.self, schema: "public", table: table.name, filter: table.filter) { _ in continuation.yield() },
                            channel.onPostgresChange(UpdateAction.self, schema: "public", table: table.name, filter: table.filter) { _ in continuation.yield() },
                        ]
                    }
                    if (try? await channel.subscribeWithError()) != nil {
                        delay = .seconds(1)
                        await Self.watch(channel) { continuation.yield() }
                    }
                    subscriptions.forEach { $0.cancel() }
                    await client.removeChannel(channel)
                    // Offline or refused: try again, a bit later each time.
                    try? await Task.sleep(for: delay)
                    delay = min(delay * 2, .seconds(30))
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// Stays while the channel is alive. The client rejoins by itself after short interruptions, and
    /// each join signals once, because something may have changed meanwhile. Returns when the channel
    /// has been down for a while, so the caller starts over with a new one.
    private static func watch(_ channel: RealtimeChannelV2, onJoin: () -> Void) async {
        var isJoined = false
        var checksDown = 0
        while !Task.isCancelled, checksDown < 5 {
            if channel.status == .subscribed {
                if !isJoined { onJoin() }
                isJoined = true
                checksDown = 0
            } else {
                isJoined = false
                checksDown += 1
            }
            try? await Task.sleep(for: .seconds(3))
        }
    }
}
