package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.settings.LayoutMode
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.ItemListRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesGroup
import com.ks.streamflix.client.ui.SeriesListRow
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.wallPositionLabel
import com.ks.utility.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ListAndCachedFieldsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun inventedMovie(id: Long, name: String, year: Int = 2026) = Item(
        id = id,
        libraryId = 1L,
        kind = ItemKind.MOVIE,
        title = name,
        year = year,
        size = 4_200_000_000L,
        container = "mkv",
        available = true,
        displayTitle = name,
        durationMs = 8_460_000L,
        rating = 6.3,
        genres = listOf("Drama", "Action", "Thriller"),
        plotLine = "A coastal mystery unfolds over one stormy night near the harbor.",
    )

    @Test fun tvListFitsSixWholeRowsInside960x540() = runDesktopComposeUiTest(1920, 1080) {
        val lib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 8)
        val movies = (1..8).map { i -> inventedMovie(i.toLong(), "Amber Horizon $i") }
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(
            screen = Screen.LibraryPage(lib),
            libraryItems = movies,
            layout = LayoutMode.List,
            busy = false,
        )
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().padding(PaddingValues(horizontal = 48.dp, vertical = 27.dp))) {
                                LibraryScreen(vm, state, Screen.LibraryPage(lib))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()

        val listBounds = onNodeWithTag("libraryList").fetchSemanticsNode().boundsInRoot
        for (i in 1..6) {
            val rowNode = onNode(hasClickAction() and hasText("Amber Horizon $i", substring = true)).fetchSemanticsNode()
            val b = rowNode.boundsInRoot
            assertTrue(
                b.top >= listBounds.top - 1f && b.bottom <= listBounds.bottom + 1f,
                "Row $i (${b.top}..${b.bottom}) must fit completely inside TV list viewport (${listBounds.top}..${listBounds.bottom})",
            )
        }
    }

    @Test fun movieListRowShowsCachedMetaWithoutContainerOrFileSize() = runDesktopComposeUiTest(1920, 1080) {
        val movie = inventedMovie(10L, "Cedar Bridge")
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            ItemListRow(movie) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Cedar Bridge").assertExists()
        onNodeWithText("2026 · 2 h 21 min · ★ 6.3 · Drama, Action").assertExists()
        onNodeWithText("A coastal mystery unfolds", substring = true).assertExists()
        assertTrue(onAllNodesWithText("MKV", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithText("GB", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithText("Thriller", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun movieListRowWithNullCachedFieldsMatchesOldServer() = runDesktopComposeUiTest(1920, 1080) {
        val oldServerMovie = Item(
            id = 11L,
            libraryId = 1L,
            kind = ItemKind.MOVIE,
            title = "Quiet Lantern",
            year = 2025,
            size = 2_000_000_000L,
            container = "mp4",
            available = true,
        )
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            ItemListRow(oldServerMovie) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Quiet Lantern").assertExists()
        onNodeWithText("2025").assertExists()
        assertTrue(onAllNodesWithText("null", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithText("·", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithText("MP4", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodesWithText("GB", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun seriesListRowShowsSeasonsEpisodesAndGenres() = runDesktopComposeUiTest(1920, 1080) {
        val episodes = listOf(
            Item(21L, 2L, ItemKind.EPISODE, "Pilot", 2024, "Copper Tide", 1, 1, 100L, "mkv", genres = listOf("Drama", "Mystery")),
            Item(22L, 2L, ItemKind.EPISODE, "Second", 2024, "Copper Tide", 1, 2, 100L, "mkv"),
            Item(23L, 2L, ItemKind.EPISODE, "Return", 2025, "Copper Tide", 2, 1, 100L, "mkv"),
            Item(24L, 2L, ItemKind.EPISODE, "Final", 2026, "Copper Tide", 3, 1, 100L, "mkv"),
        )
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            SeriesListRow(SeriesGroup("Copper Tide", episodes)) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Copper Tide").assertExists()
        onNodeWithText("3 seasons · 4 episodes · Drama, Mystery").assertExists()
    }

    @Test fun tvWallPositionIndicatorShowsOnlyWhileCardFocusedAndHasEmptySemantics() = runDesktopComposeUiTest(1920, 1080) {
        val lib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 20)
        val movies = (1..20).map { i -> inventedMovie(i.toLong(), "Horizon ${i.toString().padStart(2, '0')}") }
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(
            screen = Screen.LibraryPage(lib),
            libraryItems = movies,
            layout = LayoutMode.Grid,
            busy = false,
        )
        var enLabel = ""
        var hiLabel = ""
        var focusManager: FocusManager? = null
        setContent {
            ProvideLanguage("en") { enLabel = wallPositionLabel(10, 20) }
            ProvideLanguage("hi") { hiLabel = wallPositionLabel(10, 20) }
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            focusManager = LocalFocusManager.current
                            Box(Modifier.fillMaxSize().padding(PaddingValues(horizontal = 48.dp, vertical = 27.dp))) {
                                LibraryScreen(vm, state, Screen.LibraryPage(lib))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals("10 of 20", enLabel)
        assertEquals("20 में से 10", hiLabel)

        // Initially first card is focused -> indicator visible, but text is hidden from TalkBack semantics.
        val indicatorNode = onNodeWithTag("wallPositionIndicator").fetchSemanticsNode()
        assertTrue(
            indicatorNode.config.getOrElseNullable(SemanticsProperties.Text) { null }.isNullOrEmpty(),
            "Position indicator must expose no text to TalkBack",
        )
        assertTrue(
            indicatorNode.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }.isNullOrEmpty(),
            "Position indicator must expose no contentDescription to TalkBack",
        )
        assertTrue(
            onAllNodesWithText("1 of 20").fetchSemanticsNodes().isEmpty(),
            "TalkBack must never see '1 of 20' in semantics tree",
        )

        // Moving focus up to the header chips hides the position indicator.
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Up) }
        waitForIdle()
        val anyChipFocused = listOf("Title", "Recent", "Unwatched", "Grid", "List").any { label ->
            onAllNodes(hasClickAction() and hasText(label) and androidx.compose.ui.test.isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(anyChipFocused, "Expected focus to move onto a header chip after pressing Up from first card")
        onNodeWithTag("wallPositionIndicator").assertDoesNotExist()
    }
}
