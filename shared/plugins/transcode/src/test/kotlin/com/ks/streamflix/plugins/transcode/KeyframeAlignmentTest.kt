package com.ks.streamflix.plugins.transcode

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DeviceProfile
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.PlayMethod
import com.ks.streamflix.api.PlaybackDecision
import com.ks.streamflix.api.PlaybackRequest
import com.ks.streamflix.api.TranscodeApi
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.server.TestServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// issue: SF-116
class KeyframeAlignmentTest {
    private inline fun <reified T> String.decode(): T = ApiV1.json.decodeFromString(this)
    private val chrome = DeviceProfile(listOf("mp4", "webm"), listOf("h264"), listOf("aac"))
    private val segPattern = Regex("""seg_\d{5}\.m4s""")

    @Test fun remuxWithThreeSecondKeyframesMatchesPlaylistFromStartAndAfterSeek() {
        verifyKeyframeAlignment(
            name = "3s",
            durationSec = 24,
            forceKeyFrames = "expr:gte(t,n_forced*3)",
            bFrames = 0,
            seekTargetsMs = listOf(0L, 12_000L, 18_000L),
        )
    }

    @Test fun remuxWithIrregularKeyframesMatchesPlaylistFromStartAndAfterSeek() {
        verifyKeyframeAlignment(
            name = "irregular",
            durationSec = 32,
            forceKeyFrames = "0,2.0,3.5,4.1,7.8,13.2,15.0,19.9,24.5,29.1",
            bFrames = 0,
            seekTargetsMs = listOf(0L, 4_120L, 13_200L, 29_120L),
        )
    }

    @Test fun remuxWithBFramesMatchesPlaylistFromStartAndAfterSeek() {
        verifyKeyframeAlignment(
            name = "bframes",
            durationSec = 24,
            forceKeyFrames = "0,3.0,6.0,9.0,12.0,15.0,18.0,21.0",
            bFrames = 2,
            seekTargetsMs = listOf(0L, 12_000L),
        )
    }

    private fun verifyKeyframeAlignment(
        name: String,
        durationSec: Int,
        forceKeyFrames: String,
        bFrames: Int,
        seekTargetsMs: List<Long>,
    ) {
        val ff = Ffmpeg.locate()
        if (ff.ffmpeg == null || ff.ffprobe == null) return
        val media = Files.createTempDirectory("sf-kf-$name-")
        val dataDir = Files.createTempDirectory("sf-kf-data-$name-")
        try {
            val film = media.resolve("Film-$name.mkv")
            runBlocking {
                val args = buildList {
                    addAll(listOf("-f", "lavfi", "-i", "testsrc2=size=320x240:rate=24"))
                    addAll(listOf("-f", "lavfi", "-i", "sine=f=440"))
                    addAll(listOf("-t", "$durationSec"))
                    addAll(listOf("-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p"))
                    addAll(listOf("-bf", "$bFrames"))
                    addAll(listOf("-g", "9999", "-keyint_min", "9999", "-sc_threshold", "0"))
                    addAll(listOf("-force_key_frames", forceKeyFrames))
                    addAll(listOf("-c:a", "aac", "-shortest", "-y", film.toString()))
                }
                val out = ff.ffmpegOutput(args)
                assertTrue(out != null && Files.isRegularFile(film), "failed to generate test video $name")
            }
            val expectedKeyframes = runBlocking { ff.keyframes(film) }!!
            assertTrue(expectedKeyframes.size >= 5, "expected multiple keyframes in $name: $expectedKeyframes")

            val plugin = TranscodePlugin(ff, maxRunning = 1)
            TestServer(plugins = listOf(plugin), dataDir = dataDir).use { s ->
                s.setupOwner()
                val lib = runBlocking {
                    s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also {
                        s.server.libraries.scan(it.id)
                    }
                }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                for (startMs in seekTargetsMs) {
                    val decision = s.send(
                        TranscodeApi.playback(item.id),
                        "POST",
                        ApiV1.json.encodeToString(PlaybackRequest(chrome, startMs)),
                    ).body().decode<PlaybackDecision>()
                    assertEquals(PlayMethod.REMUX, decision.method, "$name startMs=$startMs must remux")
                    val playlist = s.send(decision.path).body()
                    val playlistSegments = segPattern.findAll(playlist).map { it.value }.toList()
                    val base = decision.path.substringBeforeLast('/')
                    val sid = decision.sessionId!!
                    val sessionDir = findSessionDir(dataDir, sid)

                    val startIndex = if (startMs == 0L) 0 else {
                        val starts = Decision.segmentStarts(decision.durationMs!! / 1000.0, expectedKeyframes)
                        starts.indexOfLast { it <= startMs / 1000.0 + 0.001 }.coerceAtLeast(0)
                    }
                    val expectedFromSeek = playlistSegments.drop(startIndex)
                    assertTrue(expectedFromSeek.isNotEmpty(), "$name startMs=$startMs expected segments")

                    // Wait for FFmpeg to produce init.mp4 and the final segment listed in the playlist.
                    assertEquals(200, s.bytes("$base/init.mp4").statusCode(), "$name startMs=$startMs init.mp4")
                    for (seg in expectedFromSeek) {
                        val resp = s.bytes("$base/$seg")
                        assertEquals(200, resp.statusCode(), "$name startMs=$startMs missing $seg (playlist=${playlistSegments.size})")
                    }
                    // Give FFmpeg a brief moment to finalize and close if at end of file.
                    val deadline = System.currentTimeMillis() + 5_000
                    while (Files.list(sessionDir).use { st -> st.filter { segPattern.matches(it.fileName.toString()) }.count() } < expectedFromSeek.size.toLong() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(50)
                    }
                    Thread.sleep(200)

                    val diskSegments = Files.list(sessionDir).use { stream ->
                        stream.map { it.fileName.toString() }
                            .filter { segPattern.matches(it) }
                            .sorted()
                            .toList()
                    }
                    assertEquals(
                        expectedFromSeek,
                        diskSegments,
                        "$name startMs=$startMs: disk segments must match server playlist segments 1:1 (playlist=${playlistSegments.size}, disk=${diskSegments.size})",
                    )

                    assertEquals(204, s.send(TranscodeApi.session(sid), "DELETE").statusCode())
                }
            }
        } finally {
            media.toFile().deleteRecursively()
            dataDir.toFile().deleteRecursively()
        }
    }

    private fun findSessionDir(dataDir: Path, sessionId: String): Path {
        Files.walk(dataDir).use { stream ->
            return stream.filter { Files.isDirectory(it) && it.fileName.toString() == sessionId }
                .findFirst()
                .orElseThrow { AssertionError("session dir $sessionId not found under $dataDir") }
        }
    }
}
