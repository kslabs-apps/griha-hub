package com.ks.streamflix.plugins.subtitles

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.SubtitleList
import com.ks.streamflix.api.SubtitleTrack
import com.ks.streamflix.api.SubtitlesApi
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.server.TestServer
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitlesPluginTest {
    private inline fun <reified T> String.decode(): T = ApiV1.json.decodeFromString(this)
    private val srt = "﻿1\r\n00:00:00,500 --> 00:00:01,500\r\nHello\r\n\r\n2\r\n00:00:01,600 --> 00:00:02,000\r\nनमस्ते\r\n"

    @Test fun sideCarNamesAndConversion() {
        val dir = Files.createTempDirectory("subs")
        val video = Files.createFile(dir.resolve("Film (2020).mkv"))
        listOf("Film (2020).srt", "Film (2020).hi.srt", "Film (2020).en.forced.vtt", "Other.srt", "Film (2020) extra.srt").forEach { Files.createFile(dir.resolve(it)) }
        val found = SubtitleFiles.sideCars(video).map { it.path.fileName.toString() to (it.language to it.forced) }
        assertEquals(
            listOf("Film (2020).en.forced.vtt" to ("en" to true), "Film (2020).hi.srt" to ("hi" to false), "Film (2020).srt" to (null to false)),
            found,
        )
        assertEquals("WEBVTT\n\n1\n00:00:00.500 --> 00:00:01.500\nHello\n\n2\n00:00:01.600 --> 00:00:02.000\nनमस्ते\n", SubtitleFiles.srtToVtt(srt))
        assertEquals("Hindi (forced)", SubtitleFiles.label("hi", null, true, "x"))
    }

    @Test fun listsAndServesSideCarAndEmbeddedTracks() {
        val ff = Ffmpeg.locate()
        val media = Files.createTempDirectory("sf-media")
        Files.writeString(media.resolve("Film (2020).hi.srt"), srt)
        val withEmbedded = ff.ffmpeg != null && ff.ffprobe != null
        val video = media.resolve("Film (2020).mkv")
        if (withEmbedded) {
            val source = media.resolve("in.srt").also { Files.writeString(it, srt) }
            runBlocking {
                ff.ffmpegOutput(listOf("-f", "lavfi", "-i", "testsrc2=size=160x90:rate=10", "-i", source.toString(), "-t", "2", "-map", "0:v", "-map", "1:s",
                    "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:s", "srt", "-metadata:s:s:0", "language=eng", "-y", video.toString()))
            }
            Files.delete(source)
        } else {
            Files.write(video, ByteArray(100))
        }
        TestServer(plugins = listOf(SubtitlesPlugin(ff))).use { s ->
            s.setupOwner()
            val lib = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
            val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
            val tracks = s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks
            assertEquals("Hindi", tracks.first().label)
            val vtt = s.send(tracks.first().path)
            assertEquals("text/vtt; charset=utf-8", vtt.headers().firstValue("Content-Type").get())
            assertTrue(vtt.body().startsWith("WEBVTT") && "नमस्ते" in vtt.body())
            if (withEmbedded) {
                val embedded = tracks.single { it.id.startsWith("stream-") }
                assertEquals("English", embedded.label)
                val body = s.send(embedded.path).body()
                assertTrue(body.startsWith("WEBVTT") && "Hello" in body, body)
            }
            assertEquals(404, s.send(SubtitlesApi.track(item.id, "file-9")).statusCode())
            s.token = null
            assertEquals(401, s.send(tracks.first().path).statusCode())
        }
    }

    // Spec 57 B3: 4-line default Hindi track loses to 891-line Hindi track; labeled "(few lines)".
    @Test fun fewLinesTrackIsDemotedAndFullTrackPromotedToDefault() {
        val raw = listOf(
            SubtitleTrack("stream-2", "hi", "Hindi", forced = false, default = true, path = "/a.vtt", lineCount = 4),
            SubtitleTrack("stream-3", "hi", "Hindi", forced = false, default = false, path = "/b.vtt", lineCount = 891),
            SubtitleTrack("stream-4", "en", "English", forced = false, default = false, path = "/c.vtt", lineCount = 10),
        )
        val resolved = SubtitleFiles.resolveFewLines(raw)
        assertTrue(resolved[0].fewLines)
        assertEquals(false, resolved[0].default)
        assertEquals("Hindi (few lines)", resolved[0].label)
        assertEquals(false, resolved[1].fewLines)
        assertEquals(true, resolved[1].default)
        assertEquals(false, resolved[2].fewLines, "single track of another language is untouched")
    }

    // Spec 57 B3: parseProbe reads NUMBER_OF_FRAMES / NUMBER_OF_FRAMES-hin into SubtitleStream.lineCount.
    @Test fun parseProbeReadsSubtitleLineCountTags() {
        val json = """{
            "format": {"duration": "60.0"},
            "streams": [
                {"index": 0, "codec_type": "video", "codec_name": "h264", "width": 1920, "height": 1080, "avg_frame_rate": "24/1"},
                {"index": 2, "codec_type": "subtitle", "codec_name": "subrip", "tags": {"language": "hin", "NUMBER_OF_FRAMES": "4"}, "disposition": {"default": 1}},
                {"index": 3, "codec_type": "subtitle", "codec_name": "subrip", "tags": {"language": "hin", "NUMBER_OF_FRAMES-eng": "891"}, "disposition": {"default": 0}}
            ]
        }"""
        val info = Ffmpeg.parseProbe(42L, json)
        assertEquals(4, info.subtitles[0].lineCount)
        assertEquals(891, info.subtitles[1].lineCount)
    }

    // Spec 57 B3: end-to-end side-car cues counted once (4 vs 90 cues -> 4-cue marked fewLines).
    @Test fun sideCarTracksCountCuesAndMarkFewLines() {
        fun makeSrt(n: Int) = (1..n).joinToString("\n\n") { i -> "$i\n00:00:${(i / 60).toString().padStart(2, '0')},000 --> 00:00:${(i % 60).toString().padStart(2, '0')},500\nLine $i" }
        val media = Files.createTempDirectory("sf-subs-few")
        Files.write(media.resolve("Sample (2025).mkv"), ByteArray(100))
        Files.writeString(media.resolve("Sample (2025).hi.1.srt"), makeSrt(4))
        Files.writeString(media.resolve("Sample (2025).hi.2.srt"), makeSrt(90))
        TestServer(plugins = listOf(SubtitlesPlugin(Ffmpeg(null, null)))).use { s ->
            s.setupOwner()
            val lib = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
            val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
            val tracks = s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks
            assertEquals(2, tracks.size)
            assertTrue(tracks[0].fewLines)
            assertEquals(4, tracks[0].lineCount)
            assertEquals("Hindi (few lines)", tracks[0].label)
            assertEquals(false, tracks[1].fewLines)
            assertEquals(90, tracks[1].lineCount)
        }
    }

    // issue: SF-123
    @Test fun failedPacketCountLookupIsRememberedInMemoryWithRetryTtlAndNeverWritesEmptyJson() {
        if (System.getProperty("os.name").lowercase().contains("win")) return
        val dir = Files.createTempDirectory("sf-subs-c14")
        try {
            val video = Files.write(dir.resolve("Film (2026).mkv"), ByteArray(100))
            val counter = dir.resolve("probe-count.txt").toFile()
            val probeJson = """{"format":{"duration":"10.0"},"streams":[
                {"index":0,"codec_type":"video","codec_name":"h264","width":1280,"height":720,"avg_frame_rate":"24/1"},
                {"index":1,"codec_type":"subtitle","codec_name":"subrip","tags":{"language":"hin"}},
                {"index":2,"codec_type":"subtitle","codec_name":"subrip","tags":{"language":"hin"}}
            ]}"""
            val fakeProbe = dir.resolve("ffprobe.sh").toFile().apply {
                writeText(
                    """#!/bin/sh
                    for arg in "${'$'}@"; do
                        if [ "${'$'}arg" = "-count_packets" ]; then
                            echo x >> '${counter.absolutePath}'
                            exit 1
                        fi
                    done
                    cat <<'JSON'
$probeJson
JSON
                    """.trimIndent() + "\n",
                )
                setExecutable(true)
            }
            var now = 1_000L
            val plugin = SubtitlesPlugin(Ffmpeg(fakeProbe, null), emptyCountsRetryMillis = 60_000L, clock = { now })
            TestServer(plugins = listOf(plugin)).use { s ->
                s.setupOwner()
                val lib = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, dir.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                // First call invokes -count_packets and fails.
                assertEquals(2, s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks.size)
                assertEquals(1, counter.readLines().size, "first request should call -count_packets once")

                // Second call within TTL must NOT block on -count_packets again.
                now += 10_000L
                assertEquals(2, s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks.size)
                assertEquals(1, counter.readLines().size, "repeated request within TTL should reuse in-memory miss")

                // No permanent empty JSON file written to disk.
                val countsDir = s.dataDir.resolve("plugins/subtitles/counts")
                val jsonFiles = if (Files.isDirectory(countsDir)) Files.list(countsDir).use { it.filter { p -> p.toString().endsWith(".json") }.toList() } else emptyList()
                assertTrue(jsonFiles.isEmpty(), "empty/failed packet counts must NOT be written to disk: $jsonFiles")

                // After TTL expires, it retries.
                now += 60_001L
                assertEquals(2, s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks.size)
                assertEquals(2, counter.readLines().size, "request after TTL expiry should retry -count_packets")
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    // issue: SF-125
    @Test fun sideCarSubtitlesDecodeBomUtf8AndWindows1252() {
        val sample = "1\n00:00:00,500 --> 00:00:01,500\nCafé — naïve\n"
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        val win1252 = sample.toByteArray(java.nio.charset.Charset.forName("windows-1252"))

        assertEquals(sample, SubtitleFiles.decodeText(utf8Bom))
        assertEquals(sample, SubtitleFiles.decodeText(utf16Le))
        assertEquals(sample, SubtitleFiles.decodeText(utf16Be))
        assertEquals(sample, SubtitleFiles.decodeText(sample.toByteArray(Charsets.UTF_8)))
        assertEquals(sample, SubtitleFiles.decodeText(win1252))

        val media = Files.createTempDirectory("sf-subs-c16")
        try {
            Files.write(media.resolve("Classic (1995).mkv"), ByteArray(100))
            Files.write(media.resolve("Classic (1995).fr.srt"), win1252)
            Files.write(media.resolve("Classic (1995).en.vtt"), byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "WEBVTT\n\n00:00:00.500 --> 00:00:01.500\nCafé — naïve\n".toByteArray(Charsets.UTF_16LE))
            TestServer(plugins = listOf(SubtitlesPlugin(Ffmpeg(null, null)))).use { s ->
                s.setupOwner()
                val lib = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val tracks = s.send(SubtitlesApi.list(item.id)).body().decode<SubtitleList>().tracks
                assertEquals(2, tracks.size)
                val frVtt = s.send(tracks.single { it.language == "fr" }.path).body()
                val enVtt = s.send(tracks.single { it.language == "en" }.path).body()
                assertTrue("Café — naïve" in frVtt, "windows-1252 SRT should decode cleanly: $frVtt")
                assertTrue(enVtt.startsWith("WEBVTT") && "Café — naïve" in enVtt, "UTF-16LE VTT should decode cleanly: $enVtt")
            }
        } finally {
            media.toFile().deleteRecursively()
        }
    }
}
