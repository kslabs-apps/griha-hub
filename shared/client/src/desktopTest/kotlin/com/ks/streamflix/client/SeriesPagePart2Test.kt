package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatchProgress
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.buildSeriesMetaLine
import com.ks.streamflix.client.ui.seriesEpisodeLine1
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Part 2 #14 Series page tests (invented titles only):
 * - TV initial focus lands on Resume/Play and stays there when late details/backdrop arrive.
 * - Returning from an episode (`lastFocused`) selects its season and focuses that episode.
 * - Resume / Play / Play again follows `pickSeriesPlayTarget`.
 * - Clicking "Mark watched" opens the confirmation dialog (Cancel focused first on TV)
 *   and does NOT mark any episode watched until confirmed.
 * - Unnamed episodes show `"Episode 1"` (EN) / `"एपिसोड 1"` (HI), no `"null"`, no lonely `·`.
 * - Meta line omits blanks with no `"null"` and no lonely `·`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class SeriesPagePart2Test {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun solidBackdrop(): ImageBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(640, 360, ColorAlphaType.PREMUL))
        Canvas(this).clear(Color.makeARGB(255, 42, 68, 96))
    }.asComposeImageBitmap()

    private val library = Library(10L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 4)
    private val seriesName = "Harbor Signal"
    private val sampleEpisodes = listOf(
        Item(101L, 10L, ItemKind.EPISODE, "Fog Line", 2025, seriesName, 1, 1, 500_000_000L, "mkv", true, durationMs = 2_700_000L),
        Item(102L, 10L, ItemKind.EPISODE, "Red Buoy", 2025, seriesName, 1, 2, 520_000_000L, "mkv", true, durationMs = 2_820_000L),
        Item(103L, 10L, ItemKind.EPISODE, "Night Pier", 2026, seriesName, 2, 1, 540_000_000L, "mkv", true, durationMs = 2_900_000L),
        Item(104L, 10L, ItemKind.EPISODE, "Breakwater", 2026, seriesName, 2, 2, 510_000_000L, "mkv", true, durationMs = 2_640_000L),
    )

    @Test fun tvInitialFocusLandsOnPlayAndStaysWhenLateDetailsAndBackdropArrive() = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val backdropReady = CompletableDeferred<ImageBitmap?>()
        var details by mutableStateOf<ItemDetails?>(null)
        val requestedBackdropWidths = mutableListOf<Int>()
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardBackdrop provides { _, w ->
                    requestedBackdropWidths += w
                    backdropReady.await()
                },
                LocalItemDetails provides { id -> details?.takeIf { it.itemId == id } },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Play S1 E1")).assertIsFocused()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsNotFocused()
        assertTrue(requestedBackdropWidths.all { it <= 640 }, "Backdrop must be requested at <= 640 px, got $requestedBackdropWidths")

        // Late details and wide backdrop arrive after initial focus.
        details = ItemDetails(
            itemId = sampleEpisodes.first().id,
            title = seriesName,
            plot = "A late-arriving coastal mystery summary that wraps across up to three lines on the TV series screen.",
            genres = listOf("Mystery", "Drama"),
            rating = 8.2,
            images = listOf(ImageKind.POSTER, ImageKind.BACKDROP),
            sources = listOf("tmdb"),
        )
        backdropReady.complete(solidBackdrop())
        waitForIdle()

        onNode(hasClickAction() and hasText("Play S1 E1")).assertIsFocused()
        onNode(hasClickAction() and hasText("Back", substring = true)).assertIsNotFocused()
        val meta = onNodeWithTag("seriesMetaLine").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("")
        assertFalse(meta.contains("null", ignoreCase = true), "Meta line must never show null: $meta")
        assertTrue(meta.contains("2025") && meta.contains("2 seasons") && meta.contains("Mystery, Drama"), "Unexpected meta line: $meta")
    }

    @Test fun tvDownMovesFromPlayToSeasonChipsThenEpisodes() = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)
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
                            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Play S1 E1")).assertIsFocused()

        onNode(hasClickAction() and hasText("Play S1 E1")).performKeyInput { pressKey(Key.DirectionDown) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Down) }
        waitForIdle()
        val focusedChip = onNode(hasClickAction() and hasText("Season ", substring = true) and androidx.compose.ui.test.isFocused())
        focusedChip.assertIsFocused()

        focusedChip.performKeyInput { pressKey(Key.DirectionDown) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Down) }
        waitForIdle()
        onNode(
            hasClickAction() and androidx.compose.ui.test.isFocused() and
                (hasText("Fog Line", substring = true) or hasText("Red Buoy", substring = true)),
        ).assertIsFocused()
    }

    @Test fun returningFromEpisodeFocusesThatEpisodeAndSelectsItsSeason() = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val screenKey = "series-${library.id}-$seriesName"
        val state = UiState(
            screen = Screen.Series(library, seriesName),
            libraryItems = sampleEpisodes,
            lastFocused = mapOf(screenKey to 104L),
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
                            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("2 · Breakwater", substring = true)).assertIsFocused()
        onNode(hasClickAction() and hasText("Play S1 E1")).assertIsNotFocused()
    }

    @Test fun primaryButtonPicksResumeNextAndPlayAgainFromSharedRule() = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        var watchedIds by mutableStateOf(setOf(101L))
        var progressMap by mutableStateOf(mapOf(102L to 0.45f))
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardWatched provides { id -> id in watchedIds },
                LocalCardProgress provides { id -> progressMap[id] },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Resume S1 E2")).assertIsDisplayed()

        // Clear in-progress -> next unwatched is S1 E2.
        progressMap = emptyMap()
        waitForIdle()
        onNode(hasClickAction() and hasText("Play S1 E2")).assertIsDisplayed()

        // Mark all watched -> "Play again" and button flips to "Mark unwatched".
        watchedIds = sampleEpisodes.map { it.id }.toSet()
        waitForIdle()
        onNode(hasClickAction() and hasText("Play again")).assertIsDisplayed()
        onNode(hasClickAction() and hasText("Mark unwatched")).assertIsDisplayed()
    }

    @Test fun markWatchedOpensConfirmationDialogAndWaitsForConfirm() = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val recorded = mutableListOf<Pair<Long, Boolean>>()
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                SeriesScreen(
                                    vm = vm,
                                    state = state,
                                    screen = Screen.Series(library, seriesName),
                                    onSetWatched = { item, watched -> recorded += (item.id to watched) },
                                )
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Mark watched")).performClick()
        waitForIdle()

        // Confirmation dialog is open, Cancel is focused first on TV, and NOTHING was marked yet.
        onNode(hasText("Mark whole series as watched?")).assertIsDisplayed()
        onNode(hasAnyAncestor(isDialog()) and hasClickAction() and hasText("Cancel")).assertIsFocused()
        assertTrue(recorded.isEmpty(), "Episodes must not be marked watched before confirmation: $recorded")

        // Cancel leaves all episodes untouched.
        onNode(hasAnyAncestor(isDialog()) and hasClickAction() and hasText("Cancel")).performClick()
        waitForIdle()
        assertTrue(recorded.isEmpty(), "Cancel must not mark episodes watched: $recorded")

        // Re-open and confirm -> every episode is marked watched.
        onNode(hasClickAction() and hasText("Mark watched")).performClick()
        waitForIdle()
        onNode(hasAnyAncestor(isDialog()) and hasClickAction() and hasText("Mark watched")).performClick()
        waitForIdle()
        assertEquals(sampleEpisodes.map { it.id to true }, recorded)
    }

    @Test fun unnamedEpisodeShowsLocalizedNumberInEnglishAndHindiWithoutNullOrLonelyDot() {
        val unnamed = Item(201L, 10L, ItemKind.EPISODE, "S1 E1", 2025, seriesName, 1, 1, 500_000_000L, "mkv", true)
        val sameAsSeries = Item(202L, 10L, ItemKind.EPISODE, seriesName, 2025, seriesName, 1, 2, 500_000_000L, "mkv", true)
        val nullTitle = Item(203L, 10L, ItemKind.EPISODE, "null", 2025, seriesName, 1, 3, 500_000_000L, "mkv", true)
        val named = Item(204L, 10L, ItemKind.EPISODE, "Morning Tide", 2025, seriesName, 1, 4, 500_000_000L, "mkv", true)

        assertEquals("Episode 1", seriesEpisodeLine1(unnamed, seriesName, "Episode 1"))
        assertEquals("Episode 2", seriesEpisodeLine1(sameAsSeries, seriesName, "Episode 2"))
        assertEquals("Episode 3", seriesEpisodeLine1(nullTitle, seriesName, "Episode 3"))
        assertEquals("4 · Morning Tide", seriesEpisodeLine1(named, seriesName, "Episode 4"))

        // Meta line omits blanks, no "null", no lonely "·".
        assertEquals("", buildSeriesMetaLine(null, null, emptyList()))
        assertEquals("2025", buildSeriesMetaLine(2025, null, listOf("null", "  ")))
        assertEquals("2025 · 2 seasons", buildSeriesMetaLine(2025, "2 seasons", null))
        assertEquals("2025 · 2 seasons · Mystery, Drama", buildSeriesMetaLine(2025, "2 seasons", listOf("Mystery", "Drama")))

        // Hindi rendering on the actual SeriesScreen UI.
        runDesktopComposeUiTest(1920, 1080) {
            val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
            val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = listOf(unnamed), busy = false)
            setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(2f),
                    LocalIsTv provides true,
                    LocalAppLanguage provides "hi",
                ) {
                    ProvideLanguage("hi") {
                        StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                                    SeriesScreen(vm, state, Screen.Series(library, seriesName))
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNode(hasText("एपिसोड 1", substring = true)).assertIsDisplayed()
            val allText = onNode(hasText("एपिसोड 1", substring = true)).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("")
            assertFalse(allText.contains("null", ignoreCase = true))
            assertFalse(allText.contains("·"))
        }
    }

    // ---- R1 red tests: real WatchProgress updatedAt + positionMs through WatchStatePlugin --------

    @Test fun r1_seriesPageResumesMostRecentlyUpdatedStartedEpisodeWithRealPosition() = runDesktopComposeUiTest(1920, 1080) {
        val progressList = com.ks.streamflix.api.ProgressList(
            listOf(
                com.ks.streamflix.api.WatchProgress(102L, positionMs = 120_000L, durationMs = 2_400_000L, watched = false, updatedAt = 1_000L),
                com.ks.streamflix.api.WatchProgress(103L, positionMs = 45_000L, durationMs = 2_400_000L, watched = false, updatedAt = 2_000L),
            ),
        )
        val json = com.ks.streamflix.api.ApiV1.json.encodeToString(com.ks.streamflix.api.ProgressList.serializer(), progressList).encodeToByteArray()
        val transport = object : com.ks.streamflix.client.net.HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?) =
                com.ks.streamflix.client.net.HttpResponse(200, json)
        }
        val client = com.ks.streamflix.client.net.StreamflixClient(transport, "http://127.0.0.1:19999", token = "dev")
        val vm = apps.keep(AppViewModel(TvHost(), listOf(com.ks.streamflix.client.plugin.WatchStatePlugin())))
        kotlinx.coroutines.runBlocking { vm.plugins.watched!!.refreshLibrary(client, library.id) }
        // Confirm real WatchProgress kept exact positionMs and updatedAt (not synthesized from fraction).
        assertEquals(45_000L, vm.plugins.cardWatchProgress?.invoke(103L)?.positionMs)
        assertEquals(2_000L, vm.plugins.cardWatchProgress?.invoke(103L)?.updatedAt)
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardWatched provides { id -> vm.plugins.cardWatched?.invoke(id) == true },
                LocalCardWatchProgress provides { id -> vm.plugins.cardWatchProgress?.invoke(id) },
                LocalCardProgress provides { id -> vm.plugins.cardProgress?.invoke(id) },
                LocalCardRemainingMs provides { id -> vm.plugins.cardRemainingMs?.invoke(id) },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Resume S2 E1")).assertIsDisplayed()
    }

    @Test fun r1_seriesPageOffersNextEpisodeAfterLatestWatched() = runDesktopComposeUiTest(1920, 1080) {
        val eps = listOf(
            Item(301L, 10L, ItemKind.EPISODE, "One", 2025, seriesName, 1, 1, 500_000_000L, "mkv", true),
            Item(302L, 10L, ItemKind.EPISODE, "Two", 2025, seriesName, 1, 2, 500_000_000L, "mkv", true),
            Item(303L, 10L, ItemKind.EPISODE, "Three", 2025, seriesName, 1, 3, 500_000_000L, "mkv", true),
            Item(304L, 10L, ItemKind.EPISODE, "Four", 2025, seriesName, 1, 4, 500_000_000L, "mkv", true),
        )
        val progressList = com.ks.streamflix.api.ProgressList(
            listOf(
                com.ks.streamflix.api.WatchProgress(301L, positionMs = 0L, durationMs = 2_400_000L, watched = true, updatedAt = 1_000L),
                com.ks.streamflix.api.WatchProgress(303L, positionMs = 0L, durationMs = 2_400_000L, watched = true, updatedAt = 3_000L),
            ),
        )
        val json = com.ks.streamflix.api.ApiV1.json.encodeToString(com.ks.streamflix.api.ProgressList.serializer(), progressList).encodeToByteArray()
        val transport = object : com.ks.streamflix.client.net.HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?) =
                com.ks.streamflix.client.net.HttpResponse(200, json)
        }
        val client = com.ks.streamflix.client.net.StreamflixClient(transport, "http://127.0.0.1:19999", token = "dev")
        val vm = apps.keep(AppViewModel(TvHost(), listOf(com.ks.streamflix.client.plugin.WatchStatePlugin())))
        kotlinx.coroutines.runBlocking { vm.plugins.watched!!.refreshLibrary(client, library.id) }
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = eps, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardWatched provides { id -> vm.plugins.cardWatched?.invoke(id) == true },
                LocalCardWatchProgress provides { id -> vm.plugins.cardWatchProgress?.invoke(id) },
                LocalCardProgress provides { id -> vm.plugins.cardProgress?.invoke(id) },
                LocalCardRemainingMs provides { id -> vm.plugins.cardRemainingMs?.invoke(id) },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) {
                                SeriesScreen(vm, state, Screen.Series(library, seriesName))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(hasClickAction() and hasText("Play S1 E4")).assertIsDisplayed()
    }

    // ---- R2, R3, R4, R5, R9 tests ----------------------------------------------------------------

    @Test fun r2_r3_r4_r5_r9_edgeToEdgeSpecialsUnifiedDurationAndFocusTraps() = runDesktopComposeUiTest(1920, 1080) {
        // R3 & R9 unit checks
        val unnumbered = Item(401L, 10L, ItemKind.EPISODE, "Harbor.Special_Cut.mkv", 2025, seriesName, 1, null, 500_000_000L, "mkv", true, durationMs = 13_828_000L)
        assertEquals("Harbor Special Cut", com.ks.streamflix.client.ui.seriesEpisodeLine1(unnumbered, seriesName, ""))
        val genericWithSeriesPrefix = Item(402L, 10L, ItemKind.EPISODE, "Lantern Harbour S02E02", 2025, "Lantern Harbour", 2, 2, 500_000_000L, "mkv", true)
        assertEquals("Episode 2", com.ks.streamflix.client.ui.seriesEpisodeLine1(genericWithSeriesPrefix, "Lantern Harbour", "Episode 2"))

        val special = Item(403L, 10L, ItemKind.EPISODE, "Behind the Light", 2025, seriesName, 0, 1, 300_000_000L, "mkv", true, durationMs = 900_000L)
        val eps = listOf(special) + sampleEpisodes
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = eps, busy = false)
        var focusManager: FocusManager? = null

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardBackdrop provides { _, _ -> solidBackdrop() },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            focusManager = LocalFocusManager.current
                            SeriesScreen(
                                vm = vm,
                                state = state,
                                screen = Screen.Series(library, seriesName),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 27.dp),
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        // R2: backdrop goes all the way to screen edges (0..960 dp), NOT inset inside 48 dp padding!
        val bdBounds = onNode(androidx.compose.ui.test.hasTestTag("seriesBackdropEdgeToEdge"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(bdBounds.left <= 1f && bdBounds.top <= 1f && bdBounds.right >= 1919f, "Backdrop must span edge to edge, got $bdBounds")
        // R4: Specials chip says "Specials", NOT "(1)".
        onNode(hasClickAction() and hasText("Specials")).assertIsDisplayed()
        assertTrue(onAllNodes(hasText("(1)")).fetchSemanticsNodes().isEmpty())
        // R5: episode length uses "45 min" (not "45:00").
        onNode(hasText("45 min")).assertIsDisplayed()
        // R9: Down from Play lands on the selected season chip ("Season 1"), NOT "Specials".
        onNode(hasClickAction() and hasText("Play S1 E1")).performKeyInput { pressKey(Key.DirectionDown) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Down) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Season 1")).assertIsFocused()
        // Right across Season 2 -> Specials -> stays on Specials (does NOT jump up to Mark watched!).
        onNode(hasClickAction() and hasText("Season 1")).performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Right) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Season 2")).assertIsFocused()
        onNode(hasClickAction() and hasText("Season 2")).performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Right) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Specials")).assertIsFocused()
        onNode(hasClickAction() and hasText("Specials")).performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle { focusManager!!.moveFocus(FocusDirection.Right) }
        waitForIdle()
        onNode(hasClickAction() and hasText("Specials")).assertIsFocused()
        onNode(hasClickAction() and hasText("Mark watched")).assertIsNotFocused()
    }

    // ---- T3: buttons do not jump while late details/info/logo load -------------------------------

    private class DesktopSeriesHost : com.ks.streamflix.client.PlatformHost by TvHost() {
        override val isTv = false
    }

    @Test fun t3_seriesPageButtonsDoNotJumpWhenDetailsArrive() = runDesktopComposeUiTest(1440, 900) {
        val vm = apps.keep(AppViewModel(DesktopSeriesHost(), emptyList()))
        var details by mutableStateOf<ItemDetails?>(null)
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = sampleEpisodes, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalItemDetails provides { id -> details?.takeIf { it.itemId == id } },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            SeriesScreen(vm, state, Screen.Series(library, seriesName))
                        }
                    }
                }
            }
        }
        waitForIdle()
        val beforeTop = onNode(hasClickAction() and hasText("Play S1 E1")).fetchSemanticsNode().boundsInRoot.top

        val plot = "A late-arriving coastal mystery summary that wraps across multiple lines when the server responds with full details for this invented series."
        details = ItemDetails(
            itemId = sampleEpisodes.first().id,
            title = seriesName,
            plot = plot,
            genres = listOf("Mystery", "Drama"),
            rating = 8.4,
            images = listOf(ImageKind.POSTER, ImageKind.BACKDROP),
            sources = listOf("tmdb"),
        )
        waitForIdle()

        onNode(hasText(plot)).assertIsDisplayed()
        val afterTop = onNode(hasClickAction() and hasText("Play S1 E1")).fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(afterTop - beforeTop) <= 1f, "Play button jumped from $beforeTop to $afterTop")
    }

    @Test fun t3_detailPageButtonsDoNotJumpWhenDetailsInfoAndLogoArrive() = runDesktopComposeUiTest(1440, 900) {
        val vm = apps.keep(AppViewModel(DesktopSeriesHost(), emptyList()))
        val ep = sampleEpisodes.first().copy(durationMs = 2_700_000L)
        var details by mutableStateOf<ItemDetails?>(null)
        var info by mutableStateOf<com.ks.streamflix.api.MediaInfo?>(null)
        val logoReady = CompletableDeferred<ImageBitmap?>()
        val state = UiState(screen = Screen.Detail(ep), resumeMs = null, watched = false, busy = false)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalItemDetails provides { id -> details?.takeIf { it.itemId == id } },
                com.ks.streamflix.client.ui.LocalItemMediaInfo provides { id -> info?.takeIf { it.itemId == id } },
                com.ks.streamflix.client.ui.LocalCardLogo provides { _, _ -> logoReady.await() },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            com.ks.streamflix.client.ui.DetailScreen(vm, state, ep)
                        }
                    }
                }
            }
        }
        waitForIdle()
        val beforeTop = onNode(hasClickAction() and hasText("Play")).fetchSemanticsNode().boundsInRoot.top

        val plot = "A detailed episode overview arriving after initial render while the viewer is already looking at the Play button."
        details = ItemDetails(
            itemId = ep.id,
            title = ep.title,
            plot = plot,
            genres = listOf("Mystery", "Drama"),
            rating = 8.1,
            images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
            hasLogo = true,
            sources = listOf("tmdb"),
        )
        info = com.ks.streamflix.api.MediaInfo(
            itemId = ep.id,
            container = "mkv",
            durationMs = 2_700_000L,
            bitrate = 20_000_000L,
            video = com.ks.streamflix.api.VideoStream(codec = "hevc", width = 3840, height = 2160, hdr = true),
            audio = listOf(com.ks.streamflix.api.AudioStream(index = 0, codec = "eac3", language = "en", title = "Atmos", channels = 6)),
            subtitles = emptyList(),
        )
        logoReady.complete(solidBackdrop())
        waitForIdle()

        onNode(hasText(plot)).assertIsDisplayed()
        onNode(hasText("Mystery, Drama")).assertIsDisplayed()
        onNode(hasText("4K Ultra HD")).assertIsDisplayed()
        val afterTop = onNode(hasClickAction() and hasText("Play")).fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(afterTop - beforeTop) <= 1f, "Play button jumped from $beforeTop to $afterTop")
    }
}
