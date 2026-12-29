package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardLogo
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Tests for Page 59 B1: TV DetailScreen focus must land on Play/Resume even when
 * title logo, details, or mediaInfo arrive late, and must never jump back once the user moves.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class B1DetailFocusTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun solidLogo(): ImageBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(240, 80, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(this)
        c.clear(org.jetbrains.skia.Color.makeARGB(255, 240, 220, 140))
    }.asComposeImageBitmap()

    @Test fun tvFilmDetailFocusesPlayWhenLogoAndDetailsArriveLate() = runDesktopComposeUiTest(1920, 1080) {
        val film = Item(501L, 1L, ItemKind.MOVIE, "Aurora Drift", 2024, null, null, null, 1_500_000_000L, "mkv", true)
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val logoReady = CompletableDeferred<ImageBitmap?>()
        var details by mutableStateOf<ItemDetails?>(null)
        var mediaInfo by mutableStateOf<MediaInfo?>(null)
        val state = UiState(screen = Screen.Detail(film), resumeMs = null, watched = false, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardLogo provides { _, _ -> logoReady.await() },
                LocalItemDetails provides { id -> details?.takeIf { it.itemId == id } },
                LocalItemMediaInfo provides { id -> mediaInfo?.takeIf { it.itemId == id } },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) {
                                DetailScreen(vm, state, film)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Play")).assertIsFocused()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsNotFocused()

        // Simulate late arrival of title logo, details (with hasLogo = true), and media info.
        details = ItemDetails(
            itemId = film.id,
            title = "Aurora Drift",
            plot = "A late-arriving summary that pushes controls vertically on the TV detail page.",
            genres = listOf("Sci-Fi", "Drama"),
            rating = 8.1,
            images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
            hasLogo = true,
            sources = listOf("tmdb"),
        )
        mediaInfo = MediaInfo(
            itemId = film.id,
            durationMs = 7_200_000L,
            video = VideoStream("hevc", 3840, 2160, 24.0, hdr = true),
            audio = emptyList(),
            subtitles = emptyList(),
        )
        logoReady.complete(solidLogo())
        waitForIdle()

        onNode(hasClickAction() and hasText("Play")).assertIsFocused()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsNotFocused()
    }

    @Test fun tvFilmDetailDoesNotJumpBackToPlayAfterUserMovesFocus() = runDesktopComposeUiTest(1920, 1080) {
        val film = Item(502L, 1L, ItemKind.MOVIE, "Lantern Cove", 2025, null, null, null, 1_200_000_000L, "mp4", true)
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val logoReady = CompletableDeferred<ImageBitmap?>()
        var details by mutableStateOf<ItemDetails?>(null)
        var uiState by mutableStateOf(UiState(screen = Screen.Detail(film), resumeMs = null, watched = false, busy = false))

        var focusManager: FocusManager? = null
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardLogo provides { _, _ -> logoReady.await() },
                LocalItemDetails provides { id -> details?.takeIf { it.itemId == id } },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            focusManager = LocalFocusManager.current
                            DetailScreen(vm, uiState, film)
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Play")).assertIsFocused()

        // Simulate Android TV D-pad Right: delivers DirectionRight to onPreviewKeyEvent, then platform moves focus.
        onNode(hasClickAction() and hasText("Play")).performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Right) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Watched")).assertIsFocused()

        // Now logo and details arrive late — focus must NOT jump back to Play!
        details = ItemDetails(
            itemId = film.id,
            title = "Lantern Cove",
            plot = "Late details arriving after the owner already moved focus.",
            genres = listOf("Drama"),
            rating = 7.4,
            images = listOf(ImageKind.LOGO),
            hasLogo = true,
            sources = listOf("tmdb"),
        )
        logoReady.complete(solidLogo())
        waitForIdle()
        onNode(hasClickAction() and hasText("Watched")).assertIsFocused()

        // Now resumeMs arrives late — focus must STILL stay on Watched!
        uiState = uiState.copy(resumeMs = 42_000L)
        waitForIdle()

        val focusedNodes = onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
            .joinToString("; ") { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.toString() ?: n.id.toString() }
        kotlin.test.assertTrue(
            onAllNodes(hasClickAction() and hasText("Watched") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty(),
            "Expected Watched to stay focused after resumeMs, actually focused: [$focusedNodes]",
        )
    }

    @Test fun tvSeriesScreenFocusesFirstEpisodeAndRespectsUserMove() = runDesktopComposeUiTest(1920, 1080) {
        val lib = Library(2L, "TV Shows", LibraryKind.SHOWS, emptyList(), itemCount = 2)
        val eps = listOf(
            Item(601L, 2L, ItemKind.EPISODE, "First Dawn", 2025, "Shadow Cipher", 1, 1, 500_000_000L, "mkv", true),
            Item(602L, 2L, ItemKind.EPISODE, "Second Dusk", 2025, "Shadow Cipher", 1, 2, 500_000_000L, "mkv", true),
        )
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        var uiState by mutableStateOf(UiState(screen = Screen.Series(lib, "Shadow Cipher"), libraryItems = emptyList(), busy = true))

        var focusManager: FocusManager? = null
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            focusManager = LocalFocusManager.current
                            SeriesScreen(vm, uiState, Screen.Series(lib, "Shadow Cipher"))
                        }
                    }
                }
            }
        }
        waitForIdle()

        // Episodes arrive after initial frame.
        uiState = uiState.copy(libraryItems = eps, busy = false)
        waitForIdle()
        onNode(hasClickAction() and hasText("First Dawn", substring = true)).assertIsFocused()

        // Simulate Android TV D-pad Up: delivers DirectionUp to onPreviewKeyEvent, then platform moves focus.
        onNode(hasClickAction() and hasText("First Dawn", substring = true)).performKeyInput { pressKey(Key.DirectionUp) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Up) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsFocused()

        // Subsequent recomposition (e.g. a refreshed episode list) must NOT yank focus back to the episode.
        uiState = uiState.copy(libraryItems = eps.map { it.copy(size = it.size + 1) })
        waitForIdle()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsFocused()
    }
}
