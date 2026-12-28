package com.ks.streamflix.client.problems

/**
 * Shared tracker that keeps technical-only playback telemetry accurate across Android/TV and
 * desktop players:
 * - Suppresses seek-induced buffering from [rebufferCount] while a seek is in flight, and ends
 *   that window as soon as buffering finishes, playback advances cleanly from the new position,
 *   or [SEEK_GRACE_MS] passes without buffering ever starting.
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
    private var sawSeekBuffering = false
    private var seekStartedAtMs: Long? = null
    private var lastPositionMs: Long = -1L
    private var rebufferCount = 0

    fun onSeek(nowMs: Long = System.currentTimeMillis()) {
        seekingInFlight = true
        sawSeekBuffering = false
        seekStartedAtMs = nowMs
    }

    /** Reports playback position progress so buffered-part seeks clear [seekingInFlight] once playback advances. */
    fun onProgress(positionMs: Long, playing: Boolean, buffering: Boolean, nowMs: Long) {
        if (playing && !buffering && seekingInFlight) {
            val moved = lastPositionMs >= 0L && positionMs != lastPositionMs
            val graceElapsed = seekStartedAtMs != null && nowMs - seekStartedAtMs!! >= SEEK_GRACE_MS
            if (moved || graceElapsed) {
                clearSeek()
            }
        }
        if (positionMs >= 0L) lastPositionMs = positionMs
    }

    fun onState(
        playing: Boolean,
        buffering: Boolean,
        nowMs: Long,
        liveCodec: String? = null,
        liveResolution: String? = null,
        liveDroppedFrames: Int? = null,
        positionMs: Long? = null,
    ): PlaybackTelemetry {
        val prevPosition = lastPositionMs
        if (positionMs != null && positionMs >= 0L) lastPositionMs = positionMs
        if (playing) {
            if (firstFrameMs == null) firstFrameMs = (nowMs - openedAtMs).coerceAtLeast(0L)
            sawPlaying = true
            if (!buffering && seekingInFlight) {
                val moved = positionMs != null && prevPosition >= 0L && positionMs != prevPosition
                val graceElapsed = seekStartedAtMs != null && nowMs - seekStartedAtMs!! >= SEEK_GRACE_MS
                if (sawSeekBuffering || moved || graceElapsed) {
                    clearSeek()
                }
            }
        }
        if (sawPlaying && buffering && !wasBuffering) {
            val withinSeekGrace = seekingInFlight &&
                (sawSeekBuffering || (seekStartedAtMs != null && nowMs - seekStartedAtMs!! < SEEK_GRACE_MS))
            if (withinSeekGrace) {
                sawSeekBuffering = true
            } else {
                clearSeek()
                rebufferCount++
            }
        }
        wasBuffering = buffering
        return snapshot(liveCodec, liveResolution, liveDroppedFrames)
    }

    private fun clearSeek() {
        seekingInFlight = false
        sawSeekBuffering = false
        seekStartedAtMs = null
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

    companion object {
        const val SEEK_GRACE_MS = 2_000L
    }
}
