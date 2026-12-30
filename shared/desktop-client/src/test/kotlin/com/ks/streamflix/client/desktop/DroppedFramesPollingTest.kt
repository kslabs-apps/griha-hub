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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DroppedFramesPollingTest {
    private class StubEngine(initial: PlaybackStatus) : PlayerEngine {
        val flow = MutableStateFlow(PlaybackState(status = initial, durationMs = 60_000L))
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

    private fun controllerFor(engine: PlayerEngine): PlayerController {
        val film = Item(7L, 1L, ItemKind.MOVIE, "Sample", 2025, null, null, null, 1_000L, "mp4", available = true)
        val req = PlayRequest("https://example/sample.mp4", emptyMap(), film.title, 0L, serverPins = setOf("pin"), item = film)
        return PlayerController(engine, req, ClientScreen({}), { _, _ -> }, { _, _ -> }, { _, _ -> false }, { _, _ -> })
    }

    @Test fun pollsOnlyWhilePlayingAndRespectsMinimumInterval() {
        val engine = StubEngine(PlaybackStatus.Paused)
        val controller = controllerFor(engine)
        val calls = AtomicInteger(0)
        val lost = AtomicInteger(0)
        val fakeNowMs = AtomicLong(1_000L)
        var latest: PlaybackTelemetry? = null
        var liveReader: (() -> PlaybackTelemetry)? = null

        runDesktopComposeUiTest(800, 600) {
            setContent {
                CompositionLocalProvider(
                    LocalPlaybackTelemetry provides { t, _ -> latest = t },
                    LocalLiveTelemetryReader provides { liveReader = it },
                ) {
                    StreamflixTheme(isTv = false) {
                        DesktopPlayerScreen(
                            controller,
                            engine,
                            lostPicturesReader = {
                                calls.incrementAndGet()
                                lost.get()
                            },
                            lostPicturesPollMs = 2_500L,
                            lostPicturesClockMs = { fakeNowMs.get() },
                        )
                    }
                }
            }
            waitForIdle()
            assertNotNull(liveReader)

            // Paused / idle: never polls, even when time passes or position updates.
            fakeNowMs.addAndGet(5_000L)
            mainClock.advanceTimeBy(5_000L)
            engine.flow.value = PlaybackState(status = PlaybackStatus.Idle, positionMs = 1_000L, durationMs = 60_000L)
            waitForIdle()
            fakeNowMs.addAndGet(5_000L)
            mainClock.advanceTimeBy(5_000L)
            assertEquals(0, calls.get())

            // Playing: does NOT poll immediately on positionMs updates.
            lost.set(6)
            engine.flow.value = PlaybackState(status = PlaybackStatus.Playing, positionMs = 2_000L, durationMs = 60_000L)
            waitForIdle()
            repeat(5) { i ->
                engine.flow.value = PlaybackState(status = PlaybackStatus.Playing, positionMs = 2_200L + i * 200L, durationMs = 60_000L)
                waitForIdle()
            }
            assertEquals(0, calls.get())

            // Once the poll interval elapses while playing, polls once and surfaces the count.
            fakeNowMs.addAndGet(2_600L)
            mainClock.advanceTimeBy(2_600L)
            waitForIdle()
            assertEquals(1, calls.get())
            assertEquals(6, liveReader?.invoke()?.droppedFrames)

            // Rapid Paused -> Playing flapping within the interval must NOT trigger an extra poll.
            engine.flow.value = PlaybackState(status = PlaybackStatus.Paused, positionMs = 4_000L, durationMs = 60_000L)
            waitForIdle()
            fakeNowMs.addAndGet(100L)
            mainClock.advanceTimeBy(100L)
            engine.flow.value = PlaybackState(status = PlaybackStatus.Playing, positionMs = 4_000L, durationMs = 60_000L)
            waitForIdle()
            fakeNowMs.addAndGet(500L)
            mainClock.advanceTimeBy(500L)
            assertEquals(1, calls.get())

            // Back to Paused: polling stops even as time advances.
            engine.flow.value = PlaybackState(status = PlaybackStatus.Paused, positionMs = 5_000L, durationMs = 60_000L)
            waitForIdle()
            fakeNowMs.addAndGet(10_000L)
            mainClock.advanceTimeBy(10_000L)
            assertEquals(1, calls.get())
        }
        assertEquals(6, latest?.droppedFrames)
    }

    @Test fun clientWindowConnectsLostPicturesReaderToVlcEngine() {
        val windowFile = File("../../shared/desktop-client/src/main/kotlin/com/ks/streamflix/client/desktop/ClientWindow.kt")
            .takeIf { it.exists() } ?: File("src/main/kotlin/com/ks/streamflix/client/desktop/ClientWindow.kt")
        val text = windowFile.readText()
        assertTrue(text.contains("collectStats = COLLECT_VLC_STATS"), "ClientWindow must pass collectStats to VlcPlayerEngine.create")
        assertTrue(text.contains("lostPicturesReader ="), "ClientWindow must pass lostPicturesReader to DesktopClientHost")
        assertTrue(text.contains("engine::lostPictures"), "ClientWindow must wire engine::lostPictures")
    }
}
