package com.ks.streamflix.client.problems

/**
 * Shared tracker that keeps technical-only playback telemetry accurate across Android/TV and
 * desktop players:
 * - Suppresses seek-induced buffering from [rebufferCount] while a seek is in flight, and ends
 *   that window once buffering finishes, playback advances cleanly from the settled target
 *   position, or [SEEK_GRACE_MS] passes without position data.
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
    private var seekAnchorPosMs: Long? = null
    private var seekAnchorTimeMs: Long? = null
    private var lastSeekPosMs: Long? = null
    private var lastSeekTimeMs: Long? = null
    private var rebufferCount = 0

    fun onSeek(nowMs: Long = System.currentTimeMillis()) {
        seekingInFlight = true
        sawSeekBuffering = false
        seekStartedAtMs = nowMs
        seekAnchorPosMs = null
        seekAnchorTimeMs = null
        lastSeekPosMs = null
        lastSeekTimeMs = null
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
        if (playing) {
            if (firstFrameMs == null) firstFrameMs = (nowMs - openedAtMs).coerceAtLeast(0L)
            sawPlaying = true
            if (!buffering && seekingInFlight) {
                if (sawSeekBuffering) {
                    clearSeek()
                } else if (positionMs != null && positionMs >= 0L) {
                    if (seekAnchorPosMs == null) {
                        seekAnchorPosMs = positionMs
                        seekAnchorTimeMs = nowMs
                        lastSeekPosMs = positionMs
                        lastSeekTimeMs = nowMs
                    } else {
                        val step = positionMs - lastSeekPosMs!!
                        val dt = (nowMs - lastSeekTimeMs!!).coerceAtLeast(0L)
                        if (step < 0L || step > MAX_PLAYBACK_STEP_MS || step > dt * 5L + 250L) {
                            // Position jumped (e.g. stale pre-seek position arrived first, then target landed).
                            seekAnchorPosMs = positionMs
                            seekAnchorTimeMs = nowMs
                            seekStartedAtMs = nowMs
                        } else if (
                            positionMs - seekAnchorPosMs!! >= FORWARD_CLEAR_MS &&
                            nowMs - seekAnchorTimeMs!! >= FORWARD_MIN_WALL_MS
                        ) {
                            // Playback moved forward smoothly from the settled target without buffering.
                            clearSeek()
                        }
                        if (seekingInFlight) {
                            lastSeekPosMs = positionMs
                            lastSeekTimeMs = nowMs
                        }
                    }
                } else if (seekStartedAtMs != null && nowMs - seekStartedAtMs!! >= SEEK_GRACE_MS) {
                    clearSeek()
                }
            }
        }
        if (sawPlaying && buffering && !wasBuffering) {
            val withinSeek = seekingInFlight &&
                (sawSeekBuffering || (seekStartedAtMs != null && nowMs - seekStartedAtMs!! < SEEK_GRACE_MS))
            if (withinSeek) {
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
        seekAnchorPosMs = null
        seekAnchorTimeMs = null
        lastSeekPosMs = null
        lastSeekTimeMs = null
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
        const val MAX_PLAYBACK_STEP_MS = 5_000L
        const val FORWARD_CLEAR_MS = 500L
        const val FORWARD_MIN_WALL_MS = 250L
    }
}
