package com.ks.streamflix.client.problems

import com.ks.streamflix.api.ProblemEntryInput
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.client.net.StreamflixClient
import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local-only offline queue and sender for the Griha Hub problem journal (specs/21-griha-problem-journal.md).
 *
 * - Keeps at most [maxQueue] entries while the server is away (oldest dropped first).
 * - Deduplicates by client-generated `entryId` so reconnect retries never duplicate notes.
 * - Never blocks the player thread: callers enqueue under a lightweight synchronized lock and
 *   [flush] runs on a background coroutine.
 */
class ProblemJournalClient(
    private val maxQueue: Int = ProblemsApi.MAX_OFFLINE_QUEUE,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGen: () -> String = {
        val bytes = Random.nextBytes(12)
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    },
) {
    private val queueLock = Any()
    private val flushMutex = Mutex()
    private val pending = ArrayDeque<ProblemEntryInput>()

    @kotlin.concurrent.Volatile
    var enabled: Boolean = true

    fun pendingCount(): Int = synchronized(queueLock) { pending.size }

    fun snapshot(): List<ProblemEntryInput> = synchronized(queueLock) { pending.toList() }

    /** Creates an idempotent entryId and queues [input] in memory (safe to call from any thread). */
    fun enqueue(input: ProblemEntryInput): ProblemEntryInput? {
        if (!enabled) return null
        val stamped = input.copy(
            entryId = input.entryId.ifBlank { idGen() },
            createdAt = input.createdAt ?: clock(),
        )
        synchronized(queueLock) {
            if (pending.any { it.entryId == stamped.entryId }) return stamped
            while (pending.size >= maxQueue) pending.removeFirst()
            pending.addLast(stamped)
        }
        return stamped
    }

    /** Sends queued entries to [client] in FIFO order; leaves unsent items queued on connection error. */
    suspend fun flush(client: StreamflixClient): Int = flushMutex.withLock {
        if (!enabled) return@withLock 0
        var sent = 0
        while (true) {
            val next = synchronized(queueLock) { pending.firstOrNull() } ?: break
            val ok = try {
                client.submitProblem(next)
                true
            } catch (_: Throwable) {
                false
            }
            if (!ok) break
            synchronized(queueLock) {
                if (pending.firstOrNull()?.entryId == next.entryId) pending.removeFirst()
            }
            sent++
        }
        sent
    }

    fun clearQueue() = synchronized(queueLock) { pending.clear() }
}
