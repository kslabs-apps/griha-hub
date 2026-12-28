package com.ks.streamflix.client.problems

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProblemEntryInput
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Technical-only playback numbers attached to manual reports (never titles, paths, or names). */
data class PlaybackTelemetry(
    val codec: String? = null,
    val resolution: String? = null,
    val transcodeMode: String? = null,
    val droppedFrames: Int? = null,
    val rebufferCount: Int? = null,
    val firstFrameMs: Long? = null,
    val seekMs: Long? = null,
)

/** Local-only queue envelope binding each queued report to the server it was recorded for. */
@Serializable
internal data class QueuedProblemEntry(
    val serverId: String? = null,
    val entry: ProblemEntryInput,
)

data class FlushResult(val sent: Int, val dropped: Int, val rateLimited: Boolean)

enum class SubmitOutcome { SAVED, QUEUED }

/**
 * Local-only offline queue and sender for the Griha Hub problem journal (specs/21-griha-problem-journal.md).
 *
 * - Persisted sealed on disk via [SettingKeys.PROBLEM_QUEUE] (`SettingKeys.isCredential` keeps it
 *   encrypted on Android Keystore and desktop `ProtectedSecrets` / `ClientSettings`).
 * - Scoped per server: an entry recorded against Server A is never flushed to Server B, and
 *   deleting Server A removes its queued entries.
 * - Keeps at most [maxQueue] entries while the server is away (oldest dropped first).
 * - Deduplicates by client-generated `entryId` so reconnect retries never duplicate notes.
 * - [autoJournalEnabled] controls ONLY automatic (`AUTO_*`) entries; manual reports ALWAYS queue/send.
 * - HTTP `400` drops the rejected entry so it never blocks the queue; HTTP `429` or offline keeps & waits.
 * - Never swallows [CancellationException].
 */
class ProblemJournalClient(
    private val maxQueue: Int = ProblemsApi.MAX_OFFLINE_QUEUE,
    private val store: SettingsStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGen: () -> String = {
        val bytes = Random.nextBytes(12)
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    },
    private val serverIdProvider: () -> String? = { null },
) {
    private val queueLock = Any()
    private val flushMutex = Mutex()
    private val pending = ArrayDeque<QueuedProblemEntry>()

    /** Controls ONLY automatic (`AUTO_*`) events; manual reports always queue/send. */
    @kotlin.concurrent.Volatile
    var autoJournalEnabled: Boolean = store?.getString(SettingKeys.AUTO_PROBLEM_JOURNAL)?.toBooleanStrictOrNull() ?: true

    /** Backwards-compatible alias for older callers. */
    var enabled: Boolean
        get() = autoJournalEnabled
        set(value) {
            autoJournalEnabled = value
            store?.putString(SettingKeys.AUTO_PROBLEM_JOURNAL, value.toString())
        }

    /** Most recent film's technical telemetry (no titles/paths); attached to manual reports. */
    @kotlin.concurrent.Volatile
    var lastTelemetry: PlaybackTelemetry? = null

    init {
        loadFromStore()
    }

    private fun loadFromStore() {
        val raw = store?.getString(SettingKeys.PROBLEM_QUEUE) ?: return
        val restored: List<QueuedProblemEntry> =
            runCatching { ApiV1.json.decodeFromString<List<QueuedProblemEntry>>(raw) }.getOrNull()
                ?: runCatching {
                    ApiV1.json.decodeFromString<List<ProblemEntryInput>>(raw).map { QueuedProblemEntry(serverId = null, entry = it) }
                }.getOrNull()
                ?: return
        synchronized(queueLock) {
            pending.clear()
            restored.takeLast(maxQueue).forEach { pending.addLast(it) }
        }
    }

    private fun persistLocked() {
        val s = store ?: return
        if (pending.isEmpty()) {
            s.putString(SettingKeys.PROBLEM_QUEUE, null)
        } else {
            s.putString(SettingKeys.PROBLEM_QUEUE, ApiV1.json.encodeToString(pending.toList()))
        }
    }

    fun pendingCount(): Int = synchronized(queueLock) { pending.size }

    fun pendingCountForServer(serverId: String?): Int = synchronized(queueLock) {
        pending.count { it.serverId == serverId }
    }

    fun snapshot(): List<ProblemEntryInput> = synchronized(queueLock) { pending.map { it.entry } }

    /** Creates an idempotent entryId and queues [input] scoped to [serverId] (persisting sealed when [store] is set). */
    fun enqueue(input: ProblemEntryInput, serverId: String? = serverIdProvider()): ProblemEntryInput? {
        if (input.kind.isAutomatic && !autoJournalEnabled) return null
        val t = if (!input.kind.isAutomatic) lastTelemetry else null
        val stamped = input.copy(
            entryId = input.entryId.ifBlank { idGen() },
            createdAt = input.createdAt ?: clock(),
            codec = input.codec ?: t?.codec,
            resolution = input.resolution ?: t?.resolution,
            transcodeMode = input.transcodeMode ?: t?.transcodeMode,
            droppedFrames = input.droppedFrames ?: t?.droppedFrames,
            rebufferCount = input.rebufferCount ?: t?.rebufferCount,
            firstFrameMs = input.firstFrameMs ?: t?.firstFrameMs,
            seekMs = input.seekMs ?: t?.seekMs,
        )
        synchronized(queueLock) {
            if (pending.any { it.entry.entryId == stamped.entryId }) return stamped
            while (pending.size >= maxQueue) pending.removeFirst()
            pending.addLast(QueuedProblemEntry(serverId = serverId, entry = stamped))
            persistLocked()
        }
        return stamped
    }

    /** Sends queued entries matching [serverId] (or unscoped legacy entries) to [client] in FIFO order. */
    suspend fun flushDetailed(client: StreamflixClient, serverId: String? = serverIdProvider()): FlushResult = flushMutex.withLock {
        var sent = 0
        var dropped = 0
        var rateLimited = false
        val attemptedIds = HashSet<String>()
        while (true) {
            val next = synchronized(queueLock) {
                pending.firstOrNull { queued ->
                    queued.entry.entryId !in attemptedIds && (queued.serverId == null || queued.serverId == serverId)
                }
            } ?: break
            attemptedIds += next.entry.entryId
            try {
                client.submitProblem(next.entry)
                synchronized(queueLock) {
                    if (pending.removeAll { it.entry.entryId == next.entry.entryId }) {
                        persistLocked()
                    }
                }
                sent++
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 400) {
                    synchronized(queueLock) {
                        if (pending.removeAll { it.entry.entryId == next.entry.entryId }) {
                            persistLocked()
                        }
                    }
                    dropped++
                } else if (e.status == 429) {
                    rateLimited = true
                    break
                } else {
                    break
                }
            } catch (_: Throwable) {
                break
            }
        }
        FlushResult(sent, dropped, rateLimited)
    }

    /** Sends queued entries matching [serverId] to [client] in FIFO order; returns count sent. */
    suspend fun flush(client: StreamflixClient, serverId: String? = serverIdProvider()): Int =
        flushDetailed(client, serverId).sent

    /** Removes all queued reports belonging to a deleted saved server. */
    fun removeForServer(serverId: String): Int = synchronized(queueLock) {
        val before = pending.size
        pending.removeAll { it.serverId == serverId }
        val removed = before - pending.size
        if (removed > 0) persistLocked()
        removed
    }

    /** Records an unclean-exit crash marker synchronously to be reported automatically on next start. */
    fun markCrash(reasonCode: String = "uncaught") {
        if (!autoJournalEnabled) return
        store?.putStringSync(SettingKeys.CRASH_MARKER, reasonCode.take(32))
    }

    /** Reports any crash marker left by a previous session and clears it. */
    fun collectPreviousCrash(appVersion: String, deviceKind: String, deviceName: String?, serverId: String? = serverIdProvider()): ProblemEntryInput? {
        val code = store?.getString(SettingKeys.CRASH_MARKER) ?: return null
        store.putStringSync(SettingKeys.CRASH_MARKER, null)
        return enqueue(
            ProblemEntryInput(
                entryId = "",
                kind = com.ks.streamflix.api.ProblemKind.AUTO_CRASH,
                failureCode = code,
                deviceKind = deviceKind,
                deviceName = deviceName,
                appVersion = appVersion,
            ),
            serverId = serverId,
        )
    }

    fun clearQueue() = synchronized(queueLock) {
        pending.clear()
        persistLocked()
    }
}
