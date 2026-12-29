package com.ks.streamflix.client

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DeviceProfile
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.PlayMethod
import com.ks.streamflix.api.PlaybackDecision
import com.ks.streamflix.api.PlaybackRequest
import com.ks.streamflix.api.ServerInfo
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.plugin.TranscodePlugin
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SettingsScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString

/**
 * Tests for Griha Hub 1.14.0 Part 2:
 * - Two-stage automatic playback fallback (direct -> convert -> safe720p -> give up).
 * - Start-at-login toggle failure shows inline error and keeps the previous value (S4).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Safe720pAndLoginErrorTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    @Test fun formatFailureRetriesConvertThenSafe720pThenGivesUp() {
        val store = MemorySettings().apply {
            putString(SettingKeys.SERVER, "https://srv.local:8742")
            putString(SettingKeys.SERVER_ID, "srv-1")
            putString(SettingKeys.TOKEN, "tok-1")
        }
        val playbackRequests = CopyOnWriteArrayList<PlaybackRequest>()
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse = when {
                url.endsWith(ApiV1.INFO) -> HttpResponse(
                    200,
                    ApiV1.json.encodeToString(
                        ServerInfo(name = "Test", version = "1.14.0", apiVersion = ApiV1.VERSION, setupNeeded = false, serverId = "srv-1"),
                    ).toByteArray(),
                )
                url.contains(ApiV1.LIBRARIES) -> HttpResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())).toByteArray())
                method == "POST" && url.contains("/playback") -> {
                    val req = ApiV1.json.decodeFromString<PlaybackRequest>(body!!)
                    playbackRequests += req
                    val sid = "sess-${playbackRequests.size}"
                    val decision = PlaybackDecision(
                        method = PlayMethod.TRANSCODE,
                        path = "/api/v1/plugins/transcode/sessions/$sid/index.m3u8",
                        sessionId = sid,
                        startMs = req.startMs,
                        durationMs = 60_000L,
                    )
                    HttpResponse(200, ApiV1.json.encodeToString(decision).toByteArray())
                }
                method == "DELETE" && url.contains("/sessions/") -> HttpResponse(204, ByteArray(0))
                else -> HttpResponse(404, """{"code":"common.error.notFound"}""".toByteArray())
            }
        }
        val profile = DeviceProfile(listOf("mp4", "mkv"), listOf("h264", "hevc"), listOf("aac"), maxHeight = 1080)
        val host = object : PlatformHost by LocalNetworkHost() {
            override val settings: SettingsStore = store
            override val transport: HttpTransport = transport
            override val hasPlayer = true
            override val pinnedPlayback = true
            override val deviceProfile: DeviceProfile = profile
        }
        val vm = apps.keep(AppViewModel(host, listOf(TranscodePlugin())))
        val film = Item(42L, 1L, ItemKind.MOVIE, "Sample Film", 2025, null, null, null, 1_000_000L, "mkv", available = true)
        fun awaitScreen(predicate: (Screen.Playing) -> Boolean) {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                val cur = vm.state.value.screen as? Screen.Playing
                if (cur != null && predicate(cur)) return
                Thread.sleep(20)
            }
            error("Timed out waiting for Screen.Playing update; current=${vm.state.value.screen}")
        }

        // Wait until init finishes opening Home so it cannot overwrite Screen.Playing afterward.
        val initDeadline = System.currentTimeMillis() + 5_000L
        while (vm.state.value.screen != Screen.Home && System.currentTimeMillis() < initDeadline) Thread.sleep(20)
        assertEquals(Screen.Home, vm.state.value.screen, "AppViewModel init did not reach Home")
        val initial = PlayRequest("https://srv.local:8742/api/v1/items/42/stream", emptyMap(), film.title, 0L, item = film)
        vm.openScreenForTest(Screen.Playing(film, initial))

        // Stage 0 -> Stage 1: FORMAT retries with convert = true, safe720p = false.
        assertTrue(vm.playbackFailed(film, 12_000L, PlaybackProblem.FORMAT))
        awaitScreen { it.request.convert && !it.request.safe720p }
        assertEquals(1, playbackRequests.size)
        assertTrue(playbackRequests[0].convert)
        assertFalse(playbackRequests[0].safe720p)

        // Stage 1 -> Stage 2: FORMAT retries with convert = true, safe720p = true.
        assertTrue(vm.playbackFailed(film, 12_000L, PlaybackProblem.FORMAT))
        awaitScreen { it.request.convert && it.request.safe720p }
        assertEquals(2, playbackRequests.size)
        assertTrue(playbackRequests[1].convert)
        assertTrue(playbackRequests[1].safe720p)

        // Stage 2 -> give up: returns false and sends no third request.
        assertFalse(vm.playbackFailed(film, 12_000L, PlaybackProblem.FORMAT))
        assertEquals(2, playbackRequests.size)
    }

    @Test fun startAtLoginThrowingShowsErrorAndKeepsOldValue() = runDesktopComposeUiTest(1280, 900) {
        val system = object : DesktopSystem {
            override val canStartAtLogin = true
            override fun isStartAtLogin() = false
            override fun setStartAtLogin(on: Boolean) { error("permission denied") }
            override fun keepAwake(on: Boolean) = Unit
        }
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(DesktopSystemPlugin(system))))
        setContent {
            val state by vm.state.collectAsState()
            CompositionLocalProvider(LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, ThemeMode.DARK) {
                        SettingsScreen(vm, state)
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("settingStartAtLogin").performScrollTo().assertTextContains("Off")
        onNodeWithTag("settingStartAtLogin").performClick()
        waitForIdle()
        onNodeWithText("On").performClick()
        waitForIdle()
        onNodeWithText("Could not change start at login on this computer.").performScrollTo().assertIsDisplayed()
        onNodeWithTag("settingStartAtLogin").performScrollTo().assertTextContains("Off")
    }

    @Test fun startAtLoginSilentNoOpShowsErrorAndKeepsOldValue() = runDesktopComposeUiTest(1280, 900) {
        val system = object : DesktopSystem {
            override val canStartAtLogin = true
            override fun isStartAtLogin() = false
            override fun setStartAtLogin(on: Boolean) = Unit // silently fails without throwing
            override fun keepAwake(on: Boolean) = Unit
        }
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(DesktopSystemPlugin(system))))
        setContent {
            val state by vm.state.collectAsState()
            CompositionLocalProvider(LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, ThemeMode.DARK) {
                        SettingsScreen(vm, state)
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("settingStartAtLogin").performScrollTo().assertTextContains("Off")
        onNodeWithTag("settingStartAtLogin").performClick()
        waitForIdle()
        onNodeWithText("On").performClick()
        waitForIdle()
        onNodeWithText("Could not change start at login on this computer.").performScrollTo().assertIsDisplayed()
        onNodeWithTag("settingStartAtLogin").performScrollTo().assertTextContains("Off")
    }
}
