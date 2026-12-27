package com.ks.streamflix.ffmpeg

import kotlinx.coroutines.runBlocking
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
