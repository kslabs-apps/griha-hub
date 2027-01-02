package com.ks.streamflix.plugins.transcode

import com.ks.streamflix.api.DeviceProfile
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.PlayMethod
import com.ks.streamflix.ffmpeg.Ffmpeg

/** How to play an item on a client, and what FFmpeg has to do for it. */
data class Plan(
    val method: PlayMethod,
    val copyVideo: Boolean,
    val copyAudio: Boolean,
    /** The audio stream to use (ffprobe index), or null when there is none. */
    val audioIndex: Int?,
    /** A smaller height to scale to, or null to keep the size. */
    val scaleToHeight: Int?,
    val videoBitrate: Long,
    val burnSubtitleIndex: Int?,
    val reasons: List<String>,
    /** The file has no picture to play (a song; a cover picture inside is not one): nothing of video goes out. */
    val audioOnly: Boolean = false,
    /** Second automatic fallback: force broadly compatible H.264 Main profile (at most 720p). */
    val safeProfile: Boolean = false,
)

object Decision {
    /** Video codecs that can be copied into fMP4 HLS segments. */
    private val hlsVideo = setOf("h264", "hevc", "av1", "vp9")
    /** Audio codecs that can be copied into fMP4 HLS segments. */
    private val hlsAudio = setOf("aac", "mp3", "ac3", "eac3", "opus", "flac")

    /** A sensible H.264 bitrate for a height, capped by the client's maximum. */
    fun bitrateFor(height: Int, max: Long): Long = minOf(
        max,
        when {
            height > 1440 -> 20_000_000L
            height > 1080 -> 12_000_000L
            height > 720 -> 8_000_000L
            height > 480 -> 4_000_000L
            else -> 2_000_000L
        },
    )

    /**
     * Direct play when the client plays the file as it is; remux (copy the streams into HLS) when it
     * plays the codecs but not the container; transcode (H.264/AAC) otherwise, or to burn in
     * picture subtitles. A Matroska file whose track list comes after its media is remuxed for a
     * client that cannot play that (Media3). Audio that the client cannot play is turned into AAC in either case.
     */
    fun plan(info: MediaInfo, container: String, profile: DeviceProfile, burnSubtitleIndex: Int? = null, convert: Boolean = false, audioStreamIndex: Int? = null, safe720p: Boolean = false): Plan {
        val reasons = mutableListOf<String>()
        val video = info.video
        // The viewer's choice where the file has it, else the file's default.
        val audio = info.audio.firstOrNull { it.index == audioStreamIndex } ?: info.audio.firstOrNull { it.default } ?: info.audio.firstOrNull()
        val videoCodecOk = video == null || video.codec in profile.videoCodecs
        val heightOk = video == null || video.height <= profile.maxHeight
        val bitrateOk = info.bitrate == null || info.bitrate!! <= profile.maxBitrate
        val audioOk = audio == null || audio.codec in profile.audioCodecs
        val containerOk = container.lowercase() in profile.containers
        val burn = burnSubtitleIndex?.takeIf { idx -> info.subtitles.any { it.index == idx && it.codec in Ffmpeg.IMAGE_SUBTITLES } }
        if (!containerOk) reasons += "container"
        // The container is fine but the player cannot find the tracks (SF-075): the copied streams in HLS play.
        if (containerOk && info.tracksAfterClusters && !profile.lateMatroskaTracks) reasons += "layout"
        if (!videoCodecOk) reasons += "video"
        if (!heightOk) reasons += "height"
        if (!bitrateOk) reasons += "bitrate"
        if (!audioOk) reasons += "audio"
        if (burn != null) reasons += "subtitles"
        if (convert) reasons += "failed"
        val height = video?.height ?: 0
        val audioOnly = video == null && audio != null
        if (safe720p) {
            reasons += "safe720p"
            val targetHeight = minOf(height.takeIf { it > 0 } ?: 720, 720)
            val bitrate = bitrateFor(720, profile.maxBitrate)
            return Plan(PlayMethod.TRANSCODE, false, false, audio?.index, targetHeight, bitrate, burn, reasons, audioOnly, safeProfile = true)
        }
        val targetHeight = if (heightOk) null else profile.maxHeight
        val bitrate = bitrateFor(targetHeight ?: height, profile.maxBitrate)
        // After a failure nothing is copied: the picture or the sound may be what failed.
        val copyAudio = audioOk && !convert && (audio == null || audio.codec in hlsAudio)
        return when {
            reasons.isEmpty() -> Plan(PlayMethod.DIRECT, true, true, audio?.index, null, 0, null, reasons)
            !convert && burn == null && videoCodecOk && heightOk && bitrateOk && (video == null || video.codec in hlsVideo) ->
                Plan(PlayMethod.REMUX, true, copyAudio, audio?.index, null, 0, null, reasons, audioOnly)
            else -> Plan(PlayMethod.TRANSCODE, false, copyAudio, audio?.index, targetHeight, bitrate, burn, reasons, audioOnly)
        }
    }

    /** HLS segment length (s). A transcode puts a keyframe at every multiple of it. */
    const val SEGMENT = 4.0

    /** Input pacing after the opening burst so FFmpeg does not convert far ahead of the viewer. */
    const val READ_RATE = 2.0

    /** Opening window (s) read at full speed so playback and seeks start without waiting. */
    const val INITIAL_BURST_SECONDS = 20.0

    /** Minimum gap (s) between distinct keyframe-aligned remux segments. */
    private const val MIN_KEYFRAME_GAP = 0.001

    /**
     * Segment start times (s) for an item of [duration] s. A transcode cuts every [SEGMENT] s; a
     * remux with known [keyframes] cuts at every distinct keyframe (matching `-hls_time 0.001`) so
     * FFmpeg and this playlist stay aligned 1:1 both from the start and after any seek (SF-116).
     */
    fun segmentStarts(duration: Double, keyframes: List<Double>?): List<Double> {
        if (keyframes.isNullOrEmpty()) {
            return generateSequence(0.0) { it + SEGMENT }.takeWhile { it < duration - 0.05 }.toList().ifEmpty { listOf(0.0) }
        }
        val starts = mutableListOf(0.0)
        val first = keyframes.first()
        for (k in keyframes) {
            if (k - first > MIN_KEYFRAME_GAP && k - starts.last() >= MIN_KEYFRAME_GAP && k < duration) starts += k
        }
        return starts
    }

    /** The whole HLS playlist (VOD), written before FFmpeg has made a single segment. */
    fun playlist(starts: List<Double>, duration: Double): String = buildString {
        val lengths = starts.indices.map { i -> (starts.getOrNull(i + 1) ?: duration) - starts[i] }
        append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:${kotlin.math.ceil(lengths.maxOrNull() ?: SEGMENT).toInt()}\n")
        append("#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-INDEPENDENT-SEGMENTS\n#EXT-X-MAP:URI=\"init.mp4\"\n")
        lengths.forEachIndexed { i, len -> append("#EXTINF:%.3f,\n%s\n".format(java.util.Locale.ROOT, len, segmentName(i))) }
        append("#EXT-X-ENDLIST\n")
    }

    fun segmentName(index: Int) = "seg_%05d.m4s".format(index)

    /**
     * [playlist] (as [playlist] writes it) with [key] on every address, the init segment's too: a
     * player resolves a relative address without the playlist's own query, so each must carry it.
     */
    fun keyed(playlist: String, key: String): String = playlist.lineSequence().joinToString("\n") { line ->
        when {
            line.startsWith("#EXT-X-MAP:") -> line.replace("init.mp4\"", "init.mp4?key=$key\"")
            line.isEmpty() || line.startsWith("#") -> line
            else -> "$line?key=$key"
        }
    }

    /**
     * FFmpeg's arguments for an HLS session of [plan] from segment [startIndex] (which begins at
     * [startSeconds]), written into [dir]. Timestamps are shifted back to the item's own, so the
     * segments of every restart line up in one playlist.
     */
    fun ffmpegArgs(
        plan: Plan,
        input: String,
        startIndex: Int,
        startSeconds: Double,
        dir: String,
        encoder: String,
        encoderOptions: List<String> = emptyList(),
        readRate: Double? = READ_RATE,
        initialBurstSeconds: Double = INITIAL_BURST_SECONDS,
        cutEveryKeyframe: Boolean = false,
        nextStartSeconds: Double? = null,
    ): List<String> = buildList {
        // When seeking in a keyframe-aligned remux (especially Matroska with B-frames), nudge -ss
        // slightly past the target keyframe and apply the exact same offset to -output_ts_offset so
        // FFmpeg lands on that keyframe without slipping back to the previous one (SF-116).
        val seekSeconds = if (cutEveryKeyframe && startSeconds > 0 && nextStartSeconds != null && nextStartSeconds > startSeconds) {
            startSeconds + minOf(0.25, (nextStartSeconds - startSeconds) * 0.5)
        } else {
            startSeconds
        }
        val start = (if (cutEveryKeyframe) "%.6f" else "%.3f").format(java.util.Locale.ROOT, seekSeconds)
        val hlsTime = if (cutEveryKeyframe) "0.001" else "${SEGMENT.toInt()}"
        if (startSeconds > 0) addAll(listOf("-ss", start))
        if (readRate != null && readRate > 0) {
            addAll(listOf("-readrate", "%.2f".format(java.util.Locale.ROOT, readRate)))
            if (initialBurstSeconds > 0) addAll(listOf("-readrate_initial_burst", "%.1f".format(java.util.Locale.ROOT, initialBurstSeconds)))
        }
        addAll(listOf("-i", input))
        if (plan.burnSubtitleIndex != null) {
            val scale = plan.scaleToHeight?.let { ",scale=-2:$it" } ?: ""
            addAll(listOf("-filter_complex", "[0:v:0][0:${plan.burnSubtitleIndex}]overlay$scale,format=yuv420p[v]", "-map", "[v]"))
        } else if (plan.audioOnly) {
            // A song's cover is no video: in the HLS it would be a picture track a browser cannot play.
            add("-vn")
        } else {
            addAll(listOf("-map", "0:v:0?"))
        }
        plan.audioIndex?.let { addAll(listOf("-map", "0:$it")) }
        if (plan.audioOnly) {
            // No video at all.
        } else if (plan.copyVideo) {
            addAll(listOf("-c:v", "copy"))
        } else {
            if (plan.burnSubtitleIndex == null) {
                val scale = plan.scaleToHeight?.let { "scale=-2:$it," } ?: ""
                addAll(listOf("-vf", "${scale}format=yuv420p"))
            }
            addAll(listOf("-c:v", encoder))
            addAll(encoderOptions)
            if (plan.safeProfile) {
                when (encoder) {
                    "h264_mf" -> addAll(listOf("-profile:v", "main"))
                    else -> addAll(listOf("-profile:v", "main", "-level:v", "4.0"))
                }
            }
            val rate = plan.videoBitrate
            when (encoder) {
                "libx264" -> addAll(listOf("-preset", "veryfast", "-crf", "22", "-maxrate", "$rate", "-bufsize", "${rate * 2}"))
                "h264_nvenc" -> addAll(listOf("-preset", "p4", "-b:v", "$rate", "-maxrate", "$rate", "-bufsize", "${rate * 2}"))
                else -> addAll(listOf("-b:v", "$rate", "-maxrate", "$rate"))
            }
            // A keyframe every 4 s, so each HLS segment starts with one.
            addAll(listOf("-g", "96", "-force_key_frames", "expr:gte(t,n_forced*${SEGMENT.toInt()})"))
        }
        if (plan.audioIndex != null) {
            if (plan.copyAudio) addAll(listOf("-c:a", "copy")) else addAll(listOf("-c:a", "aac", "-ac", "2", "-b:a", "192k"))
        }
        addAll(listOf("-sn", "-dn", "-max_muxing_queue_size", "1024"))
        // Only picture and sound go out: nothing the file says about itself (where it was filmed).
        addAll(listOf("-map_metadata", "-1", "-map_chapters", "-1"))
        if (startSeconds > 0) addAll(listOf("-output_ts_offset", start))
        addAll(listOf(
            "-f", "hls", "-hls_time", hlsTime, "-hls_playlist_type", "event", "-hls_segment_type", "fmp4",
            "-start_number", "$startIndex", "-hls_fmp4_init_filename", "init.mp4",
            "-hls_segment_filename", "$dir/seg_%05d.m4s", "$dir/ffmpeg.m3u8",
        ))
    }
}
