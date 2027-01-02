package com.ks.streamflix.ffmpeg

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FfmpegTest {
    private val sample = javaClass.getResource("/probe-sample.json")!!.readText()

    @Test fun parsesRecordedProbe() {
        val info = Ffmpeg.parseProbe(7, sample)
        assertEquals(7, info.itemId)
        assertEquals(5023L, info.durationMs) // 5 s of video; the AAC audio runs 23 ms longer
        assertEquals("h264", info.video!!.codec)
        assertEquals(320 to 180, info.video!!.width to info.video!!.height)
        assertEquals(25.0, info.video!!.frameRate)
        assertEquals(listOf("eng", "hin"), info.audio.map { it.language })
        val sub = info.subtitles.single()
        assertEquals("subrip", sub.codec)
        assertEquals("hin", sub.language)
        assertEquals("Hindi", sub.title)
        assertTrue(sub.default)
    }

    @Test fun locatesOnlyWhatExists() {
        val dir = Files.createTempDirectory("ff").toFile()
        val probe = File(dir, "ffprobe").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        val found = Ffmpeg.locate(mapOf("STREAMFLIX_FFMPEG_DIR" to dir.path, "PATH" to ""), windows = false)
        assertEquals(probe, found.ffprobe)
        val none = Ffmpeg.locate(mapOf("PATH" to dir.path + "/nothing"), windows = false)
        // The usual places may hold a real FFmpeg on this machine; a missing folder alone finds nothing.
        if (!File("/opt/homebrew/bin/ffprobe").exists() && !File("/usr/local/bin/ffprobe").exists() && !File("/usr/bin/ffprobe").exists()) assertNull(none.ffprobe)
    }

    @Test fun theOverrideComesFirstThenTheBundledCopyThenPath() {
        fun folder(name: String, executable: Boolean = true) = Files.createTempDirectory(name).toFile().also { d ->
            listOf("ffmpeg", "ffprobe").forEach { File(d, it).apply { writeText("#!/bin/sh\n"); setExecutable(executable) } }
        }
        val override = folder("override")
        val bundled = folder("bundled", executable = false) // as an installer that drops the execute bit leaves it
        val onPath = folder("path")
        assertEquals(File(override, "ffmpeg"), Ffmpeg.locate(mapOf("STREAMFLIX_FFMPEG_DIR" to override.path, "PATH" to onPath.path), windows = false, bundled = bundled.path).ffmpeg)
        val found = Ffmpeg.locate(mapOf("PATH" to onPath.path), windows = false, bundled = bundled.path)
        assertEquals(File(bundled, "ffmpeg"), found.ffmpeg, "the bundled copy beats PATH, and gets its execute bit back")
        assertEquals(File(bundled, "ffprobe"), found.ffprobe)
        assertEquals(File(onPath, "ffmpeg"), Ffmpeg.locate(mapOf("PATH" to onPath.path), windows = false, bundled = null).ffmpeg)
    }

    @Test fun dolbyAtmosIsReadFromTheProfile() {
        val json = """{"streams":[{"index":0,"codec_type":"audio","codec_name":"eac3","profile":"Dolby Digital Plus + Dolby Atmos"},
            {"index":1,"codec_type":"audio","codec_name":"eac3"}]}"""
        assertEquals(listOf(true, false), Ffmpeg.parseProbe(1, json).audio.map { it.atmos })
    }

    /** Runs only where FFmpeg is installed (the owner's Mac, CI with FFmpeg). */
    @Test fun realProbeWhenInstalled() {
        val ff = Ffmpeg.locate()
        if (ff.ffprobe == null || ff.ffmpeg == null) return
        val dir = Files.createTempDirectory("ffreal")
        val file = dir.resolve("t.mp4")
        val made = kotlinx.coroutines.runBlocking {
            ff.ffmpegOutput(listOf("-f", "lavfi", "-i", "testsrc2=size=160x90:rate=10", "-t", "1", "-pix_fmt", "yuv420p", "-y", file.toString()))
        }
        assertNotNull(made)
        val info = kotlinx.coroutines.runBlocking { ff.probe(1, file) }!!
        assertEquals(160, info.video!!.width)
        assertTrue(info.durationMs!! in 900..1100)
        assertNotNull(ff.version)
    }

    private val listed = " V....D h264_videotoolbox    VideoToolbox\n V....D h264_nvenc  NVIDIA\n V....D h264_amf AMD\n V....D h264_mf MF\n"

    @Test fun theEncoderIsTheHardwareOneThenSoftwareThenNone() {
        // macOS: hardware VideoToolbox, then VideoToolbox with software allowed.
        assertEquals(listOf<String>(), Ffmpeg.chooseEncoder("Mac OS X", listed) { true }?.options)
        assertEquals(listOf("-allow_sw", "1"), Ffmpeg.chooseEncoder("Mac OS X", listed) { it.software }?.options)
        // Windows: NVENC, AMF, then Media Foundation; Quick Sync and libx264 are never tried when absent.
        val tried = mutableListOf<String>()
        assertNull(Ffmpeg.chooseEncoder("Windows 11", listed) { tried += it.name; false })
        assertEquals(listOf("h264_nvenc", "h264_amf", "h264_mf"), tried)
        // An FFmpeg installed by hand with libx264 is a software fallback too; with nothing that works, none.
        assertEquals("libx264", Ffmpeg.chooseEncoder("Linux", " V..... libx264  H.264\n") { true }?.name)
        assertNull(Ffmpeg.chooseEncoder("Linux", listed) { true })
    }

    @Test fun timeoutStartsWhenProcessStartsNotAfterOutputEnds() {
        if (System.getProperty("os.name").lowercase().contains("win")) return
        val dir = Files.createTempDirectory("ff-timeout").toFile()
        try {
            // Prints partial output, then hangs without closing stdout (simulates a stuck drive).
            val hang = File(dir, "hang.sh").apply {
                writeText("#!/bin/sh\nprintf 'partial'\nexec sleep 30\n")
                setExecutable(true)
            }
            val startedRun = System.nanoTime()
            val runOut = Ffmpeg.run(listOf(hang.path), timeoutSeconds = 1)
            val runMs = (System.nanoTime() - startedRun) / 1_000_000
            assertNull(runOut, "partial output from a timed-out process must be discarded")
            assertTrue(runMs < 5_000, "Ffmpeg.run hung instead of timing out from start ($runMs ms)")

            val ff = Ffmpeg(hang, hang)
            val startedOut = System.nanoTime()
            val out = kotlinx.coroutines.runBlocking { ff.ffmpegOutput(emptyList(), timeoutSeconds = 1) }
            val outMs = (System.nanoTime() - startedOut) / 1_000_000
            assertNull(out, "partial output from a timed-out ffmpegOutput must be discarded")
            assertTrue(outMs < 5_000, "ffmpegOutput hung instead of timing out from start ($outMs ms)")
        } finally {
            dir.deleteRecursively()
        }
    }

    // issue: SF-122
    @Test fun parseProbeHandlesZeroOverZeroAvgFrameRateAndFallsBackToRFrameRate() {
        val withFallback = """{
            "format": {"duration": "10.0"},
            "streams": [{
                "index": 0, "codec_type": "video", "codec_name": "h264",
                "width": 1280, "height": 720,
                "avg_frame_rate": "0/0",
                "r_frame_rate": "30000/1001"
            }]
        }"""
        val infoFallback = Ffmpeg.parseProbe(1, withFallback)
        assertEquals(29.97, infoFallback.video!!.frameRate)

        val bothZero = """{
            "format": {"duration": "10.0"},
            "streams": [{
                "index": 0, "codec_type": "video", "codec_name": "h264",
                "width": 1280, "height": 720,
                "avg_frame_rate": "0/0",
                "r_frame_rate": "0/0"
            }]
        }"""
        val infoNull = Ffmpeg.parseProbe(2, bothZero)
        assertNull(infoNull.video!!.frameRate)

        val malformed = """{
            "format": {"duration": "10.0"},
            "streams": [{
                "index": 0, "codec_type": "video", "codec_name": "h264",
                "width": 1280, "height": 720,
                "avg_frame_rate": "invalid",
                "r_frame_rate": "24/0"
            }]
        }"""
        assertNull(Ffmpeg.parseProbe(3, malformed).video!!.frameRate)
    }

    // issue: SF-127
    @Test fun stopAllDestroysLiveStartedProcesses() {
        if (System.getProperty("os.name").lowercase().contains("win")) return
        val dir = Files.createTempDirectory("ff-lifecycle").toFile()
        try {
            val sleeper = File(dir, "sleep.sh").apply {
                writeText("#!/bin/sh\nexec sleep 60\n")
                setExecutable(true)
            }
            val ff = Ffmpeg(null, sleeper)
            val log = File(dir, "ffmpeg.log")
            val proc = assertNotNull(ff.start(emptyList(), log))
            try {
                assertTrue(proc.isAlive)
                assertTrue(ff.activeProcessCount >= 1)
                ff.stopAll()
                val exited = proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                assertTrue(exited, "stopAll() must destroy live spawned ffmpeg processes")
                assertEquals(0, ff.activeProcessCount)
            } finally {
                if (proc.isAlive) proc.destroyForcibly()
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}

