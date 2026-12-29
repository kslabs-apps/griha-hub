package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.SubtitleTrack
import com.ks.streamflix.client.plugin.pickDefaultSubtitle
import com.ks.streamflix.client.plugin.subtitleDisplayNames
import com.ks.streamflix.client.settings.LayoutMode
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.ItemCard
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect

/**
 * Tests covering Spec 57 repairs (B1, B2, B3 client, B5a, B5c).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Spec57RepairsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    // B1: First visit to any library on TV focuses the first card in both Grid and List modes.
    @Test fun libraryFirstVisitOnTvFocusesFirstCardInGridAndList() {
        val cases: List<Pair<Library, List<Item>>> = listOf(
            Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 2) to listOf(
                Item(10L, 1L, ItemKind.MOVIE, "Alpha Film", 2024, null, null, null, 1_000L, "mp4", true),
                Item(11L, 1L, ItemKind.MOVIE, "Beta Film", 2025, null, null, null, 1_000L, "mp4", true),
            ),
            Library(2L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 2) to listOf(
                Item(20L, 2L, ItemKind.EPISODE, "Pilot", 2024, "Alpha Show", 1, 1, 1_000L, "mkv", true),
                Item(21L, 2L, ItemKind.EPISODE, "Start", 2024, "Beta Show", 1, 1, 1_000L, "mkv", true),
            ),
            Library(3L, "Music Videos", LibraryKind.MUSIC_VIDEOS, emptyList(), itemCount = 1) to listOf(
                Item(30L, 3L, ItemKind.MUSIC_VIDEO, "Alpha Song Video", 2023, null, null, null, 1_000L, "mp4", true),
            ),
            Library(4L, "Documents", LibraryKind.DOCUMENTS, emptyList(), itemCount = 1) to listOf(
                Item(40L, 4L, ItemKind.DOCUMENT, "Alpha Notes", null, null, null, null, 500L, "pdf", true),
            ),
        )
        for ((lib, items) in cases) for (layout in listOf(LayoutMode.Grid, LayoutMode.List)) {
            runDesktopComposeUiTest(1920, 1080) {
                val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
                val state = UiState(screen = Screen.LibraryPage(lib), libraryItems = items, layout = layout, lastFocused = emptyMap(), busy = false)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en") {
                        ProvideLanguage("en") {
                            StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                    LibraryScreen(vm, state, Screen.LibraryPage(lib))
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val expected = when (lib.kind) {
                    LibraryKind.SHOWS -> "Alpha Show"
                    else -> items.first().title
                }
                // On TV the top wallSelectedBar also shows the selected title, so match the clickable card/row node.
                onNode(hasClickAction() and hasText(expected, substring = true)).assertIsFocused()
            }
        }
    }

    // B2: Tall document preview (dark text at top, white middle/bottom) aligns to top so top ink stays visible.
    @Test fun documentPreviewAlignsToTopInsteadOfMiddleCrop() {
        val docBitmap = Bitmap().apply {
            allocPixels(ImageInfo.makeN32(200, 600, ColorAlphaType.PREMUL))
            val c = org.jetbrains.skia.Canvas(this)
            c.clear(org.jetbrains.skia.Color.makeRGB(255, 255, 255))
            val paint = org.jetbrains.skia.Paint().apply { color = org.jetbrains.skia.Color.makeRGB(10, 10, 10) }
            // Dark ink strictly in the top 1/3 (y = 0..200); middle/bottom (200..600) pure white.
            c.drawRect(Rect.makeLTRB(0f, 0f, 200f, 200f), paint)
        }.asComposeImageBitmap()
        val doc = Item(99L, 4L, ItemKind.DOCUMENT, "Top Text", null, null, null, null, 12_000L, "pdf", true)
        var darkPixels = 0
        runDesktopComposeUiTest(300, 400) {
            setContent {
                StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                    CompositionLocalProvider(LocalCardImage provides { _, _ -> docBitmap }) {
                        Box(Modifier.width(160.dp)) { ItemCard(doc) {} }
                    }
                }
            }
            waitForIdle()
            val skia = onRoot().captureToImage().asSkiaBitmap()
            for (y in 10 until 120 step 4) {
                for (x in 20 until 140 step 4) {
                    val col = skia.getColor(x, y)
                    val r = (col shr 16) and 0xFF
                    val g = (col shr 8) and 0xFF
                    val b = col and 0xFF
                    if (r < 40 && g < 40 && b < 40) darkPixels++
                }
            }
        }
        assertTrue(darkPixels > 100, "document preview must show top ink (found only $darkPixels dark pixels)")
    }

    // B3 (client): pickDefaultSubtitle prefers full track over fewLines track; labels show "(few lines)".
    @Test fun clientSubtitleSelectionSkipsFewLinesAndLabelsIt() {
        val tracks = listOf(
            SubtitleTrack("stream-1", "hi", "Hindi (few lines)", default = false, path = "/a.vtt", lineCount = 4, fewLines = true),
            SubtitleTrack("stream-2", "hi", "Hindi", default = true, path = "/b.vtt", lineCount = 891, fewLines = false),
        )
        assertEquals("stream-2", pickDefaultSubtitle(tracks)?.id)
        val namesEn = subtitleDisplayNames(tracks, "Track %n%", "%n% (few lines)")
        assertEquals(listOf("Hindi (few lines)", "Hindi"), namesEn)
        val namesHi = subtitleDisplayNames(tracks, "ट्रैक %n%", "%n% (कम लाइनें)")
        assertTrue(namesHi[0].endsWith("(कम लाइनें)"))

        // Even if an older server left default=true on the fewLines track, client still prefers the non-fewLines forced/default track.
        val legacyTracks = listOf(
            SubtitleTrack("stream-1", "hi", "Hindi (few lines)", default = true, path = "/a.vtt", fewLines = true),
            SubtitleTrack("stream-2", "hi", "Hindi", default = false, forced = true, path = "/b.vtt", fewLines = false),
        )
        assertEquals("stream-2", pickDefaultSubtitle(legacyTracks)?.id)
    }

    // B5(a): Loose episode with null season & episode hides "Season 0, episode 0" and dead Prev/Next buttons.
    @Test fun unnumberedEpisodeHidesSeasonZeroAndDeadButtons() = runDesktopComposeUiTest(1920, 1080) {
        val loose = Item(77L, 2L, ItemKind.EPISODE, "Standalone Special", null, null, null, null, 900_000L, "mkv", true)
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Detail(loose), watched = false, previousEpisode = null, nextEpisode = null, busy = false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            DetailScreen(vm, state, loose)
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertTrue(onAllNodesWithText("Standalone Special").fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, onAllNodesWithText("Season 0, episode 0", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Previous episode").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Next episode").fetchSemanticsNodes().size)
    }

    // B5(c): Movies library containing episode items groups them into a Series card alongside movies.
    @Test fun moviesLibraryGroupsEpisodeItemsIntoSeriesCard() = runDesktopComposeUiTest(1920, 1080) {
        val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 3)
        val items = listOf(
            Item(1L, 1L, ItemKind.MOVIE, "Solo Movie", 2024, null, null, null, 1_000L, "mp4", true),
            Item(2L, 1L, ItemKind.EPISODE, "Ep One", 2024, "Harbor Lights", 1, 1, 1_000L, "mkv", true),
            Item(3L, 1L, ItemKind.EPISODE, "Ep Two", 2024, "Harbor Lights", 1, 2, 1_000L, "mkv", true),
        )
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = items, busy = false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            LibraryScreen(vm, state, Screen.LibraryPage(moviesLib))
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Solo Movie").assertIsDisplayed()
        onNodeWithText("Harbor Lights").assertIsDisplayed()
        onNodeWithText("2 episodes").assertIsDisplayed()
        onNodeWithText("Movies · 2 films").assertIsDisplayed()
        // Clicking the grouped series card records focus on its first episode (id=2).
        onNodeWithText("Harbor Lights").performClick()
        waitForIdle()
        assertEquals(2L, vm.state.value.lastFocused["library-1"])
    }
}
