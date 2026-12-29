package com.ks.streamflix.client

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.downloads.DownloadsPlugin
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.PluginPage
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain

private class PhoneHost(override val preferredLanguages: List<String> = listOf("en")) : PlatformHost {
    override val isTv = false
    override val settings: SettingsStore = MemorySettings()
    override val transport: HttpTransport = UrlConnectionTransport()
    override val appVersion = "test"
    override val hasPlayer = true
    override suspend fun discover() = emptyList<FoundServer>()
    @Composable override fun Player(
        request: PlayRequest,
        onProgress: (Long, Long) -> Unit,
        onExit: (Long, Long) -> Unit,
        onFailure: (PlaybackProblem, Long) -> Boolean,
        onNext: (Long, com.ks.streamflix.client.playback.Viewer) -> Unit,
    ) = Unit
    override fun openExternally(url: String) = false
}

/**
 * Red-before-green UI tests for Page 60 Part 1 (#6 Downloads button inset, #7 single-row phone Home top bar).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Page60Part1UiTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun sampleRows(): List<LibraryRow> {
        val lib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 1)
        val item = Item(10L, 1L, ItemKind.MOVIE, "Aurora Drift", 2024, null, null, null, 1_000_000L, "mp4", true)
        return listOf(LibraryRow(lib, listOf(item)))
    }

    private fun searchStubPlugin() = object : ClientPlugin {
        override val id = "search-stub"
        override fun install(context: ClientPluginContext) {
            context.setSearchPage {
                object : PluginPage {
                    override val fullScreen = false
                    @Composable override fun Content(vm: AppViewModel, state: UiState) = Unit
                }
            }
        }
    }

    @Test fun downloadsButtonOnHomeMatchesHorizontalInset() {
        val plugin = DownloadsPlugin(exists = { true }) {
            error("should not be created just to render Home")
        }
        for ((w, h, padDp) in listOf(Triple(412, 915, 16.dp), Triple(1280, 800, 16.dp))) {
            runDesktopComposeUiTest(w, h) {
                val vm = apps.keep(AppViewModel(PhoneHost(), listOf(plugin)))
                val state = UiState(screen = Screen.Home, serverName = "Kumars-Air", rows = sampleRows(), busy = false)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f), LocalIsTv provides false, LocalAppLanguage provides "en") {
                        ProvideLanguage("en") {
                            StreamflixTheme(isTv = false, mode = ThemeMode.LIGHT) {
                                Surface(color = MaterialTheme.colorScheme.background) {
                                    HomeScreen(vm, state, contentPadding = PaddingValues(padDp))
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val myMediaLeft = onNodeWithText("My Media").getUnclippedBoundsInRoot().left.value
                val downloadsLeft = onNodeWithText("Downloads").getUnclippedBoundsInRoot().left.value
                assertTrue(
                    abs(downloadsLeft - myMediaLeft) <= 2f,
                    "Expected Downloads left ($downloadsLeft dp) to align with My Media left ($myMediaLeft dp) at ${w}x${h}",
                )
            }
        }
    }

    @Test fun phoneHomeTopBarFitsProfileSearchSettingsOnOneRow() {
        val cases = listOf(
            Triple(360, "en", 1.0f),
            Triple(412, "en", 1.0f),
            Triple(360, "hi", 1.3f),
            Triple(412, "hi", 1.3f),
        )
        for ((w, lang, fontScale) in cases) {
            runDesktopComposeUiTest(w, 800) {
                val vm = apps.keep(AppViewModel(PhoneHost(listOf(lang)), listOf(searchStubPlugin())))
                val state = UiState(
                    screen = Screen.Home,
                    serverName = "Kumars-Air",
                    profile = "dev-viewer",
                    activeProfile = Profile(1L, "dev-viewer"),
                    rows = sampleRows(),
                    busy = false,
                )
                setContent {
                    CompositionLocalProvider(
                        LocalDensity provides Density(1f, fontScale = fontScale),
                        LocalIsTv provides false,
                        LocalAppLanguage provides lang,
                    ) {
                        ProvideLanguage(lang) {
                            StreamflixTheme(isTv = false, mode = ThemeMode.LIGHT) {
                                Surface(color = MaterialTheme.colorScheme.background) {
                                    HomeScreen(vm, state, contentPadding = PaddingValues(16.dp))
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val searchLabel = if (lang == "hi") "खोजें" else "Search"
                val settingsLabel = if (lang == "hi") "सेटिंग्स" else "Settings"
                val profileLabel = if (lang == "hi") "प्रोफ़ाइल: dev-viewer" else "Profile: dev-viewer"

                val profileNode = onNodeWithText(profileLabel).assertIsDisplayed()
                val searchNode = onNodeWithContentDescription(searchLabel).assertIsDisplayed()
                val settingsNode = onNodeWithContentDescription(settingsLabel).assertIsDisplayed()

                val pb = profileNode.getUnclippedBoundsInRoot()
                val sb = searchNode.getUnclippedBoundsInRoot()
                val tb = settingsNode.getUnclippedBoundsInRoot()

                val pCy = (pb.top.value + pb.bottom.value) / 2f
                val sCy = (sb.top.value + sb.bottom.value) / 2f
                val tCy = (tb.top.value + tb.bottom.value) / 2f
                assertTrue(abs(sCy - pCy) <= 8f && abs(tCy - pCy) <= 8f, "Top bar buttons wrapped at ${w}dp $lang ${fontScale}x: p=$pb s=$sb t=$tb")
                assertTrue(sb.right.value - sb.left.value >= 48f && sb.bottom.value - sb.top.value >= 48f, "Search touch target < 48dp: $sb")
                assertTrue(tb.right.value - tb.left.value >= 48f && tb.bottom.value - tb.top.value >= 48f, "Settings touch target < 48dp: $tb")
                assertTrue(tb.right.value <= w.toFloat(), "Settings clipped past ${w}dp: $tb")
            }
        }
    }

    @Test fun systemBarDarkIconsFollowsThemeAndPlayback() {
        assertTrue(com.ks.streamflix.client.ui.systemBarDarkIcons(appDark = false, playing = false))
        assertTrue(!com.ks.streamflix.client.ui.systemBarDarkIcons(appDark = true, playing = false))
        assertTrue(!com.ks.streamflix.client.ui.systemBarDarkIcons(appDark = false, playing = true))
        assertTrue(!com.ks.streamflix.client.ui.systemBarDarkIcons(appDark = true, playing = true))
    }
}
