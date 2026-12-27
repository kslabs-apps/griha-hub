package com.ks.streamflix.ffmpeg

import java.io.RandomAccessFile
import java.nio.file.Path

/**
 * Reads video keyframe timestamps (seconds) straight from a file's container index so remux
 * playback does not have to scan the whole film with `ffprobe` first:
 * - Matroska / WebM: `SeekHead` -> `Info` (`TimestampScale`), `Tracks` (video track number), `Cues`.
 * - MP4 / M4V / MOV: top-level `moov` (skipping `mdat`) -> video `trak` -> `mdhd`, `elst`, `stts`, `ctts`, `stss`.
 *
 * Returns null whenever the container has no usable index, is fragmented, or is malformed, so the
 * caller falls back cleanly to `ffprobe`.
 */
object ContainerKeyframes {
    data class Index(val keyframes: List<Double>, val bytesRead: Long, val source: String)

    // Matroska / WebM element IDs.
    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val INFO = 0x1549A966L
    private const val TIMESTAMP_SCALE = 0x2AD7B1L
    private const val TRACKS = 0x1654AE6BL
    private const val TRACK_ENTRY = 0xAEL
    private const val TRACK_NUMBER = 0xD7L
    private const val TRACK_TYPE = 0x83L
    private const val CUES = 0x1C53BB6BL
    private const val CUE_POINT = 0xBBL
    private const val CUE_TIME = 0xB3L
    private const val CUE_TRACK_POSITIONS = 0xB7L
    private const val CUE_TRACK = 0xF7L
    private const val CLUSTER = 0x1F43B675L

    private const val MAX_TOP_ELEMENTS = 4096
    private const val MAX_SEEK_HEADS = 4
    private const val MAX_CUES = 200_000
    private const val MAX_INDEX_BYTES = 16L * 1024 * 1024
    private const val MAX_MOOV_BYTES = 64L * 1024 * 1024

    private val MP4_KNOWN_BOXES = setOf("ftyp", "moov", "mdat", "free", "skip", "wide", "uuid", "meta", "pdin", "styp")

    /** Returns keyframe times in seconds from the container index, or null to fall back to `ffprobe`. */
    fun read(file: Path): List<Double>? = readWithStats(file)?.keyframes

    /** Like [read], also reporting how many bytes of the file were read (header/index only). */
    fun readWithStats(file: Path): Index? = runCatching {
        RandomAccessFile(file.toFile(), "r").use { f ->
            if (f.length() < 8) return null
            val magic = f.readInt()
            f.seek(0)
            when (magic) {
                EBML.toInt() -> readMatroska(f)
                else -> readMp4(f)
            }
        }
    }.getOrNull()

    // ---- Matroska / WebM ----

    private fun readMatroska(f: RandomAccessFile): Index? {
        var bytesRead = 0L
        val length = f.length()
        if (MatroskaLayout.readId(f) != EBML) return null
        val headerSize = MatroskaLayout.readSize(f) ?: return null
        f.seek(f.filePointer + headerSize)
        if (MatroskaLayout.readId(f) != SEGMENT) return null
        val segmentSize = MatroskaLayout.readSize(f)
        val segmentStart = f.filePointer
        val segmentEnd = if (segmentSize == null) length else minOf(length, segmentStart + segmentSize)

        var timestampScale = 1_000_000L
        var infoRead = false
        var videoTrack: Long? = null
        var cuesOffset: Long? = null
        var infoOffset: Long? = null
        var tracksOffset: Long? = null
        val seekHeadsToVisit = ArrayDeque<Long>()
        val visitedSeekHeads = mutableSetOf<Long>()

        fun readSeekHead(offset: Long) {
            if (offset < segmentStart || offset >= segmentEnd || !visitedSeekHeads.add(offset)) return
            if (visitedSeekHeads.size > MAX_SEEK_HEADS) return
            f.seek(offset)
            if (MatroskaLayout.readId(f) != SEEK_HEAD) return
            val size = MatroskaLayout.readSize(f) ?: return
            if (size > MAX_INDEX_BYTES) return
            bytesRead += size + 12
            val end = minOf(segmentEnd, f.filePointer + size)
            var count = 0
            while (f.filePointer < end && count++ < MAX_TOP_ELEMENTS) {
                val id = MatroskaLayout.readId(f) ?: break
                val elSize = MatroskaLayout.readSize(f) ?: break
                val elEnd = minOf(end, f.filePointer + elSize)
                if (id == SEEK) {
                    var targetId: Long? = null
                    var targetPos: Long? = null
                    while (f.filePointer < elEnd) {
                        val subId = MatroskaLayout.readId(f) ?: break
                        val subSize = MatroskaLayout.readSize(f) ?: break
                        val subEnd = minOf(elEnd, f.filePointer + subSize)
                        when (subId) {
                            SEEK_ID -> targetId = MatroskaLayout.readUInt(f, subSize.toInt())
                            SEEK_POSITION -> targetPos = MatroskaLayout.readUInt(f, subSize.toInt())
                        }
                        f.seek(subEnd)
                    }
                    if (targetId != null && targetPos != null) {
                        val abs = segmentStart + targetPos
                        if (abs in segmentStart until segmentEnd) {
                            when (targetId) {
                                CUES -> if (cuesOffset == null) cuesOffset = abs
                                INFO -> if (infoOffset == null) infoOffset = abs
                                TRACKS -> if (tracksOffset == null) tracksOffset = abs
                                SEEK_HEAD -> if (abs !in visitedSeekHeads) seekHeadsToVisit.addLast(abs)
                            }
                        }
                    }
                }
                f.seek(elEnd)
            }
        }

        fun readInfo(offset: Long) {
            if (infoRead || offset < segmentStart || offset >= segmentEnd) return
            f.seek(offset)
            if (MatroskaLayout.readId(f) != INFO) return
            val size = MatroskaLayout.readSize(f) ?: return
            if (size > MAX_INDEX_BYTES) return
            bytesRead += size + 12
            val end = minOf(segmentEnd, f.filePointer + size)
            while (f.filePointer < end) {
                val id = MatroskaLayout.readId(f) ?: break
                val elSize = MatroskaLayout.readSize(f) ?: break
                val elEnd = minOf(end, f.filePointer + elSize)
                if (id == TIMESTAMP_SCALE) {
                    MatroskaLayout.readUInt(f, elSize.toInt())?.takeIf { it > 0 }?.let { timestampScale = it }
                }
                f.seek(elEnd)
            }
            infoRead = true
        }

        fun readTracks(offset: Long) {
            if (videoTrack != null || offset < segmentStart || offset >= segmentEnd) return
            f.seek(offset)
            if (MatroskaLayout.readId(f) != TRACKS) return
            val size = MatroskaLayout.readSize(f) ?: return
            if (size > MAX_INDEX_BYTES) return
            bytesRead += size + 12
            val end = minOf(segmentEnd, f.filePointer + size)
            var count = 0
            while (f.filePointer < end && count++ < 512) {
                val id = MatroskaLayout.readId(f) ?: break
                val elSize = MatroskaLayout.readSize(f) ?: break
                val elEnd = minOf(end, f.filePointer + elSize)
                if (id == TRACK_ENTRY) {
                    var num: Long? = null
                    var type: Long? = null
                    while (f.filePointer < elEnd) {
                        val subId = MatroskaLayout.readId(f) ?: break
                        val subSize = MatroskaLayout.readSize(f) ?: break
                        val subEnd = minOf(elEnd, f.filePointer + subSize)
                        when (subId) {
                            TRACK_NUMBER -> num = MatroskaLayout.readUInt(f, subSize.toInt())
                            TRACK_TYPE -> type = MatroskaLayout.readUInt(f, subSize.toInt())
                        }
                        f.seek(subEnd)
                    }
                    if (type == 1L && num != null && videoTrack == null) videoTrack = num
                }
                f.seek(elEnd)
            }
        }

        // Walk top-level elements before the first Cluster.
        var pos = segmentStart
        var seen = 0
        while (pos < segmentEnd && seen++ < MAX_TOP_ELEMENTS) {
            f.seek(pos)
            val id = MatroskaLayout.readId(f) ?: break
            if (id == CLUSTER) break
            val size = MatroskaLayout.readSize(f) ?: break
            bytesRead += 12
            val next = f.filePointer + size
            when (id) {
                SEEK_HEAD -> seekHeadsToVisit.addLast(pos)
                INFO -> if (infoOffset == null) infoOffset = pos
                TRACKS -> if (tracksOffset == null) tracksOffset = pos
                CUES -> if (cuesOffset == null) cuesOffset = pos
            }
            if (next <= pos || next > segmentEnd) break
            pos = next
        }

        while (seekHeadsToVisit.isNotEmpty() && visitedSeekHeads.size < MAX_SEEK_HEADS) {
            readSeekHead(seekHeadsToVisit.removeFirst())
        }
        val targetCues = cuesOffset ?: return null
        infoOffset?.let(::readInfo)
        tracksOffset?.let(::readTracks)

        f.seek(targetCues)
        if (MatroskaLayout.readId(f) != CUES) return null
        val cuesSize = MatroskaLayout.readSize(f) ?: return null
        if (cuesSize > MAX_INDEX_BYTES) return null
        bytesRead += cuesSize + 12
        val cuesEnd = minOf(segmentEnd, f.filePointer + cuesSize)
        val result = ArrayList<Double>()
        var cueCount = 0
        while (f.filePointer < cuesEnd && cueCount++ < MAX_CUES) {
            val id = MatroskaLayout.readId(f) ?: break
            val elSize = MatroskaLayout.readSize(f) ?: break
            val elEnd = minOf(cuesEnd, f.filePointer + elSize)
            if (id == CUE_POINT) {
                var time: Long? = null
                var hasTrackInfo = false
                var matchesVideo = false
                while (f.filePointer < elEnd) {
                    val subId = MatroskaLayout.readId(f) ?: break
                    val subSize = MatroskaLayout.readSize(f) ?: break
                    val subEnd = minOf(elEnd, f.filePointer + subSize)
                    when (subId) {
                        CUE_TIME -> time = MatroskaLayout.readUInt(f, subSize.toInt())
                        CUE_TRACK_POSITIONS -> {
                            hasTrackInfo = true
                            while (f.filePointer < subEnd) {
                                val tpId = MatroskaLayout.readId(f) ?: break
                                val tpSize = MatroskaLayout.readSize(f) ?: break
                                val tpEnd = minOf(subEnd, f.filePointer + tpSize)
                                if (tpId == CUE_TRACK) {
                                    val t = MatroskaLayout.readUInt(f, tpSize.toInt())
                                    if (videoTrack == null || t == videoTrack) matchesVideo = true
                                }
                                f.seek(tpEnd)
                            }
                        }
                    }
                    f.seek(subEnd)
                }
                if (time != null && (videoTrack == null || !hasTrackInfo || matchesVideo)) {
                    result += (time * timestampScale) / 1_000_000_000.0
                }
            }
            f.seek(elEnd)
        }
        val sorted = result.sorted().distinct()
        return if (sorted.isEmpty()) null else Index(sorted, bytesRead, "mkv-cues")
    }

    // ---- MP4 / M4V / MOV ----

    private fun readMp4(f: RandomAccessFile): Index? {
        val length = f.length()
        var pos = 0L
        var bytesRead = 0L
        var boxCount = 0
        var moovStart = -1L
        var moovEnd = -1L
        while (pos + 8 <= length && boxCount++ < 512) {
            f.seek(pos)
            val rawSize = f.readInt().toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            if (f.read(typeBytes) != 4) return null
            bytesRead += 8
            val type = String(typeBytes, Charsets.ISO_8859_1)
            if (boxCount == 1 && type !in MP4_KNOWN_BOXES) return null
            val headerLen: Long
            val boxSize: Long
            when (rawSize) {
                0L -> { headerLen = 8; boxSize = length - pos }
                1L -> {
                    if (pos + 16 > length) return null
                    boxSize = f.readLong()
                    headerLen = 16
                    bytesRead += 8
                }
                else -> { headerLen = 8; boxSize = rawSize }
            }
            if (boxSize < headerLen || pos + boxSize > length) return null
            if (type == "moov") {
                if (boxSize > MAX_MOOV_BYTES) return null
                moovStart = pos + headerLen
                moovEnd = pos + boxSize
                break
            }
            pos += boxSize
        }
        if (moovStart < 0) return null
        val moovLen = (moovEnd - moovStart).toInt()
        val moov = ByteArray(moovLen)
        f.seek(moovStart)
        f.readFully(moov)
        bytesRead += moovLen

        // Fragmented MP4 has sample tables in moof boxes: let ffprobe handle it.
        if (findBox(moov, 0, moovLen, "mvex") != null) return null
        var movieTimescale = 0L
        findBox(moov, 0, moovLen, "mvhd")?.let { (s, e) ->
            movieTimescale = parseMvhdTimescale(moov, s, e)
        }

        var cursor = 0
        while (cursor + 8 <= moovLen) {
            val box = nextBox(moov, cursor, moovLen) ?: break
            if (box.type == "trak") {
                parseVideoTrackKeyframes(moov, box.dataStart, box.end, movieTimescale)?.let { kfs ->
                    return Index(kfs, bytesRead, "mp4-stss")
                }
            }
            cursor = box.end
        }
        return null
    }

    private data class Box(val type: String, val dataStart: Int, val end: Int)

    private fun nextBox(buf: ByteArray, offset: Int, limit: Int): Box? {
        if (offset + 8 > limit) return null
        val rawSize = readU32(buf, offset)
        val type = String(buf, offset + 4, 4, Charsets.ISO_8859_1)
        val header: Int
        val size: Long
        when (rawSize) {
            0L -> { header = 8; size = (limit - offset).toLong() }
            1L -> {
                if (offset + 16 > limit) return null
                size = readU64(buf, offset + 8)
                header = 16
            }
            else -> { header = 8; size = rawSize }
        }
        if (size < header || offset + size > limit) return null
        return Box(type, offset + header, (offset + size).toInt())
    }

    private fun findBox(buf: ByteArray, start: Int, end: Int, wanted: String): Pair<Int, Int>? {
        var cursor = start
        while (cursor + 8 <= end) {
            val box = nextBox(buf, cursor, end) ?: break
            if (box.type == wanted) return box.dataStart to box.end
            cursor = box.end
        }
        return null
    }

    private fun parseMvhdTimescale(buf: ByteArray, start: Int, end: Int): Long {
        if (start + 20 > end) return 0L
        val version = buf[start].toInt() and 0xFF
        val off = if (version == 1) start + 20 else start + 12
        return if (off + 4 <= end) readU32(buf, off) else 0L
    }

    private fun parseVideoTrackKeyframes(buf: ByteArray, start: Int, end: Int, movieTimescale: Long): List<Double>? {
        val mdia = findBox(buf, start, end, "mdia") ?: return null
        val hdlr = findBox(buf, mdia.first, mdia.second, "hdlr") ?: return null
        if (hdlr.first + 12 > hdlr.second) return null
        val handlerType = String(buf, hdlr.first + 8, 4, Charsets.ISO_8859_1)
        if (handlerType != "vide") return null

        val mdhd = findBox(buf, mdia.first, mdia.second, "mdhd") ?: return null
        val timescale = parseMvhdTimescale(buf, mdhd.first, mdhd.second)
        if (timescale <= 0) return null

        val minf = findBox(buf, mdia.first, mdia.second, "minf") ?: return null
        val stbl = findBox(buf, minf.first, minf.second, "stbl") ?: return null
        val stts = findBox(buf, stbl.first, stbl.second, "stts") ?: return null
        val stss = findBox(buf, stbl.first, stbl.second, "stss") ?: return null
        val ctts = findBox(buf, stbl.first, stbl.second, "ctts")

        // Edit list aligns media timestamps with movie presentation time (leading empty delay minus first media_time).
        val editShift = parseEditListShift(buf, start, end, movieTimescale, timescale) ?: return null

        val stssSamples = parseStss(buf, stss.first, stss.second) ?: return null
        if (stssSamples.isEmpty()) return null
        val sttsRuns = parseStts(buf, stts.first, stts.second) ?: return null
        val cttsRuns = ctts?.let { parseCtts(buf, it.first, it.second) }

        val keyframes = ArrayList<Double>(stssSamples.size)
        var syncIdx = 0
        var targetSample = stssSamples[0]
        var sampleIndex = 1L // 1-based sample number
        var dtsTicks = 0L

        var cttsRunIdx = 0
        var cttsRemaining = cttsRuns?.firstOrNull()?.first ?: 0L
        var cttsOffset = cttsRuns?.firstOrNull()?.second ?: 0L

        fun advanceCtts(steps: Long) {
            if (cttsRuns == null) return
            var left = steps
            while (left > 0 && cttsRunIdx < cttsRuns.size) {
                if (left < cttsRemaining) {
                    cttsRemaining -= left
                    return
                }
                left -= cttsRemaining
                cttsRunIdx++
                if (cttsRunIdx < cttsRuns.size) {
                    cttsRemaining = cttsRuns[cttsRunIdx].first
                    cttsOffset = cttsRuns[cttsRunIdx].second
                } else {
                    cttsRemaining = 0L
                    cttsOffset = 0L
                }
            }
        }

        for ((count, delta) in sttsRuns) {
            val runEnd = sampleIndex + count
            while (targetSample < runEnd) {
                val skip = targetSample - sampleIndex
                if (skip > 0) {
                    dtsTicks += skip * delta
                    advanceCtts(skip)
                    sampleIndex = targetSample
                }
                val ptsSeconds = ((dtsTicks + cttsOffset).toDouble() / timescale) - editShift
                keyframes += ptsSeconds
                syncIdx++
                if (syncIdx >= stssSamples.size) return keyframes.sorted().distinct()
                targetSample = stssSamples[syncIdx]
            }
            val remaining = runEnd - sampleIndex
            if (remaining > 0) {
                dtsTicks += remaining * delta
                advanceCtts(remaining)
                sampleIndex = runEnd
            }
        }
        return if (keyframes.isEmpty()) null else keyframes.sorted().distinct()
    }

    /**
     * Returns the shift to subtract from track timestamps (`media_time / trackTimescale - leadingEmptySeconds`),
     * `0.0` when there is no edit list, or `null` to fall back to `ffprobe` for any unsupported layout
     * (multiple real entries, empty entry after real, rate != 1.0, only empty entries, bad timescale, or truncation).
     */
    private fun parseEditListShift(
        buf: ByteArray,
        trakStart: Int,
        trakEnd: Int,
        movieTimescale: Long,
        trackTimescale: Long,
    ): Double? {
        val edts = findBox(buf, trakStart, trakEnd, "edts") ?: return 0.0
        val elst = findBox(buf, edts.first, edts.second, "elst") ?: return 0.0
        val es = elst.first
        val ee = elst.second
        if (es + 8 > ee) return null
        val version = buf[es].toInt() and 0xFF
        val entrySize = when (version) {
            0 -> 12
            1 -> 20
            else -> return null
        }
        val count = readU32(buf, es + 4)
        if (count == 0L) return 0.0
        if (count > MAX_CUES || es + 8L + count * entrySize > ee) return null

        var leadingEmptySeconds = 0.0
        var seenReal = false
        var realMediaTime = 0L
        var off = es + 8
        for (i in 0 until count.toInt()) {
            val duration: Long
            val mediaTime: Long
            val rate: Int
            if (version == 0) {
                duration = readU32(buf, off)
                mediaTime = readS32(buf, off + 4).toLong()
                rate = readS32(buf, off + 8)
            } else {
                duration = readU64(buf, off)
                if (duration < 0L) return null
                mediaTime = readS64(buf, off + 8)
                rate = readS32(buf, off + 16)
            }
            when {
                mediaTime == -1L -> {
                    if (seenReal || movieTimescale <= 0L) return null
                    leadingEmptySeconds += duration.toDouble() / movieTimescale
                }
                mediaTime >= 0L -> {
                    if (seenReal || rate != 0x00010000) return null
                    seenReal = true
                    realMediaTime = mediaTime
                }
                else -> return null
            }
            off += entrySize
        }
        if (!seenReal || trackTimescale <= 0L) return null
        return (realMediaTime.toDouble() / trackTimescale) - leadingEmptySeconds
    }

    private fun parseStss(buf: ByteArray, start: Int, end: Int): LongArray? {
        if (start + 8 > end) return null
        val count = readU32(buf, start + 4)
        if (count > MAX_CUES || start + 8 + count * 4 > end) return null
        return LongArray(count.toInt()) { i -> readU32(buf, start + 8 + i * 4) }.also { it.sort() }
    }

    private fun parseStts(buf: ByteArray, start: Int, end: Int): List<Pair<Long, Long>>? {
        if (start + 8 > end) return null
        val count = readU32(buf, start + 4)
        if (count > MAX_CUES || start + 8 + count * 8 > end) return null
        return List(count.toInt()) { i ->
            val off = start + 8 + i * 8
            readU32(buf, off) to readU32(buf, off + 4)
        }
    }

    private fun parseCtts(buf: ByteArray, start: Int, end: Int): List<Pair<Long, Long>>? {
        if (start + 8 > end) return null
        val version = buf[start].toInt() and 0xFF
        val count = readU32(buf, start + 4)
        if (count > MAX_CUES || start + 8 + count * 8 > end) return null
        return List(count.toInt()) { i ->
            val off = start + 8 + i * 8
            val sampleCount = readU32(buf, off)
            val sampleOffset = if (version == 1) readS32(buf, off + 4).toLong() else readU32(buf, off + 4)
            sampleCount to sampleOffset
        }
    }

    private fun readS32(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)

    private fun readU32(buf: ByteArray, off: Int): Long = readS32(buf, off).toLong() and 0xFFFFFFFFL

    private fun readS64(buf: ByteArray, off: Int): Long =
        ((readU32(buf, off)) shl 32) or readU32(buf, off + 4)

    private fun readU64(buf: ByteArray, off: Int): Long = readS64(buf, off)
}
