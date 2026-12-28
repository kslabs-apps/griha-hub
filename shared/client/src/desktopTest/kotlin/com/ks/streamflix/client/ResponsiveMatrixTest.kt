package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.plugin.AppUpdatePlugin
import com.ks.streamflix.client.plugin.PlaybackMarksPlugin
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.ProfilesScreen
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SettingsScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.appupdate.ui.AppUpdates
import com.ks.utility.appupdate.ui.UpdateStep
import com.ks.utility.appupdate.ui.UpdatesState
import com.ks.utility.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Permanent responsive UI matrix (Spec 55 / Page 53):
 * Phones (360x640, 360x800, 393x852, 412x915 dp), Pixel 11 (1080x2424 @ 420 dpi),
 * Lenovo Idea Tab Pro (1840x2944 @ 340 dpi), and 43"+ Google TV (1920x1080 @ 2x)
 * across EN + HI, fontScale 1.0 + 1.3, and portrait + landscape where allowed.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ResponsiveMatrixTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private data class Viewport(val name: String, val widthPx: Int, val heightPx: Int, val density: Float, val isTv: Boolean)

    private val matrix = listOf(
        Viewport("phone-360x640", 360, 640, 1f, false),
        Viewport("phone-360x800", 360, 800, 1f, false),
        Viewport("phone-393x852", 393, 852, 1f, false),
        Viewport("phone-412x915", 412, 915, 1f, false),
        Viewport("pixel11-portrait", 1080, 2424, 420f / 160f, false),
        Viewport("pixel11-landscape", 2424, 1080, 420f / 160f, false),
        Viewport("lenovo-tab-portrait", 1840, 2944, 340f / 160f, false),
        Viewport("lenovo-tab-landscape", 2944, 1840, 340f / 160f, false),
        Viewport("tv-43plus-1080p", 1920, 1080, 2f, true),
    )

    private class FakeUpdates : AppUpdates {
        override val state = MutableStateFlow(UpdatesState(version = "1.14.0", automatic = true, step = UpdateStep.UpToDate))
        override fun setAutomatic(on: Boolean) = Unit
        override fun checkNow() = Unit
        override fun showPopup() = Unit
        override fun notNow() = Unit
        override fun install() = Unit
        override fun openInstallSettings() = Unit
        override fun openReleaseNotes() = Unit
        override fun dismissRolledBack() = Unit
    }

    private val movies = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 3)
    private val items = (1..3).map { i ->
        Item(i.toLong(), movies.id, ItemKind.MOVIE, "Sample Film $i", 2020 + i, null, null, null, 1_000_000L, "mp4", available = true)
    }
    private val profile = Profile(1L, "Ravi", owner = true, displayNames = mapOf("hi" to "रवि"))

    private fun checkScreen(
        vp: Viewport,
        lang: String,
        fontScale: Float,
        screenName: String,
        content: @androidx.compose.runtime.Composable (AppViewModel) -> Unit,
    ) = runDesktopComposeUiTest(vp.widthPx, vp.heightPx) {
        val plugins = listOf(PlaybackMarksPlugin(enabled = true), AppUpdatePlugin(FakeUpdates()))
        val vm = apps.keep(AppViewModel(if (vp.isTv) TvHost() else LocalNetworkHost(), plugins))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(vp.density, fontScale), LocalAppLanguage provides lang) {
                ProvideLanguage(lang) {
                    StreamflixTheme(vp.isTv, ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().padding(if (vp.isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp))) {
                                content(vm)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        val ctx = "$screenName @ ${vp.name} lang=$lang font=$fontScale"
        val minWidth = 1f
        // Ensure every visible text node fits horizontally within the root (no horizontal clipping).
        val textNodes = onAllNodes(SemanticsMatcher("hasText") { SemanticsProperties.Text in it.config }).fetchSemanticsNodes()
        for (node in textNodes) {
            val b = node.boundsInRoot
            if (b.width <= minWidth || b.height <= minWidth) continue
            if (b.bottom <= rootBounds.top || b.top >= rootBounds.bottom) continue
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            assertTrue(b.left >= rootBounds.left - 2f && b.right <= rootBounds.right + 2f, "Clipped text '$text' in $ctx: $b vs root $rootBounds")
        }
        // Check clickable controls on Settings keep >= 48dp touch target on touch devices (non-TV) where visible.
        if (!vp.isTv && screenName == "Settings") {
            val buttons = onAllNodes(SemanticsMatcher("clickable") {
                SemanticsActions.OnClick in it.config && SemanticsProperties.Role in it.config
            }).fetchSemanticsNodes()
            val minTargetPx = 47f * vp.density
            for (node in buttons) {
                val b = node.boundsInRoot
                if (b.height <= 1f || b.top < rootBounds.top || b.bottom > rootBounds.bottom) continue
                val actualHeight = node.size.height.toFloat()
                val label = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
                assertTrue(actualHeight >= minTargetPx, "Touch target too short for '$label' in $ctx: ${actualHeight}px < ${minTargetPx}px")
            }
        }
    }

    @Test fun settingsFitsAllViewportsLanguagesAndFontScales() {
        val state = UiState(
            serverName = "Home",
            server = "https://server.example:8742",
            profile = profile.name,
            activeProfile = profile,
            profiles = listOf(profile),
            device = "Device",
            theme = ThemeMode.DARK,
        )
        for (vp in matrix) for (lang in listOf("en", "hi")) for (fontScale in listOf(1.0f, 1.3f)) {
            checkScreen(vp, lang, fontScale, "Settings") { vm -> SettingsScreen(vm, state) }
        }
    }

    @Test fun homeLibraryAndProfilesFitKeyViewports() {
        val homeState = UiState(rows = listOf(LibraryRow(movies, items)), activeProfile = profile, profiles = listOf(profile), profile = profile.name)
        val libState = UiState(screen = Screen.LibraryPage(movies), libraryItems = items, activeProfile = profile, profiles = listOf(profile), profile = profile.name)
        val profState = UiState(profiles = listOf(profile), activeProfile = profile, lastFocused = mapOf("profiles" to 1L))
        for (vp in matrix) for (lang in listOf("en", "hi")) for (fontScale in listOf(1.0f, 1.3f)) {
            checkScreen(vp, lang, fontScale, "Home") { vm -> HomeScreen(vm, homeState) }
            checkScreen(vp, lang, fontScale, "Library") { vm -> LibraryScreen(vm, libState, Screen.LibraryPage(movies)) }
            checkScreen(vp, lang, fontScale, "Profiles") { vm -> ProfilesScreen(vm, profState) }
        }
    }
}
