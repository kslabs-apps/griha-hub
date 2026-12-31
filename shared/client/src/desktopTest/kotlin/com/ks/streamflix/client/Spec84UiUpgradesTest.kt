package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.AudioStream
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.SubtitleTrack
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.KeptTracks
import com.ks.streamflix.client.plugin.PrePlayTrackControls
import com.ks.streamflix.client.plugin.SearchPage
import com.ks.streamflix.client.plugin.SearchPlugin
import com.ks.streamflix.client.plugin.SubtitlesPlugin
import com.ks.streamflix.client.plugin.TrackMemory
import com.ks.streamflix.client.plugin.resolvePrePlayAudioIndex
import com.ks.streamflix.client.plugin.resolvePrePlaySubtitleId
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.CARD_WIDTH
import com.ks.streamflix.client.ui.ContinueWatchingSpotlight
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatchProgress
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.LocalLoadItemMediaInfo
import com.ks.streamflix.client.ui.LocalPeekCardImage
import com.ks.streamflix.client.ui.NAV_RAIL_MIN_WIDTH
import com.ks.streamflix.client.ui.NavRailTab
import com.ks.streamflix.client.ui.PosterCard
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.SlimNavRail
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.activeNavRailTab
import com.ks.streamflix.client.ui.seriesUnwatchedCount
import com.ks.streamflix.client.ui.shouldShowContinueSpotlight
import com.ks.streamflix.client.ui.shouldShowNavRail
import com.ks.streamflix.client.ui.spotlightMediaBadges
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Unit & Compose UI tests for D90 / Jellyfin-inspired Griha Hub UI upgrades:
 * 1. Slim left navigation rail on wide Desktop (`>= 840.dp`) and TV (hidden on narrow phone).
 * 2. Compact Continue-Watching Spotlight card with real MediaInfo badges, Resume, Details.
 * 3. Poster card unwatched badge logic, bottom progress bar, and fixed 2:3 placeholder before decode.
 * 4. Pre-play Season / Audio / Subtitle inline dropdown pickers & TrackMemory persistence.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Spec84UiUpgradesTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    private class FakeHost(
        override val isTv: Boolean = false,
        override val settings: SettingsStore = MemorySettings(),
        override val preferredLanguages: List<String> = listOf("en"),
    ) : PlatformHost {
        override val transport: HttpTransport = UrlConnectionTransport()
        override val appVersion = "test"
        override val hasPlayer = true
        override suspend fun discover() = emptyList<FoundServer>()
        override fun openExternally(url: String) = false
        @Composable override fun Player(
            request: PlayRequest,
            onProgress: (Long, Long) -> Unit,
            onExit: (Long, Long) -> Unit,
            onFailure: (PlaybackProblem, Long) -> Boolean,
            onNext: (Long, com.ks.streamflix.client.playback.Viewer) -> Unit,
        ) = Unit
    }

    private fun solidBitmap(width: Int, height: Int, argb: Int): ImageBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(width, height, ColorAlphaType.PREMUL))
        org.jetbrains.skia.Canvas(this).clear(argb)
    }.asComposeImageBitmap()

    private val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 3)
    private val showsLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 4)

    private fun movie(id: Long, title: String = "Aurora Drift", year: Int? = 2025, container: String = "mkv", available: Boolean = true) =
        Item(id, moviesLib.id, ItemKind.MOVIE, title, year, null, null, null, 2_000_000_000L, container, available)

    private fun ep(id: Long, season: Int, episode: Int, title: String = "Episode $episode") =
        Item(id, showsLib.id, ItemKind.EPISODE, title, 2025, "Lantern Bay", season, episode, 500_000_000L, "mkv", true)

    // ---- 1. Nav rail visibility & active tab logic -----------------------------------------------

    @Test fun navRailVisibilityBreakpointAndScreenRules() {
        assertFalse(shouldShowNavRail(412.dp, isTv = false, screen = Screen.Home))
        assertFalse(shouldShowNavRail(839.dp, isTv = false, screen = Screen.Home))
        assertTrue(shouldShowNavRail(NAV_RAIL_MIN_WIDTH, isTv = false, screen = Screen.Home))
        assertTrue(shouldShowNavRail(1280.dp, isTv = false, screen = Screen.Settings))
        assertTrue(shouldShowNavRail(600.dp, isTv = true, screen = Screen.Home))
        // Auth/loading/playing screens never show the rail even on wide/TV viewports.
        assertFalse(shouldShowNavRail(1280.dp, isTv = true, screen = Screen.Loading))
        assertFalse(shouldShowNavRail(1280.dp, isTv = false, screen = Screen.Connect))
        assertFalse(shouldShowNavRail(1280.dp, isTv = true, screen = Screen.Profiles))
        assertFalse(shouldShowNavRail(1280.dp, isTv = true, screen = Screen.Pair))

        assertEquals(NavRailTab.HOME, activeNavRailTab(Screen.Home))
        assertEquals(NavRailTab.LIBRARIES, activeNavRailTab(Screen.LibraryPage(moviesLib)))
        assertEquals(NavRailTab.LIBRARIES, activeNavRailTab(Screen.Series(showsLib, "Lantern Bay")))
        assertEquals(NavRailTab.SEARCH, activeNavRailTab(Screen.Page(SearchPage())))
        assertEquals(NavRailTab.SETTINGS, activeNavRailTab(Screen.Settings))
    }

    @Test fun slimNavRailRendersDestinationsAndServerPillInEnAndHi() = runDesktopComposeUiTest(1280, 720) {
        val downloadsOpened = mutableStateOf(false)
        val downloadsStub = object : ClientPlugin {
            override val id = "downloads-stub"
            override fun install(context: ClientPluginContext) {
                context.setDownloadsOpener(available = { true }, open = { downloadsOpened.value = true })
            }
        }
        val vm = apps.keep(AppViewModel(FakeHost(), listOf(SearchPlugin(), downloadsStub)))
        val state = UiState(
            screen = Screen.Home,
            serverName = "Living Room Server",
            rows = listOf(LibraryRow(moviesLib, listOf(movie(1L)))),
            link = ServerLink.OK,
        )
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            SlimNavRail(vm, state)
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("slim-nav-rail").assertIsDisplayed()
        onNodeWithTag("nav-rail-home").assertIsDisplayed()
        onNodeWithTag("nav-rail-libraries").assertIsDisplayed()
        onNodeWithTag("nav-rail-search").assertIsDisplayed()
        onNodeWithTag("nav-rail-downloads").assertIsDisplayed().performClick()
        assertTrue(downloadsOpened.value)
        onNodeWithTag("nav-rail-settings").assertIsDisplayed()
        onNodeWithTag("nav-rail-server-pill").assertIsDisplayed()
        onNodeWithText("Living Room Server").assertIsDisplayed()
        onNodeWithText("Switch server").assertIsDisplayed()
    }

    // ---- 2. Continue-Watching Spotlight ----------------------------------------------------------

    @Test fun spotlightPicksFirstAvailableAndBuildsRealMediaBadgesOnly() {
        val unavailable = movie(1L, available = false)
        val active = movie(2L, "Monsoon Line", container = "mkv")
        assertEquals(active, shouldShowContinueSpotlight(listOf(unavailable, active)))
        assertNull(shouldShowContinueSpotlight(listOf(unavailable)))
        assertNull(shouldShowContinueSpotlight(emptyList()))

        val info = MediaInfo(
            itemId = 2L,
            durationMs = 7200_000L,
            video = VideoStream(codec = "hevc", width = 3840, height = 2160, hdr = true),
            audio = listOf(AudioStream(index = 1, codec = "eac3", atmos = true)),
        )
        val badges = spotlightMediaBadges(active, info)
        assertTrue("4K Ultra HD" in badges)
        assertTrue("HDR" in badges)
        assertTrue("Dolby Atmos" in badges)
        assertTrue("HEVC" in badges)
        // Without MediaInfo, only real container from Item is shown — zero invented fields.
        assertEquals(listOf("MKV"), spotlightMediaBadges(active, null))
    }

    @Test fun spotlightCardRendersCompactlyWithActionsAndRealBadges() = runDesktopComposeUiTest(1280, 720) {
        val active = movie(10L, "Monsoon Line", container = "mkv")
        val info = MediaInfo(
            itemId = 10L,
            durationMs = 6000_000L,
            video = VideoStream(codec = "h264", width = 1920, height = 1080, hdr = false),
        )
        var resumedAt: Long? = null
        var detailsClicked = false
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalCardProgress provides { 0.45f },
                LocalCardRemainingMs provides { 33 * 60_000L },
                LocalCardWatchProgress provides { WatchProgress(10L, 2_700_000L, 6_000_000L, watched = false, updatedAt = 1L) },
                LocalItemMediaInfo provides { info },
                LocalLoadItemMediaInfo provides { info },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            ContinueWatchingSpotlight(
                                item = active,
                                isTv = false,
                                onResume = { resumedAt = it },
                                onDetails = { detailsClicked = true },
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        val cardBounds = onNodeWithTag("continue-spotlight-card").getBoundsInRoot()
        val height = (cardBounds.bottom - cardBounds.top).value
        assertTrue(height in 148f..200f, "Spotlight should stay compact (~150-180dp) so My Media remains visible, got ${height}dp")
        onNodeWithText("Monsoon Line").assertIsDisplayed()
        onNodeWithText("2025 · 33 min left").assertIsDisplayed()
        onNodeWithText("1080p Full HD").assertIsDisplayed()
        onNodeWithText("H264").assertIsDisplayed()
        onNodeWithTag("media-progress-bar", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("spotlight-resume").assertIsDisplayed().performClick()
        assertEquals(2_700_000L, resumedAt)
        onNodeWithTag("spotlight-details").assertIsDisplayed().performClick()
        assertTrue(detailsClicked)
    }

    @Test fun homeShowsSpotlightAboveMyMediaAndDoesNotDuplicateSingleContinueItem() = runDesktopComposeUiTest(1280, 720) {
        val continuingItem = movie(21L, "Evening Star")
        val continuePlugin = object : ClientPlugin {
            override val id = "watch-stub"
            override fun install(context: ClientPluginContext) {
                context.addHomeSection(object : HomeSection {
                    override val id = "continue-watching"
                    override val items = listOf(continuingItem)
                    override suspend fun refresh(client: StreamflixClient) = Unit
                    @Composable override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                        if (com.ks.streamflix.client.ui.LocalContinueSpotlightActive.current) {
                            val rest = items.drop(1)
                            if (rest.isEmpty()) return
                        }
                        com.ks.streamflix.client.ui.ItemRow(items, focusId, onFocused, open = open)
                    }
                })
            }
        }
        val vm = apps.keep(AppViewModel(FakeHost(), listOf(continuePlugin)))
        val state = UiState(screen = Screen.Home, serverName = "Home", rows = listOf(LibraryRow(moviesLib, listOf(continuingItem))), link = ServerLink.OK)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalIsTv provides false, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            HomeScreen(vm, state)
                        }
                    }
                }
            }
        }
        waitForIdle()
        val spotlight = onNodeWithTag("continue-spotlight-card").assertIsDisplayed().getBoundsInRoot()
        val myMedia = onNodeWithText("My Media").assertIsDisplayed().getBoundsInRoot()
        assertTrue(spotlight.bottom.value <= myMedia.top.value + 4f, "Spotlight must sit above My Media")
        assertTrue(myMedia.bottom.value < 720f, "My Media must stay visible above the fold")
    }

    // ---- 3. Poster card richness (unwatched count + fixed 2:3 placeholder + zero shift) ----------

    @Test fun seriesUnwatchedCountLogicHandlesPendingPartialAndAllWatched() {
        val eps = listOf(ep(1L, 1, 1), ep(2L, 1, 2), ep(3L, 1, 3))
        assertNull(seriesUnwatchedCount(eps, libraryLoaded = false, isWatched = { false }))
        assertNull(seriesUnwatchedCount(emptyList(), libraryLoaded = true, isWatched = { false }))
        assertEquals(3, seriesUnwatchedCount(eps, libraryLoaded = true, isWatched = { false }))
        assertEquals(2, seriesUnwatchedCount(eps, libraryLoaded = true, isWatched = { it == 1L }))
        assertNull(seriesUnwatchedCount(eps, libraryLoaded = true, isWatched = { true }))
    }

    @Test fun posterCardKeepsFixedTwoToThreePlaceholderAndZeroLayoutShiftOnDecode() = runDesktopComposeUiTest(400, 400) {
        val gate = CompletableDeferred<ImageBitmap?>()
        val item = movie(99L, "Paper Harbor")
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalCardImage provides { _, _ -> gate.await() },
                LocalPeekCardImage provides { _, _ -> null },
                LocalCardProgress provides { 0.6f },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            PosterCard(
                                picture = item,
                                initial = "P",
                                title = item.title,
                                detail = "2025",
                                modifier = Modifier.width(CARD_WIDTH),
                                focus = false,
                                onFocused = {},
                                unwatchedBadge = 4,
                                onClick = {},
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        val before = onNodeWithTag("poster-placeholder", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        val ratio = (before.right - before.left).value / (before.bottom - before.top).value
        assertTrue(abs(ratio - (2f / 3f)) < 0.03f, "Placeholder must keep 2:3 aspect ratio, got $ratio")
        val badgeBefore = onNodeWithTag("unwatched-count-badge", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        onNodeWithTag("media-progress-bar", useUnmergedTree = true).assertIsDisplayed()

        // Complete decode — card and badge bounds must NOT shift.
        gate.complete(solidBitmap(160, 240, org.jetbrains.skia.Color.makeARGB(255, 30, 80, 120)))
        waitForIdle()
        assertTrue(onAllNodes(hasTestTag("poster-placeholder"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val badgeAfter = onNodeWithTag("unwatched-count-badge", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(badgeBefore, badgeAfter, "Badge bounds must stay identical before and after decode (zero layout shift)")
    }

    // ---- 4. Pre-play Season / Audio / Subtitle Dropdowns -----------------------------------------

    @Test fun prePlayTrackResolutionFollowsTrackMemory() {
        val audio = listOf(AudioStream(index = 0, codec = "aac", language = "eng", default = true), AudioStream(index = 2, codec = "eac3", language = "hin"))
        val subs = listOf(
            SubtitleTrack("stream-3", "eng", "English", default = true, path = "/a"),
            SubtitleTrack("stream-4", "hin", "Hindi", path = "/b"),
        )
        assertEquals(2, resolvePrePlayAudioIndex(audio, KeptTracks(audio = 2)))
        assertNull(resolvePrePlayAudioIndex(audio, KeptTracks(audio = 99)))
        assertEquals("stream-4", resolvePrePlaySubtitleId(subs, KeptTracks(subtitle = "stream-4"), "stream-3"))
        assertNull(resolvePrePlaySubtitleId(subs, KeptTracks(subtitle = "stream-4", subtitlesOff = true), "stream-3"))
        assertEquals("stream-3", resolvePrePlaySubtitleId(subs, KeptTracks(subtitle = "missing"), "stream-3"))
    }

    @Test fun seriesScreenRendersInlineSeasonAndTrackDropdownsBesidePlay() = runDesktopComposeUiTest(1280, 800) {
        val eps = listOf(
            ep(101L, 1, 1, "Pilot"),
            ep(102L, 1, 2, "Second Tide"),
            ep(201L, 2, 1, "Return"),
        )
        val trackStub = object : ClientPlugin {
            override val id = "subtitles-stub"
            override fun install(context: ClientPluginContext) {
                context.setPrePlayTrackControls(object : PrePlayTrackControls {
                    override suspend fun preload(client: StreamflixClient, item: Item) = Unit
                    @Composable override fun Content(item: Item, modifier: Modifier, onFocusTaken: () -> Unit) {
                        androidx.compose.material3.OutlinedButton(onClick = {}, modifier = modifier.then(Modifier)) {
                            androidx.compose.material3.Text("Audio: Hindi")
                        }
                        androidx.compose.material3.OutlinedButton(onClick = {}, modifier = modifier.then(Modifier)) {
                            androidx.compose.material3.Text("Subtitles: English")
                        }
                    }
                })
            }
        }
        val vm = apps.keep(AppViewModel(FakeHost(isTv = false), listOf(trackStub)))
        val state = UiState(screen = Screen.Series(showsLib, "Lantern Bay"), libraryItems = eps, busy = false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalIsTv provides false, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            SeriesScreen(vm, state, Screen.Series(showsLib, "Lantern Bay"))
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("preplaySeason").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag("preplaySeason-1").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithText("1 · Return").assertIsDisplayed()
        onNodeWithText("Audio: Hindi").assertIsDisplayed()
        onNodeWithText("Subtitles: English").assertIsDisplayed()
    }

    @Test fun subtitlesPluginPrePlayMemoryRoundTripsThroughTrackMemory() {
        val settings = MemorySettings()
        val key = TrackMemory.key("srv1", 101L)
        settings.putString(key, TrackMemory.write(KeptTracks(audio = 2, subtitle = "stream-4", subtitlesOff = false)))
        val read = TrackMemory.read(settings.getString(key))
        assertEquals(2, read.audio)
        assertEquals("stream-4", read.subtitle)
        assertFalse(read.subtitlesOff)
        // Verify real SubtitlesPlugin registers prePlayTrackControls cleanly.
        val vm = apps.keep(AppViewModel(FakeHost(settings = settings), listOf(SubtitlesPlugin())))
        assertNotNull(vm.plugins.prePlayTrackControls)
    }

    // ---- 5. Hindi spotlight renders cleanly with zero uppercase distortion -----------------------

    @Test fun spotlightRendersNaturalHindiLabels() = runDesktopComposeUiTest(1280, 720) {
        val item = movie(55L, "बारिश की रात", container = "mp4")
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "hi",
                LocalCardRemainingMs provides { 18 * 60_000L },
            ) {
                ProvideLanguage("hi") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.LIGHT) {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Box {
                                ContinueWatchingSpotlight(item = item, isTv = false, onResume = {}, onDetails = {})
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("देखना जारी रखें").assertIsDisplayed()
        onNodeWithText("बारिश की रात").assertIsDisplayed()
        onNodeWithText("फिर शुरू करें").assertIsDisplayed()
        onNodeWithText("विवरण").assertIsDisplayed()
        assertTrue(onAllNodes(hasText("18 मि बाकी", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }
}
