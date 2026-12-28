package com.ks.streamflix.client.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.client.problems.PlaybackTelemetry
import com.ks.streamflix.client.ui.LocalLiveTelemetryReader
import com.ks.streamflix.client.ui.LocalPlaybackTelemetry
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.utility.playbackengine.player.MediaRef
import com.ks.utility.playbackengine.player.PlaybackState
import com.ks.utility.playbackengine.player.PlaybackStatus
import com.ks.utility.playbackengine.player.PlayerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalTestApi::class)
class DesktopTelemetryUserEntryTest {
    private class StubEngine : PlayerEngine {
        val flow = MutableStateFlow(PlaybackState(status = PlaybackStatus.Playing, durationMs = 60_000L))
        override val state: StateFlow<PlaybackState> = flow
        override fun open(media: MediaRef, startPositionMs: Long) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(percent: Int) = Unit
        override fun setMuted(muted: Boolean) = Unit
        override fun selectAudioTrack(id: Int) = Unit
        override fun selectSubtitleTrack(id: Int?) = Unit
        override fun addSubtitle(uri: String) = Unit
        override fun stop() = Unit
        override fun release() = Unit
    }

    @Test fun desktopPlayerReadsLiveDroppedFramesAndSuppressesSeekBuffering() {
        val engine = StubEngine()
        val film = Item(42L, 1L, ItemKind.MOVIE, "Desktop Film", 2025, null, null, null, 1_000_000L, "mp4", available = true)
        val req = PlayRequest("https://example/video.mp4", emptyMap(), film.title, 0L, serverPins = setOf("pin"), item = film)
        val controller = PlayerController(engine, req, ClientScreen({}), { _, _ -> }, { _, _ -> }, { _, _ -> false }, { _, _ -> })
        var dropped = 0
        var latest: PlaybackTelemetry? = null
        var liveReader: (() -> PlaybackTelemetry)? = null

        runDesktopComposeUiTest(800, 600) {
            setContent {
                CompositionLocalProvider(
                    LocalPlaybackTelemetry provides { t, _ -> latest = t },
                    LocalLiveTelemetryReader provides { liveReader = it },
                ) {
                    StreamflixTheme(isTv = false) {
                        DesktopPlayerScreen(controller, engine, droppedFramesProvider = { dropped })
                    }
                }
            }
            waitForIdle()
            assertNotNull(liveReader)

            // Seek -> buffering -> playing must NOT count as a rebuffer.
            controller.seekTo(15_000L)
            engine.flow.value = PlaybackState(status = PlaybackStatus.Paused, buffering = true, durationMs = 60_000L)
            waitForIdle()
            engine.flow.value = PlaybackState(status = PlaybackStatus.Playing, buffering = false, durationMs = 60_000L)
            waitForIdle()
            assertEquals(0, liveReader?.invoke()?.rebufferCount)

            // Genuine mid-playback stall without seek MUST increment rebufferCount.
            engine.flow.value = PlaybackState(status = PlaybackStatus.Paused, buffering = true, durationMs = 60_000L)
            waitForIdle()
            engine.flow.value = PlaybackState(status = PlaybackStatus.Playing, buffering = false, durationMs = 60_000L)
            waitForIdle()

            // Dropped frames increase silently with no state change -> liveReader captures them immediately.
            dropped = 9
            assertEquals(9, liveReader?.invoke()?.droppedFrames)
            assertEquals(1, liveReader?.invoke()?.rebufferCount)

            // More frames drop before closing -> dispose emits final count.
            dropped = 17
        }
        assertEquals(17, latest?.droppedFrames)
        assertEquals(1, latest?.rebufferCount)
    }
}
