package com.ks.streamflix.client.problems

/**
 * Shared tracker that keeps technical-only playback telemetry accurate across Android/TV and
 * desktop players:
 * - Suppresses seek-induced buffering from [rebufferCount] until playback resumes without buffering.
 * - Reads live `droppedFrames` on demand (e.g. on player close or when Report a problem opens),
 *   even when no play/buffering/error state transition occurred.
 */
class PlaybackTelemetryTracker(
    private val openedAtMs: Long,
    initialCodec: String? = null,
    initialResolution: String? = null,
    val transcodeMode: String = "direct",
) {
    private var codec: String? = initialCodec
    private var resolution: String? = initialResolution
    private var droppedFrames: Int? = null
    private var firstFrameMs: Long? = null
    private var sawPlaying = false
    private var wasBuffering = false
    private var seekingInFlight = false
    private var rebufferCount = 0

    fun onSeek() {
        seekingInFlight = true
    }

    fun onState(
        playing: Boolean,
        buffering: Boolean,
        nowMs: Long,
        liveCodec: String? = null,
        liveResolution: String? = null,
        liveDroppedFrames: Int? = null,
    ): PlaybackTelemetry {
        if (playing) {
            if (firstFrameMs == null) firstFrameMs = (nowMs - openedAtMs).coerceAtLeast(0L)
            sawPlaying = true
            if (!buffering) seekingInFlight = false
        }
        if (sawPlaying && buffering && !wasBuffering && !seekingInFlight) {
            rebufferCount++
        }
        wasBuffering = buffering
        return snapshot(liveCodec, liveResolution, liveDroppedFrames)
    }

    fun snapshot(
        liveCodec: String? = null,
        liveResolution: String? = null,
        liveDroppedFrames: Int? = null,
    ): PlaybackTelemetry {
        if (!liveCodec.isNullOrBlank()) codec = liveCodec
        if (!liveResolution.isNullOrBlank()) resolution = liveResolution
        if (liveDroppedFrames != null) droppedFrames = liveDroppedFrames
        return PlaybackTelemetry(
            codec = codec,
            resolution = resolution,
            transcodeMode = transcodeMode,
            droppedFrames = droppedFrames,
            rebufferCount = rebufferCount,
            firstFrameMs = firstFrameMs,
        )
    }
}
