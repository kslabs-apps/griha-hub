package com.ks.streamflix.client

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProblemEntry
import com.ks.streamflix.api.ProblemEntryInput
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.api.formatProblemDetails
import com.ks.streamflix.api.formatProblemSummary
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.problems.PlaybackTelemetry
import com.ks.streamflix.client.problems.ProblemJournalClient
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString

class ProblemJournalClientTest {
    private fun okReply(input: ProblemEntryInput): HttpResponse {
        val reply = ProblemEntry(
            id = input.entryId,
            createdAt = input.createdAt ?: 0L,
            kind = input.kind,
            tvChoice = input.tvChoice,
            summary = formatProblemSummary(input.kind, input.tvChoice, input.resolution, input.droppedFrames, input.rebufferCount, input.failureStep, input.disconnectMs, input.firstFrameMs, input.appVersion, input.deviceKind),
            details = formatProblemDetails(input.kind, input.tvChoice, input.codec, input.resolution, input.transcodeMode, input.firstFrameMs, input.seekMs, input.rebufferCount, input.droppedFrames, input.disconnectMs, input.failureStep, input.failureCode, input.appVersion, input.serverVersion, input.deviceKind),
            note = input.note,
            ownerUserId = 1,
        )
        return HttpResponse(201, ApiV1.json.encodeToString(reply).toByteArray())
    }

    @Test fun offlineQueueSendsThreeNotSixAndCapsAt200() = runBlocking {
        val journal = ProblemJournalClient(maxQueue = 200)
        val n1 = journal.enqueue(ProblemEntryInput("q-1", ProblemKind.CANNOT_USE, note = "First note"))!!
        journal.enqueue(ProblemEntryInput("q-2", ProblemKind.ANNOYING, tvChoice = TvProblemChoice.STOPS_OR_STUTTERS, resolution = "4k", droppedFrames = 14))
        journal.enqueue(ProblemEntryInput("q-3", ProblemKind.IDEA, note = "Third note"))
        journal.enqueue(n1)
        assertEquals(3, journal.pendingCount())

        val offlineClient = StreamflixClient(
            object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?) =
                    throw RuntimeException("offline")
            },
            "http://offline.invalid",
        )
        assertEquals(0, journal.flush(offlineClient))
        assertEquals(3, journal.pendingCount())

        val received = linkedMapOf<String, ProblemEntryInput>()
        val onlineClient = StreamflixClient(
            object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    assertEquals("POST", method)
                    assertTrue(url.endsWith(ProblemsApi.ENTRIES))
                    val input = ApiV1.json.decodeFromString<ProblemEntryInput>(body!!)
                    received[input.entryId] = input
                    return okReply(input)
                }
            },
            "http://online.local",
            token = "tok",
        )
        assertEquals(3, journal.flush(onlineClient))
        assertEquals(0, journal.pendingCount())
        assertEquals(0, journal.flush(onlineClient))
        assertEquals(setOf("q-1", "q-2", "q-3"), received.keys)

        repeat(210) { i -> journal.enqueue(ProblemEntryInput("cap-$i", ProblemKind.IDEA)) }
        assertEquals(200, journal.pendingCount())
        assertEquals("cap-10", journal.snapshot().first().entryId)
    }

    @Test fun queueSurvivesRestartViaSealedStorageKey() = runBlocking {
        assertTrue(SettingKeys.isCredential(SettingKeys.PROBLEM_QUEUE), "PROBLEM_QUEUE must use sealed credential storage")
        val store = MemorySettings()
        val first = ProblemJournalClient(store = store)
        first.enqueue(ProblemEntryInput("pers-1", ProblemKind.CANNOT_USE, note = "Before restart"))
        first.enqueue(ProblemEntryInput("pers-2", ProblemKind.ANNOYING, resolution = "4k", droppedFrames = 8))
        assertEquals(2, first.pendingCount())
        assertNotNull(store.getString(SettingKeys.PROBLEM_QUEUE))

        // Simulate app restart with a fresh client reading the same sealed store
        val restarted = ProblemJournalClient(store = store)
        assertEquals(2, restarted.pendingCount())
        val sent = mutableListOf<String>()
        val onlineClient = StreamflixClient(
            object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    val input = ApiV1.json.decodeFromString<ProblemEntryInput>(body!!)
                    sent += input.entryId
                    return okReply(input)
                }
            },
            "http://online.local",
            token = "tok",
        )
        val res = restarted.flushDetailed(onlineClient)
        assertEquals(2, res.sent)
        assertEquals(0, restarted.pendingCount())
        assertNull(store.getString(SettingKeys.PROBLEM_QUEUE))
        assertEquals(listOf("pers-1", "pers-2"), sent)
    }

    @Test fun http400DropsBadEntryAnd429WaitsAndCancellationRethrows() = runBlocking {
        val journal = ProblemJournalClient()
        journal.enqueue(ProblemEntryInput("bad-400", ProblemKind.IDEA))
        journal.enqueue(ProblemEntryInput("wait-429", ProblemKind.IDEA))
        journal.enqueue(ProblemEntryInput("later-ok", ProblemKind.IDEA))

        val client400Then429 = StreamflixClient(
            object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    val input = ApiV1.json.decodeFromString<ProblemEntryInput>(body!!)
                    return when (input.entryId) {
                        "bad-400" -> HttpResponse(400, """{"code":"common.error.badRequest"}""".toByteArray())
                        "wait-429" -> HttpResponse(429, """{"code":"problems.error.rateLimited"}""".toByteArray())
                        else -> okReply(input)
                    }
                }
            },
            "http://online.local",
            token = "tok",
        )
        val res = journal.flushDetailed(client400Then429)
        assertEquals(1, res.dropped)
        assertEquals(0, res.sent)
        assertTrue(res.rateLimited)
        // bad-400 dropped; wait-429 and later-ok stay queued in order
        assertEquals(listOf("wait-429", "later-ok"), journal.snapshot().map { it.entryId })

        val cancelClient = StreamflixClient(
            object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    throw CancellationException("caller cancelled")
                }
            },
            "http://online.local",
            token = "tok",
        )
        assertFailsWith<CancellationException> { journal.flushDetailed(cancelClient) }
        assertEquals(2, journal.pendingCount())
    }

    @Test fun autoOffStillAllowsManualReportsAndAttachesTelemetryAndCrashMarker() {
        val store = MemorySettings()
        val journal = ProblemJournalClient(store = store)
        journal.lastTelemetry = PlaybackTelemetry(codec = "hevc", resolution = "4k", transcodeMode = "direct", droppedFrames = 5)
        journal.autoJournalEnabled = false

        // Automatic event dropped when switch is OFF
        assertNull(journal.enqueue(ProblemEntryInput("auto-off", ProblemKind.AUTO_PLAYBACK_FAILED)))
        // Manual report STILL queues and carries technical telemetry
        val manual = journal.enqueue(ProblemEntryInput("man-1", ProblemKind.ANNOYING, note = "Frame skipped"))!!
        assertEquals("hevc", manual.codec)
        assertEquals("4k", manual.resolution)
        assertEquals(5, manual.droppedFrames)
        assertEquals(1, journal.pendingCount())

        // Re-enable auto and test crash marker collected once on next start
        journal.autoJournalEnabled = true
        journal.markCrash("out_of_memory")
        val crash = journal.collectPreviousCrash("1.14.0", "desktop", "Study Mac")
        assertNotNull(crash)
        assertEquals(ProblemKind.AUTO_CRASH, crash.kind)
        assertNull(journal.collectPreviousCrash("1.14.0", "desktop", "Study Mac"))
    }

    @Test fun annoyingWithoutSymptomNeverInventsStoppedOrStuttered() {
        val summary = formatProblemSummary(
            kind = ProblemKind.ANNOYING,
            tvChoice = null,
            resolution = null,
            droppedFrames = null,
            rebufferCount = null,
            failureStep = null,
            disconnectMs = null,
            firstFrameMs = null,
            appVersion = "1.14.0",
            deviceKind = "desktop",
        )
        assertEquals("Annoying", summary)
        assertFalse(summary.contains("Stopped"))

        val tvSummary = formatProblemSummary(
            kind = ProblemKind.ANNOYING,
            tvChoice = TvProblemChoice.STOPS_OR_STUTTERS,
            resolution = "4k",
            droppedFrames = 14,
            rebufferCount = null,
            failureStep = null,
            disconnectMs = null,
            firstFrameMs = null,
            appVersion = "1.14.0",
            deviceKind = "tv",
        )
        assertEquals("Stopped or stuttered, 4K film, 14 pictures lost", tvSummary)
    }
}
