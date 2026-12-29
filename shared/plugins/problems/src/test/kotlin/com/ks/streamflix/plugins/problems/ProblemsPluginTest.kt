package com.ks.streamflix.plugins.problems

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProblemEntryInput
import com.ks.streamflix.api.ProblemEntryList
import com.ks.streamflix.api.ProblemJournalToggle
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.server.TestServer
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString

class ProblemsPluginTest {
    @Test fun playbackFailureProducesPlainSummaryAndTechnicalDetails() {
        val dir = createTempDirectory("problems-summary")
        try {
            var now = 1_700_000_000_000L
            val store = ProblemStore(dir, null, { now }, maxBytes = 1024 * 1024, retentionDays = 30, maxPerHour = 60)
            val saved = store.add(
                ProblemEntryInput(
                    entryId = "e-1",
                    kind = ProblemKind.ANNOYING,
                    tvChoice = TvProblemChoice.STOPS_OR_STUTTERS,
                    resolution = "4k",
                    codec = "hevc",
                    droppedFrames = 14,
                    transcodeMode = "converted",
                ),
                userId = 1,
                deviceId = 10,
            ) as AddResult.Saved
            assertEquals("Stopped or stuttered, 4K film, 14 pictures lost", saved.entry.summary)
            assertTrue(saved.entry.details.contains("hevc"))
            assertTrue(saved.entry.details.contains("dropped=14"))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun offlineRetriesDeduplicateAndNotesAreSealedAtRest() {
        val dir = createTempDirectory("problems-seal")
        try {
            val now = 1_700_000_000_000L
            val store = ProblemStore(dir, null, { now }, maxBytes = 1024 * 1024, retentionDays = 30, maxPerHour = 60)
            val secretNote = "Stopped right when subtitles turned on."
            val input = ProblemEntryInput(
                entryId = "retry-1",
                kind = ProblemKind.CANNOT_USE,
                note = secretNote,
                failureStep = "decode",
                codec = "ac3",
            )
            assertTrue(store.add(input, userId = 2, deviceId = 20) is AddResult.Saved)
            assertTrue(store.add(input, userId = 2, deviceId = 20) is AddResult.Duplicate)
            assertTrue(store.add(input.copy(entryId = "retry-2"), userId = 2, deviceId = 20) is AddResult.Saved)
            assertTrue(store.add(input.copy(entryId = "retry-3"), userId = 2, deviceId = 20) is AddResult.Saved)

            val raw = Files.readString(dir.resolve("problems.jsonl"))
            assertFalse(raw.contains(secretNote), "owner note must be sealed on disk")

            val listed = store.list(isOwner = true, userId = 1, deviceId = null)
            assertEquals(3, listed.entries.size)
            assertEquals(secretNote, listed.entries.first().note)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun injectedTitleAndPathNeverAppearInJournalFile() {
        val dir = createTempDirectory("problems-strip")
        try {
            val store = ProblemStore(dir, null, { 1_700_000_000_000L }, maxBytes = 1024 * 1024, retentionDays = 30, maxPerHour = 60)
            store.add(
                ProblemEntryInput(
                    entryId = "strip-1",
                    kind = ProblemKind.AUTO_PLAYBACK_FAILED,
                    codec = "/Users/owner/Movies/SecretFilm.mkv",
                    resolution = "Secret Film Title (2024)",
                    failureStep = "open file /Volumes/Drive",
                    failureCode = "http://192.168.1.9:8742/key",
                ),
                userId = 1,
                deviceId = 10,
            )
            val raw = Files.readString(dir.resolve("problems.jsonl"))
            assertFalse(raw.contains("SecretFilm"))
            assertFalse(raw.contains("Secret Film"))
            assertFalse(raw.contains("/Volumes"))
            assertFalse(raw.contains("192.168.1.9"))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun disabledAndLimitsEnforced() {
        val dir = createTempDirectory("problems-limits")
        try {
            var now = 1_700_000_000_000L
            val store = ProblemStore(dir, null, { now }, maxBytes = 900, retentionDays = 30, maxPerHour = 5)
            store.setEnabled(false)
            // Auto events are dropped when auto-journal is OFF; manual reports always save!
            assertEquals(AddResult.Disabled, store.add(ProblemEntryInput("off-auto", ProblemKind.AUTO_PLAYBACK_FAILED), 1, 10))
            assertFalse(Files.exists(dir.resolve("problems.jsonl")))
            assertTrue(store.add(ProblemEntryInput("off-manual", ProblemKind.IDEA), 1, 10) is AddResult.Saved)

            store.setEnabled(true)
            repeat(4) { i ->
                assertTrue(store.add(ProblemEntryInput("r-$i", ProblemKind.IDEA, note = "x".repeat(200)), 1, 10) is AddResult.Saved)
                now += 1000
            }
            assertEquals(AddResult.RateLimited, store.add(ProblemEntryInput("r-6", ProblemKind.IDEA), 1, 10))
            assertTrue(Files.size(dir.resolve("problems.jsonl")) <= 900)

            now += 31L * 86_400_000L
            assertEquals(0, store.list(isOwner = true, userId = 1, deviceId = null).entries.size)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun deviceVisibilityAndOwnerOverrideThroughHttp() = TestServer(plugins = listOf(ProblemsPlugin())).use { s ->
        s.setupOwner()
        val ownerToken = s.token
        runBlocking { s.server.auth.addUser("alice", "alice-pass-1") }
        runBlocking { s.server.auth.addUser("bob", "bob-pass-1") }
        val aliceTok = runBlocking { s.server.auth.signIn("alice", "alice-pass-1", "phone").first }
        val bobTok = runBlocking { s.server.auth.signIn("bob", "bob-pass-1", "tv").first }

        s.token = aliceTok
        assertEquals(201, s.send(ProblemsApi.ENTRIES, "POST", ApiV1.json.encodeToString(ProblemEntryInput("a-1", ProblemKind.IDEA, note = "alice idea"))).statusCode())
        s.token = bobTok
        assertEquals(201, s.send(ProblemsApi.ENTRIES, "POST", ApiV1.json.encodeToString(ProblemEntryInput("b-1", ProblemKind.ANNOYING, note = "bob issue"))).statusCode())

        s.token = aliceTok
        val aliceList = ApiV1.json.decodeFromString<ProblemEntryList>(s.send(ProblemsApi.ENTRIES).body())
        assertEquals(listOf("a-1"), aliceList.entries.map { it.id })

        s.token = ownerToken
        val ownerList = ApiV1.json.decodeFromString<ProblemEntryList>(s.send(ProblemsApi.ENTRIES).body())
        assertEquals(setOf("a-1", "b-1"), ownerList.entries.map { it.id }.toSet())

        // Non-owner cannot change global journal toggle
        s.token = aliceTok
        assertEquals(403, s.send(ProblemsApi.SETTINGS, "PUT", ApiV1.json.encodeToString(ProblemJournalToggle(false))).statusCode())
        // Owner can disable auto-journal (blocks AUTO_*, still saves manual reports)
        s.token = ownerToken
        assertEquals(200, s.send(ProblemsApi.SETTINGS, "PUT", ApiV1.json.encodeToString(ProblemJournalToggle(false))).statusCode())
        s.token = aliceTok
        assertEquals(204, s.send(ProblemsApi.ENTRIES, "POST", ApiV1.json.encodeToString(ProblemEntryInput("a-auto-off", ProblemKind.AUTO_PLAYBACK_FAILED))).statusCode())
        assertEquals(201, s.send(ProblemsApi.ENTRIES, "POST", ApiV1.json.encodeToString(ProblemEntryInput("a-manual-on", ProblemKind.IDEA))).statusCode())
    }

    @Test fun problemsAdminHtmlPageAnswers200WithHeadingAndSupportsToggleAndDelete() = TestServer(plugins = listOf(ProblemsPlugin())).use { s ->
        s.setupOwner()
        val ownerToken = s.token
        runBlocking { s.server.auth.addUser("viewer", "viewer-pass-1") }
        val viewerTok = runBlocking { s.server.auth.signIn("viewer", "viewer-pass-1", "phone").first }

        // Save one entry first.
        assertEquals(201, s.send(ProblemsApi.ENTRIES, "POST", ApiV1.json.encodeToString(ProblemEntryInput("p-html-1", ProblemKind.IDEA, note = "Need simpler dashboard"))).statusCode())

        // Unauthenticated redirects to /login.
        s.token = null
        assertEquals(302, s.send("/plugins/problems").statusCode())

        // Non-owner is forbidden.
        s.token = viewerTok
        assertEquals(403, s.send("/plugins/problems").statusCode())

        // Owner sees 200 with heading and the saved entry.
        s.token = ownerToken
        val page = s.send("/plugins/problems")
        assertEquals(200, page.statusCode())
        val html = page.body()
        assertTrue("<h1" in html && "Problems and ideas" in html, html)
        assertTrue("Need simpler dashboard" in html, html)
        val csrf = Regex("name=csrf value=\"([^\"]+)\"").find(html)!!.groupValues[1]
        val cookie = page.headers().allValues("set-cookie").first { it.startsWith("sf_csrf") }.substringBefore(';')

        fun postForm(path: String, form: String) = s.http.send(
            java.net.http.HttpRequest.newBuilder(java.net.URI("${s.base}$path"))
                .header("Authorization", "Bearer $ownerToken")
                .header("Cookie", cookie)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("csrf=$csrf&$form"))
                .build(),
            java.net.http.HttpResponse.BodyHandlers.ofString(),
        ).statusCode()

        // Toggle auto-journal off.
        assertEquals(302, postForm("/plugins/problems/settings", ""))
        assertFalse(ApiV1.json.decodeFromString<com.ks.streamflix.api.ProblemJournalSettings>(s.send(ProblemsApi.SETTINGS).body()).enabled)

        // Delete the entry.
        assertEquals(302, postForm("/plugins/problems/delete", "id=p-html-1"))
        val after = ApiV1.json.decodeFromString<ProblemEntryList>(s.send(ProblemsApi.ENTRIES).body())
        assertTrue(after.entries.isEmpty())
    }

    @Test fun problemsPageFormatsTimeInLocalZoneNotRawUtcIso() {
        val fixedEpoch = Instant.parse("2026-06-15T10:00:00Z").toEpochMilli()
        val kolkata = ZoneId.of("Asia/Kolkata")
        TestServer(plugins = listOf(ProblemsPlugin(clock = { fixedEpoch }, zoneId = kolkata))).use { s ->
            s.setupOwner()
            assertEquals(
                201,
                s.send(
                    ProblemsApi.ENTRIES,
                    "POST",
                    ApiV1.json.encodeToString(ProblemEntryInput("tz-1", ProblemKind.IDEA, note = "Local clock check")),
                ).statusCode(),
            )
            for (lang in listOf("en", "hi")) {
                val res = s.http.send(
                    java.net.http.HttpRequest.newBuilder(java.net.URI("${s.base}/plugins/problems"))
                        .header("Authorization", "Bearer ${s.token}")
                        .header("Accept-Language", lang)
                        .GET()
                        .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString(),
                )
                assertEquals(200, res.statusCode())
                val html = res.body()
                val expected = Instant.ofEpochMilli(fixedEpoch)
                    .atZone(kolkata)
                    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.forLanguageTag(lang)))
                assertTrue(expected in html, "Expected $lang local IST timestamp '$expected' in:\n$html")
                assertFalse("2026-06-15T10:00:00Z" in html, "Raw UTC ISO timestamp must not appear in $lang HTML")
                val metaText = Regex("<li><div><b>[^<]*</b>(?:<p>[^<]*</p>)?<div class=m>([^<]+)</div>").find(html)!!.groupValues[1]
                val timePart = metaText.substringBefore(" · ")
                assertFalse(timePart.endsWith("Z"), "Rendered timestamp must not end with Z in $lang: '$timePart'")
            }
        }
    }
}
