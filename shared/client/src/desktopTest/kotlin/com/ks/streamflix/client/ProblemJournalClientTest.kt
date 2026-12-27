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
import com.ks.streamflix.client.problems.ProblemJournalClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString

class ProblemJournalClientTest {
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

    @Test fun disabledWritesNothingAndSummaryHidesCodes() {
        val journal = ProblemJournalClient()
        journal.enabled = false
        assertEquals(null, journal.enqueue(ProblemEntryInput("off-1", ProblemKind.IDEA)))
        assertEquals(0, journal.pendingCount())

        val summary = formatProblemSummary(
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
        assertEquals("Stopped or stuttered, 4K film, 14 pictures lost", summary)
        assertFalse(summary.contains("dropped="))
        assertFalse(summary.contains("hevc"))

        val details = formatProblemDetails(
            kind = ProblemKind.ANNOYING,
            tvChoice = TvProblemChoice.STOPS_OR_STUTTERS,
            codec = "hevc",
            resolution = "4k",
            transcodeMode = "converted",
            firstFrameMs = 412,
            seekMs = null,
            rebufferCount = 1,
            droppedFrames = 14,
            disconnectMs = null,
            failureStep = null,
            failureCode = null,
            appVersion = "1.14.0",
            serverVersion = "1.14.0",
            deviceKind = "tv",
        )
        assertTrue(details.contains("hevc · 4k · converted"))
        assertTrue(details.contains("dropped=14"))
    }
}
