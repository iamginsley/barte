package com.iamginsley.barte.core.service

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.PostgresChangeFilter
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Signals whenever rows someone may see are added or changed. Screens refetch on each signal; the
 * data sets are small, and this keeps all rules on the server.
 */
class LiveUpdates(private val client: SupabaseClient) {
    /** With [groupId], only rows of this group. */
    data class Table(val name: String, val groupId: UUID? = null)

    /**
     * Row Level Security decides which rows arrive. Deletions are left out on purpose: Realtime can't
     * check them against the rules and would tell everyone. The history covers them, as new rows.
     */
    fun changes(tables: List<Table>): Flow<Unit> = channelFlow {
        var wait = 1.seconds
        while (currentCoroutineContext().isActive) {
            // A name of its own each time: joining a topic twice would reuse the old channel.
            val channel = client.channel("barte-${UUID.randomUUID()}")
            val flows = tables.flatMap { table ->
                val rows: PostgresChangeFilter.() -> Unit = {
                    this.table = table.name
                    table.groupId?.let { filter("group_id", FilterOperator.EQ, it.toString()) }
                }
                listOf(
                    channel.postgresChangeFlow<PostgresAction.Insert>("public", rows),
                    channel.postgresChangeFlow<PostgresAction.Update>("public", rows),
                )
            }
            val listening = launch { merge(*flows.toTypedArray()).collect { trySend(Unit) } }
            try {
                withTimeout(20.seconds) { channel.subscribe(blockUntilSubscribed = true) }
                wait = 1.seconds
                watch(channel)
            } catch (error: Exception) {
                // A cancelled screen ends the loop below; a timeout or refusal just tries again.
                if (error is CancellationException && !currentCoroutineContext().isActive) throw error
            } finally {
                listening.cancel()
                withContext(NonCancellable) { runCatching { client.realtime.removeChannel(channel) } }
            }
            // Offline or refused: try again, a bit later each time.
            delay(wait)
            wait = minOf(wait * 2, 30.seconds)
        }
        // One waiting signal is enough: it makes the screen fetch everything anyway.
    }.buffer(1)

    /**
     * Stays while the channel is alive. The client rejoins by itself after short interruptions, and
     * each join signals once, because something may have changed meanwhile. Returns when the channel
     * has been down for a while, so the caller starts over with a new one.
     */
    private suspend fun ProducerScope<Unit>.watch(channel: RealtimeChannel) {
        var isJoined = false
        var checksDown = 0
        while (checksDown < 5) {
            if (channel.status.value == RealtimeChannel.Status.SUBSCRIBED) {
                if (!isJoined) trySend(Unit)
                isJoined = true
                checksDown = 0
            } else {
                isJoined = false
                checksDown++
            }
            delay(3.seconds)
        }
    }
}
