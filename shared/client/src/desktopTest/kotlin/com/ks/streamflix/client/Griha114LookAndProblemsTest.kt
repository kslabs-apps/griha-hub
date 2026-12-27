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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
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
import com.ks.streamflix.api.ProblemEntry
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.api.formatProblemDetails
import com.ks.streamflix.api.formatProblemSummary
import com.ks.streamflix.client.plugin.SearchPage
import com.ks.streamflix.client.plugin.SearchPlugin
import com.ks.streamflix.client.problems.ProblemsListPage
import com.ks.streamflix.client.problems.ReportProblemForm
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.ItemCard
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * Verifies Griha Hub 1.14.0 G4 + G3 screens (zero Delete, My Media first, List & Recent kept,
 * plain-word problem list with technical line strictly behind "Details", exact privacy copy,
 * zero layout jump when posters arrive) and optionally saves real Compose PNGs to
 * `KS_GRIHA_114_SHOTS`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Griha114LookAndProblemsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()
    private val shotsDir = System.getenv("KS_GRIHA_114_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File)

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 5)
    private val seriesLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 1)
    private val songsLib = Library(3L, "Songs", LibraryKind.SONGS, emptyList(), itemCount = 1)
    private val sampleMovies = listOf(
        Item(10L, 1L, ItemKind.MOVIE, "River Light", 2024, null, null, null, 3_900_000_000L, "mkv", available = true),
        Item(11L, 1L, ItemKind.MOVIE, "Paper Kite", 2025, null, null, null, 2_400_000_000L, "mkv", available = true),
        Item(12L, 1L, ItemKind.MOVIE, "Desert Lantern", 2022, null, null, null, 1_900_000_000L, "mp4", available = true),
        Item(13L, 1L, ItemKind.MOVIE, "Monsoon Express", 2023, null, null, null, 2_100_000_000L, "mp4", available = true),
        Item(14L, 1L, ItemKind.MOVIE, "Winter Signal", 2024, null, null, null, 3_100_000_000L, "mkv", available = true),
    )
    private val sampleRows = listOf(
        LibraryRow(moviesLib, sampleMovies),
        LibraryRow(seriesLib, listOf(Item(20L, 2L, ItemKind.EPISODE, "Low Tide", 2024, "Cloud Harbor", 1, 2, 900_000_000L, "mkv", available = true))),
        LibraryRow(songsLib, listOf(Item(30L, 3L, ItemKind.SONG, "Morning Raga", 2023, null, null, null, 32_000_000L, "flac", available = true))),
    )
    private val sampleProgress = mapOf(10L to 0.25f, 11L to 0.14f, 14L to 0.42f)
    private val sampleWatched = setOf(12L, 13L)
    private val sampleProblems = listOf(
        ProblemEntry(
            id = "p-1",
            createdAt = 1_700_000_000_000L,
            kind = ProblemKind.ANNOYING,
            tvChoice = TvProblemChoice.STOPS_OR_STUTTERS,
            summary = formatProblemSummary(ProblemKind.ANNOYING, TvProblemChoice.STOPS_OR_STUTTERS, "4k", 14, null, null, null, null, "1.14.0", "tv"),
            details = formatProblemDetails(ProblemKind.ANNOYING, TvProblemChoice.STOPS_OR_STUTTERS, "hevc", "4k", "converted", 412, null, 1, 14, null, null, null, "1.14.0", "1.14.0", "tv"),
            deviceName = "Living Room TV",
            deviceKind = "tv",
            appVersion = "1.14.0",
            ownerUserId = 1,
        ),
        ProblemEntry(
            id = "p-2",
            createdAt = 1_699_996_400_000L,
            kind = ProblemKind.CANNOT_USE,
            summary = formatProblemSummary(ProblemKind.AUTO_PLAYBACK_FAILED, null, null, null, null, "audio", null, null, "1.14.0", "phone"),
            details = formatProblemDetails(ProblemKind.AUTO_PLAYBACK_FAILED, null, "ac3", null, null, null, null, null, null, 0, "audio", "decode_error", "1.14.0", "1.14.0", "phone"),
            note = "Stopped right when subtitles turned on.",
            deviceName = "Family Phone",
            deviceKind = "phone",
            appVersion = "1.14.0",
            ownerUserId = 1,
        ),
    )

    private fun solidPoster(r: Int, g: Int, b: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(160, 240, ColorAlphaType.PREMUL))
        org.jetbrains.skia.Canvas(bmp).clear(org.jetbrains.skia.Color.makeRGB(r, g, b))
        return bmp.asComposeImageBitmap()
    }

    private fun savePng(name: String, img: ImageBitmap) {
        val dir = shotsDir ?: return
        dir.mkdirs()
        val data = Image.makeFromBitmap(img.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG, 100) ?: return
        File(dir, "$name.png").writeBytes(data.bytes)
    }

    @Composable
    private fun Harness(isTv: Boolean, density: Float, mode: ThemeMode, lang: String, content: @Composable () -> Unit) {
        val posterMap = mapOf(
            10L to solidPoster(29, 78, 216),
            11L to solidPoster(15, 118, 110),
            12L to solidPoster(109, 40, 217),
            13L to solidPoster(180, 83, 9),
            14L to solidPoster(159, 18, 57),
            20L to solidPoster(136, 19, 55),
        )
        CompositionLocalProvider(LocalDensity provides Density(density), LocalAppLanguage provides lang) {
            ProvideLanguage(lang) {
                StreamflixTheme(isTv = isTv, mode = mode) {
                    CompositionLocalProvider(
                        LocalIsTv provides isTv,
                        LocalCardImage provides { item, _ -> posterMap[item.id] },
                        LocalCardProgress provides { id -> sampleProgress[id] },
                        LocalCardWatched provides { id -> id in sampleWatched },
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            val pad = if (isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
                            Box(Modifier.fillMaxSize().padding(pad)) { content() }
                        }
                    }
                }
            }
        }
    }

    private data class Shot(val name: String, val w: Int, val h: Int, val density: Float, val isTv: Boolean, val mode: ThemeMode, val lang: String)

    @Test fun homeLibraryFilmSearchKeepApprovedRulesAndRenderShots() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin())))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin())))
        val homeState = UiState(screen = Screen.Home, serverName = "Home", rows = sampleRows, busy = false)
        val libState = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = sampleMovies, busy = false)
        val filmState = UiState(screen = Screen.Detail(sampleMovies.first()), resumeMs = 1_468_000L, watched = false, busy = false)

        // 1. Home (TV at 2x = 960x540dp sofa-readable; Desktop 1440x900; Phone 411x891)
        listOf(
            Shot("home-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("home-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Shot("home-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Shot("home-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("home-desktop-en-light", 1440, 900, 1f, false, ThemeMode.LIGHT, "en"),
            Shot("home-phone-en-dark", 411, 891, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { HomeScreen(if (s.isTv) tvVm else deskVm, homeState) } }
                waitForIdle()
                onNodeWithText(if (s.lang == "hi") "मेरा मीडिया" else "My Media").assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // 2. Library (List + Recent MUST stay; ZERO Delete!)
        listOf(
            Shot("library-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("library-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("library-phone-en-dark", 411, 891, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { LibraryScreen(if (s.isTv) tvVm else deskVm, libState, Screen.LibraryPage(moviesLib)) } }
                waitForIdle()
                onNodeWithText("Recent").assertIsDisplayed()
                onNodeWithText("List").assertIsDisplayed()
                assertEquals(0, onAllNodesWithText("Delete").fetchSemanticsNodes().size)
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // 3. Film page (poster + hero + Resume + Start over, ZERO Delete!)
        listOf(
            Shot("film-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("film-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Shot("film-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Shot("film-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("film-desktop-en-light", 1440, 900, 1f, false, ThemeMode.LIGHT, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { DetailScreen(if (s.isTv) tvVm else deskVm, filmState, sampleMovies.first()) } }
                waitForIdle()
                assertEquals(0, onAllNodesWithText("Delete").fetchSemanticsNodes().size)
                assertEquals(0, onAllNodesWithText("हटाएं").fetchSemanticsNodes().size)
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // 4. Search pre-typing browse chips
        listOf(
            Shot("search-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("search-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { SearchPage().Content(if (s.isTv) tvVm else deskVm, homeState) } }
                waitForIdle()
                onNodeWithText("Browse libraries").assertIsDisplayed()
                onNodeWithText("Suggested").assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }

    @Test fun g3ReportAndProblemsListHonorAllThreeClaudeChanges() {
        val privacyCopy = "Titles and names are never recorded by themselves. Your own sentence is saved as you write it."
        listOf(
            Shot("problems-report-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("problems-report-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("problems-report-phone-en-dark", 411, 891, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { ReportProblemForm(s.isTv, { _, _, _ -> }, {}) } }
                waitForIdle()
                onNodeWithText("Report a problem").assertIsDisplayed()
                onNodeWithText(privacyCopy).assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }

        runDesktopComposeUiTest(width = 1280, height = 800) {
            setContent {
                Harness(false, 1f, ThemeMode.DARK, "en") {
                    ProblemsListPage(sampleProblems, enabled = true, usedBytes = 1_240_000L, onToggleEnabled = {}, onDeleteOne = {}, onDeleteAll = {})
                }
            }
            waitForIdle()
            onNodeWithText("Problems and ideas").assertIsDisplayed()
            onNodeWithText("Stopped or stuttered, 4K film, 14 pictures lost").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("dropped=14", substring = true).fetchSemanticsNodes().size)
            savePng("problems-list-desktop-en-dark", onRoot().captureToImage())

            // Clicking Details reveals the technical line
            onAllNodesWithText("Details ▸")[0].performClick()
            waitForIdle()
            assertEquals(1, onAllNodesWithText("dropped=14", substring = true).fetchSemanticsNodes().size)
        }
    }

    @Test fun posterArrivalCausesZeroLayoutJump() {
        val item = sampleMovies.first()
        var beforeHeight = 0f
        var afterHeight = 0f
        runDesktopComposeUiTest(width = 400, height = 500) {
            setContent {
                StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                    CompositionLocalProvider(LocalCardImage provides { _, _ -> null }) {
                        ItemCard(item) {}
                    }
                }
            }
            waitForIdle()
            beforeHeight = onRoot().getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        }
        runDesktopComposeUiTest(width = 400, height = 500) {
            setContent {
                StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                    CompositionLocalProvider(
                        LocalCardImage provides { _, _ -> solidPoster(29, 78, 216) },
                        LocalCardProgress provides { 0.4f },
                        LocalCardWatched provides { true },
                    ) {
                        ItemCard(item) {}
                    }
                }
            }
            waitForIdle()
            afterHeight = onRoot().getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        }
        assertEquals(beforeHeight, afterHeight, "card height must not jump when poster/progress/badge arrive")
    }
}
