package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.plugin.AppUpdatePlugin
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.PlaybackMarksPlugin
import com.ks.utility.appupdate.ui.AppUpdates
import com.ks.utility.appupdate.ui.UpdateStep
import com.ks.utility.appupdate.ui.UpdatesState
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.ProfilesScreen
import com.ks.streamflix.client.ui.SettingsScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * Pictures of "Who's watching?" and Settings at the sizes of D73, to be looked at. Written to the build folder;
 * with KS_SCREENSHOTS set to a folder (specs/d73-screenshots), there.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class D73ScreenshotsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()
    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private class Size(val name: String, val width: Int, val height: Int, val density: Float, val isTv: Boolean)

    private val sizes = listOf(
        Size("phone-411x891", 411, 891, 1f, false),
        Size("tablet-1280x800", 1280, 800, 1f, false),
        Size("desktop-1440x900", 1440, 900, 1f, false),
        Size("tv-960x540@2x", 1920, 1080, 2f, true),
    )

    private val profiles = listOf(
        Profile(1, "Ravi", pin = true, owner = true, avatar = "preset:indigo", displayNames = mapOf("hi" to "रवि", "sa" to "रविः")),
        Profile(2, "Meera", avatar = "preset:coral", displayNames = mapOf("hi" to "मीरा", "sa" to "मीरा")),
        Profile(3, "Kiran", kids = true, avatar = "preset:teal", displayNames = mapOf("hi" to "किरण")),
        Profile(4, "Asha", pin = true, displayNames = mapOf("hi" to "आशा")),
        Profile(5, "Guest", displayNames = mapOf("hi" to "मेहमान")),
    )

    private class Updater : AppUpdates {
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

    private fun shoot(
        size: Size,
        language: String,
        name: String,
        plugins: List<ClientPlugin>,
        theme: ThemeMode = ThemeMode.DARK,
        fontScale: Float = 1f,
        suffix: String = "",
        content: @Composable (AppViewModel) -> Unit,
    ) =
        runDesktopComposeUiTest(size.width, size.height) {
            val vm = apps.keep(AppViewModel(if (size.isTv) TvHost() else LocalNetworkHost(), plugins))
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(size.density, fontScale), LocalAppLanguage provides language) {
                    ProvideLanguage(language) {
                        StreamflixTheme(size.isTv, theme) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                Box(Modifier.fillMaxSize().padding(if (size.isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp))) {
                                    content(vm)
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val folder = File(System.getenv("KS_SCREENSHOTS") ?: "build/d73-screenshots").apply { mkdirs() }
            val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!
            File(folder, "$name-${size.name}-$language$suffix.png").writeBytes(png.bytes)
        }

    @Test fun pictures() {
        val extraMatrix = System.getenv("KS_SETTINGS_MATRIX") == "1"
        for (size in sizes) for (language in listOf("en", "hi")) {
            shoot(size, language, "profiles", emptyList()) { vm ->
                ProfilesScreen(vm, UiState(profiles = profiles, activeProfile = profiles[0], lastFocused = mapOf("profiles" to 1L)))
            }
            shoot(size, language, "settings", listOf(PlaybackMarksPlugin(enabled = true), AppUpdatePlugin(Updater()))) { vm ->
                SettingsScreen(vm, UiState(serverName = "Home", server = "https://server.example:8742", profile = "Ravi", activeProfile = profiles[0], profiles = profiles, device = "Living room", theme = ThemeMode.DARK))
            }
            if (extraMatrix) {
                shoot(size, language, "settings", listOf(PlaybackMarksPlugin(enabled = true), AppUpdatePlugin(Updater())), theme = ThemeMode.LIGHT, suffix = "-light") { vm ->
                    SettingsScreen(vm, UiState(serverName = "Home", server = "https://server.example:8742", profile = "Ravi", activeProfile = profiles[0], profiles = profiles, device = "Living room", theme = ThemeMode.LIGHT))
                }
                shoot(size, language, "settings", listOf(PlaybackMarksPlugin(enabled = true), AppUpdatePlugin(Updater())), fontScale = 1.3f, suffix = "-fs13") { vm ->
                    SettingsScreen(vm, UiState(serverName = "Home", server = "https://server.example:8742", profile = "Ravi", activeProfile = profiles[0], profiles = profiles, device = "Living room", theme = ThemeMode.DARK))
                }
            }
        }
    }
}
