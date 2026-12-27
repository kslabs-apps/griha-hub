package com.ks.streamflix.ffmpeg

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerKeyframesTest {
    private data class EditEntry(val duration: Long, val mediaTime: Long, val rate: Int = 0x00010000)

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        val dos = DataOutputStream(out)
        dos.writeInt(8 + payload.size)
        dos.write(type.toByteArray(Charsets.ISO_8859_1))
        dos.write(payload)
        return out.toByteArray()
    }

    private fun elstBox(entries: List<EditEntry>): ByteArray {
        val out = ByteArrayOutputStream()
        val dos = DataOutputStream(out)
        dos.writeInt(0) // version 0, flags 0
        dos.writeInt(entries.size)
        for (e in entries) {
            dos.writeInt(e.duration.toInt())
            dos.writeInt(e.mediaTime.toInt())
            dos.writeInt(e.rate)
        }
        return mp4Box("elst", out.toByteArray())
    }

    private fun syntheticMp4WithElst(
        movieTimescale: Int,
        trackTimescale: Int,
        entries: List<EditEntry>?,
        sampleCount: Int = 90,
        sampleDelta: Int = 100,
        syncSamples: List<Int> = listOf(1, 31, 61),
    ): ByteArray {
        fun u32(v: Int) = ByteArrayOutputStream().apply { DataOutputStream(this).writeInt(v) }.toByteArray()
        fun fullBox(type: String, body: ByteArray) = mp4Box(type, ByteArray(4) + body)
        val ftyp = mp4Box("ftyp", "isom".toByteArray() + u32(0) + "isom".toByteArray())
        val mvhd = fullBox("mvhd", ByteArray(8) + u32(movieTimescale) + u32(sampleCount * sampleDelta))
        val mdhd = fullBox("mdhd", ByteArray(8) + u32(trackTimescale) + u32(sampleCount * sampleDelta))
        val hdlr = fullBox("hdlr", ByteArray(4) + "vide".toByteArray() + ByteArray(12))
        val stts = fullBox("stts", u32(1) + u32(sampleCount) + u32(sampleDelta))
        val stssBody = ByteArrayOutputStream().apply {
            val d = DataOutputStream(this)
            d.writeInt(syncSamples.size)
            syncSamples.forEach(d::writeInt)
        }.toByteArray()
        val stss = fullBox("stss", stssBody)
        val stbl = mp4Box("stbl", stts + stss)
        val minf = mp4Box("minf", stbl)
        val mdia = mp4Box("mdia", mdhd + hdlr + minf)
        val edts = entries?.let { mp4Box("edts", elstBox(it)) } ?: ByteArray(0)
        val trak = mp4Box("trak", edts + mdia)
        val moov = mp4Box("moov", mvhd + trak)
        val mdat = mp4Box("mdat", ByteArray(16))
        return ftyp + moov + mdat
    }

    /** Replaces the video track's `elst` box inside a real FFmpeg-generated MP4 (keeping `mdat` untouched). */
    private fun rewriteVideoElst(input: File, output: File, entries: List<EditEntry>): Int {
        val bytes = input.readBytes()
        fun u32(off: Int) = ((bytes[off].toInt() and 0xFF) shl 24) or ((bytes[off + 1].toInt() and 0xFF) shl 16) or
            ((bytes[off + 2].toInt() and 0xFF) shl 8) or (bytes[off + 3].toInt() and 0xFF)
        fun type(off: Int) = String(bytes, off + 4, 4, Charsets.ISO_8859_1)
        fun findChild(start: Int, end: Int, name: String): Pair<Int, Int>? {
            var p = start
            while (p + 8 <= end) {
                val sz = u32(p)
                if (sz < 8 || p + sz > end) return null
                if (type(p) == name) return p to (p + sz)
                p += sz
            }
            return null
        }
        val moov = findChild(0, bytes.size, "moov") ?: error("no moov")
        val mvhd = findChild(moov.first + 8, moov.second, "mvhd") ?: error("no mvhd")
        val mvhdVer = bytes[mvhd.first + 8].toInt() and 0xFF
        val movieTimescale = u32(mvhd.first + 8 + if (mvhdVer == 1) 20 else 12)
        // Only works cleanly on faststart MP4 with moov before mdat (we pass +faststart when creating input).
        val mdat = findChild(0, bytes.size, "mdat") ?: error("no mdat")
        check(moov.first < mdat.first) { "input must have moov before mdat" }

        // Rewrite moov with updated video trak elst, adjusting stco/co64 offsets inside moov by sizeDelta.
        var p = moov.first + 8
        val newMoovChildren = ByteArrayOutputStream()
        var videoTrakEdtsDelta = 0
        while (p + 8 <= moov.second) {
            val sz = u32(p)
            val t = type(p)
            if (t == "trak") {
                val mdia = findChild(p + 8, p + sz, "mdia")
                val hdlr = mdia?.let { findChild(it.first + 8, it.second, "hdlr") }
                val isVideo = hdlr != null && String(bytes, hdlr.first + 16, 4, Charsets.ISO_8859_1) == "vide"
                if (isVideo) {
                    val newEdts = mp4Box("edts", elstBox(entries))
                    val oldEdts = findChild(p + 8, p + sz, "edts")
                    val trakChildren = ByteArrayOutputStream()
                    var tp = p + 8
                    var inserted = false
                    while (tp + 8 <= p + sz) {
                        val tsz = u32(tp)
                        val tt = type(tp)
                        if (tt == "edts") {
                            trakChildren.write(newEdts)
                            inserted = true
                        } else {
                            if (!inserted && tt == "mdia") {
                                trakChildren.write(newEdts)
                                inserted = true
                            }
                            trakChildren.write(bytes, tp, tsz)
                        }
                        tp += tsz
                    }
                    videoTrakEdtsDelta = newEdts.size - (oldEdts?.let { it.second - it.first } ?: 0)
                    newMoovChildren.write(mp4Box("trak", trakChildren.toByteArray()))
                    p += sz
                    continue
                }
            }
            newMoovChildren.write(bytes, p, sz)
            p += sz
        }
        val newMoov = mp4Box("moov", newMoovChildren.toByteArray())
        // Shift stco/co64 chunk offsets in newMoov by videoTrakEdtsDelta so mdat pointers remain valid.
        fun shiftOffsets(start: Int, end: Int) {
            var q = start
            while (q + 8 <= end) {
                val sz = ((newMoov[q].toInt() and 0xFF) shl 24) or ((newMoov[q + 1].toInt() and 0xFF) shl 16) or
                    ((newMoov[q + 2].toInt() and 0xFF) shl 8) or (newMoov[q + 3].toInt() and 0xFF)
                val t = String(newMoov, q + 4, 4, Charsets.ISO_8859_1)
                if (t in setOf("trak", "mdia", "minf", "stbl")) {
                    shiftOffsets(q + 8, q + sz)
                } else if (t == "stco") {
                    val count = ((newMoov[q + 12].toInt() and 0xFF) shl 24) or ((newMoov[q + 13].toInt() and 0xFF) shl 16) or
                        ((newMoov[q + 14].toInt() and 0xFF) shl 8) or (newMoov[q + 15].toInt() and 0xFF)
                    for (i in 0 until count) {
                        val o = q + 16 + i * 4
                        val v = (((newMoov[o].toInt() and 0xFF) shl 24) or ((newMoov[o + 1].toInt() and 0xFF) shl 16) or
                            ((newMoov[o + 2].toInt() and 0xFF) shl 8) or (newMoov[o + 3].toInt() and 0xFF)) + videoTrakEdtsDelta
                        newMoov[o] = (v ushr 24).toByte()
                        newMoov[o + 1] = (v ushr 16).toByte()
                        newMoov[o + 2] = (v ushr 8).toByte()
                        newMoov[o + 3] = v.toByte()
                    }
                }
                q += sz
            }
        }
        shiftOffsets(8, newMoov.size)
        val out = ByteArrayOutputStream()
        out.write(bytes, 0, moov.first)
        out.write(newMoov)
        out.write(bytes, moov.second, bytes.size - moov.second)
        output.writeBytes(out.toByteArray())
        return movieTimescale
    }
    private fun ffprobeKeyframes(ff: Ffmpeg, file: File): List<Double> {
        val out = Ffmpeg.run(
            listOf(ff.ffprobe!!.path, "-v", "error", "-select_streams", "v:0", "-show_entries", "packet=pts_time,flags", "-of", "csv=p=0", file.path),
            timeoutSeconds = 60,
        )!!
        return out.lineSequence().mapNotNull { line ->
            val parts = line.split(',')
            if (parts.size >= 2 && parts[1].startsWith("K")) parts[0].toDoubleOrNull() else null
        }.sorted().toList()
    }

    @Test fun readsMkvCuesAndMp4StssMatchingFfprobeWithoutReadingWholeFile() {
        val ff = Ffmpeg.locate()
        if (ff.ffmpeg == null || ff.ffprobe == null) return
        val dir = Files.createTempDirectory("sf-kf-index")
        try {
            val mkv = dir.resolve("film.mkv")
            val mp4Fast = dir.resolve("film-fast.mp4")
            val mp4End = dir.resolve("film-end.mp4")
            runBlocking {
                ff.ffmpegOutput(listOf("-f", "lavfi", "-i", "testsrc2=size=320x240:rate=30", "-f", "lavfi", "-i", "sine=f=440",
                    "-t", "12", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "60", "-bf", "2", "-c:a", "aac", "-shortest", "-y", mkv.toString()))
                ff.ffmpegOutput(listOf("-i", mkv.toString(), "-c", "copy", "-movflags", "+faststart", "-y", mp4Fast.toString()))
                ff.ffmpegOutput(listOf("-i", mkv.toString(), "-c", "copy", "-y", mp4End.toString()))
            }
            for (path in listOf(mkv, mp4Fast, mp4End)) {
                val expected = ffprobeKeyframes(ff, path.toFile())
                val actual = ContainerKeyframes.readWithStats(path)
                assertNotNull(actual, "expected container index for ${path.fileName}")
                assertEquals(expected.size, actual.keyframes.size, "${path.fileName}: count mismatch expected=$expected actual=${actual.keyframes}")
                expected.zip(actual.keyframes).forEach { (e, a) ->
                    assertTrue(abs(e - a) < 0.05, "${path.fileName}: keyframe mismatch expected=$e actual=$a")
                }
                val fileSize = Files.size(path)
                assertTrue(actual.bytesRead < fileSize / 2, "${path.fileName}: read ${actual.bytesRead} of $fileSize bytes")
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun cachesKeyframesOnDiskAndInvalidatesOnMtimeChange() {
        val ff = Ffmpeg.locate()
        if (ff.ffmpeg == null || ff.ffprobe == null) return
        val dir = Files.createTempDirectory("sf-kf-cache")
        try {
            val cacheDir = dir.resolve("cache")
            // Fragmented MP4 has no stss in moov, so it exercises the ffprobe fallback + cache path.
            val fragMp4 = dir.resolve("frag.mp4")
            runBlocking {
                ff.ffmpegOutput(listOf("-f", "lavfi", "-i", "testsrc2=size=160x90:rate=25", "-t", "6",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "50",
                    "-movflags", "frag_keyframe+empty_moov+default_base_moof", "-y", fragMp4.toString()))
            }
            assertNull(ContainerKeyframes.read(fragMp4), "fragmented MP4 must fall back to ffprobe")
            val first = runBlocking { ff.keyframes(fragMp4, cacheDir) }
            assertNotNull(first)
            assertTrue(first.isNotEmpty())

            // A fresh Ffmpeg with NO ffprobe binary still returns cached keyframes from disk.
            val noProbe = Ffmpeg(ffprobe = null, ffmpeg = null)
            val cached = runBlocking { noProbe.keyframes(fragMp4, cacheDir) }
            assertEquals(first, cached)

            // Changing mtime invalidates the cache entry.
            Files.setLastModifiedTime(fragMp4, FileTime.fromMillis(Files.getLastModifiedTime(fragMp4).toMillis() + 5_000))
            assertNull(runBlocking { noProbe.keyframes(fragMp4, cacheDir) })
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun returnsNullForNonMediaOrTinyFiles() {
        val dir = Files.createTempDirectory("sf-kf-bad")
        try {
            val bad = dir.resolve("bad.mkv").also { Files.write(it, "not a media file at all".toByteArray()) }
            val tiny = dir.resolve("tiny.mp4").also { Files.write(it, byteArrayOf(1, 2, 3)) }
            assertNull(ContainerKeyframes.read(bad))
            assertNull(ContainerKeyframes.read(tiny))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun mp4EditListLeadingEmptyDelayMatchesFfprobe() {
        val ff = Ffmpeg.locate()
        if (ff.ffmpeg == null || ff.ffprobe == null) return
        val dir = Files.createTempDirectory("sf-kf-elst")
        try {
            val base = dir.resolve("base.mp4").toFile()
            runBlocking {
                // No B-frames so media_time = 0 and keyframes are cleanly at 0, 2, 4, 6, 8, 10 s.
                ff.ffmpegOutput(listOf("-f", "lavfi", "-i", "testsrc2=size=320x240:rate=24", "-f", "lavfi", "-i", "sine=f=440",
                    "-t", "12", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "48", "-bf", "0",
                    "-c:a", "aac", "-shortest", "-movflags", "+faststart", "-y", base.path))
            }
            // Case 1: 1-frame leading empty edit at 24 fps (~0.0417 s on whatever movie clock FFmpeg chose).
            val oneFrame = dir.resolve("one-frame-delay.mp4").toFile()
            val movieClock = movieClockProbe(base)
            val oneFrameUnits = kotlin.math.round(movieClock / 24.0).toLong()
            val realOneFrameDelay = oneFrameUnits.toDouble() / movieClock
            rewriteVideoElst(base, oneFrame, listOf(EditEntry(duration = oneFrameUnits, mediaTime = -1), EditEntry(duration = 12L * movieClock, mediaTime = 0)))
            val expectedOneFrame = ffprobeKeyframes(ff, oneFrame)
            val actualOneFrame = ContainerKeyframes.read(oneFrame.toPath())
            assertNotNull(actualOneFrame, "one-frame leading empty edit must be supported")
            assertEquals(expectedOneFrame.size, actualOneFrame.size)
            assertTrue(abs(actualOneFrame.first() - realOneFrameDelay) < 0.001, "expected delay around ${"%.4f".format(realOneFrameDelay)} s, got ${actualOneFrame.first()}")
            expectedOneFrame.zip(actualOneFrame).forEach { (e, a) ->
                assertTrue(abs(e - a) < 0.005, "1-frame delay mismatch: ffprobe=$e index=$a")
            }

            // Case 2: 1.0 s leading empty edit (movieClock units).
            val oneSec = dir.resolve("one-sec-delay.mp4").toFile()
            rewriteVideoElst(base, oneSec, listOf(EditEntry(duration = movieClock.toLong(), mediaTime = -1), EditEntry(duration = 12L * movieClock, mediaTime = 0)))
            val expectedOneSec = ffprobeKeyframes(ff, oneSec)
            val actualOneSec = ContainerKeyframes.read(oneSec.toPath())
            assertNotNull(actualOneSec, "1.0 s leading empty edit must be supported")
            assertEquals(expectedOneSec.size, actualOneSec.size)
            assertTrue(abs(actualOneSec.first() - 1.0) < 0.005, "expected first keyframe at 1.0 s, got ${actualOneSec.first()}")
            expectedOneSec.zip(actualOneSec).forEach { (e, a) ->
                assertTrue(abs(e - a) < 0.005, "1.0 s delay mismatch: ffprobe=$e index=$a")
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    private fun movieClockProbe(file: File): Int {
        val bytes = file.readBytes()
        fun u32(off: Int) = ((bytes[off].toInt() and 0xFF) shl 24) or ((bytes[off + 1].toInt() and 0xFF) shl 16) or
            ((bytes[off + 2].toInt() and 0xFF) shl 8) or (bytes[off + 3].toInt() and 0xFF)
        var p = 0
        while (p + 8 <= bytes.size) {
            val sz = u32(p)
            if (String(bytes, p + 4, 4, Charsets.ISO_8859_1) == "moov") {
                var q = p + 8
                while (q + 8 <= p + sz) {
                    val csz = u32(q)
                    if (String(bytes, q + 4, 4, Charsets.ISO_8859_1) == "mvhd") {
                        val ver = bytes[q + 8].toInt() and 0xFF
                        return u32(q + 8 + if (ver == 1) 20 else 12)
                    }
                    q += csz
                }
            }
            p += sz
        }
        error("no mvhd")
    }

    @Test fun mp4EditListHandlesExact125At3000AndRejectsUnsupportedLayouts() {
        val dir = Files.createTempDirectory("sf-kf-elst-unit")
        try {
            // Exact 125 units on a 3000 Hz movie clock (125/3000 = 0.0416667 s, 1 frame at 24 fps).
            val oneFrame = dir.resolve("one-frame-3000.mp4")
            Files.write(oneFrame, syntheticMp4WithElst(
                movieTimescale = 3000, trackTimescale = 3000,
                entries = listOf(EditEntry(duration = 125, mediaTime = -1), EditEntry(duration = 9000, mediaTime = 0)),
            ))
            val kfs = ContainerKeyframes.read(oneFrame)
            assertNotNull(kfs)
            assertEquals(3, kfs.size)
            assertTrue(abs(kfs[0] - 125.0 / 3000.0) < 1e-6, "got ${kfs[0]}")
            assertTrue(abs(kfs[1] - (1.0 + 125.0 / 3000.0)) < 1e-6, "got ${kfs[1]}")
            assertTrue(abs(kfs[2] - (2.0 + 125.0 / 3000.0)) < 1e-6, "got ${kfs[2]}")

            // Leading empty + non-zero media_time: 1.0 s empty minus 0.1 s media_time = +0.9 s shift.
            val combined = dir.resolve("combined.mp4")
            Files.write(combined, syntheticMp4WithElst(
                movieTimescale = 1000, trackTimescale = 3000,
                entries = listOf(EditEntry(duration = 1000, mediaTime = -1), EditEntry(duration = 3000, mediaTime = 300)),
            ))
            val combinedKfs = ContainerKeyframes.read(combined)
            assertNotNull(combinedKfs)
            assertTrue(abs(combinedKfs[0] - 0.9) < 1e-6, "got ${combinedKfs[0]}")

            // Unsupported layouts must return null so Ffmpeg falls back to ffprobe.
            val unsupported = listOf(
                "two-real" to listOf(EditEntry(1000, 0), EditEntry(1000, 1000)),
                "empty-after-real" to listOf(EditEntry(1000, 0), EditEntry(500, -1)),
                "rate-not-one" to listOf(EditEntry(1000, 0, rate = 0x00020000)),
                "only-empty" to listOf(EditEntry(1000, -1)),
                "bad-media-time" to listOf(EditEntry(1000, -2)),
            )
            for ((name, entries) in unsupported) {
                val f = dir.resolve("$name.mp4")
                Files.write(f, syntheticMp4WithElst(1000, 3000, entries))
                assertNull(ContainerKeyframes.read(f), "$name must fall back to ffprobe")
            }
            val zeroMovieClock = dir.resolve("zero-movie-clock.mp4")
            Files.write(zeroMovieClock, syntheticMp4WithElst(0, 3000, listOf(EditEntry(125, -1), EditEntry(9000, 0))))
            assertNull(ContainerKeyframes.read(zeroMovieClock), "zero movieTimescale must fall back to ffprobe")
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun measuresSyntheticLargeSampleIfPresent() {
        val base = File(System.getProperty("user.home"), "aiDevTest/griha-b/p6")
        val ff = Ffmpeg.locate()
        if (!base.isDirectory || ff.ffprobe == null) return
        for (name in listOf("sample.mkv", "sample.mp4")) {
            val file = File(base, name)
            if (!file.isFile) continue
            val size = file.length()
            val t0 = System.nanoTime()
            val idx = ContainerKeyframes.readWithStats(file.toPath())
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            assertNotNull(idx, "expected index for $name")
            assertEquals(90, idx.keyframes.size, "$name keyframe count")
            val pct = (idx.bytesRead.toDouble() / size) * 100.0
            println("AFTER index $name (${idx.source}): size=${"%.1f".format(size / 1e6)} MB bytesRead=${idx.bytesRead} (${"%.4f".format(pct)}%) time=${"%.2f".format(ms)} ms keyframes=${idx.keyframes.size} first5=${idx.keyframes.take(5)} last3=${idx.keyframes.takeLast(3)}")
        }
    }
}
