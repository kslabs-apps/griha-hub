package com.ks.streamflix.client

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.ProgressList
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.plugin.ImageCache
import com.ks.streamflix.client.plugin.MetadataPlugin
import com.ks.streamflix.client.plugin.WatchStatePlugin
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.EPISODE_CARD_WIDTH
import com.ks.streamflix.client.ui.HOME_ROW
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.ItemCard
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardBlurredImage
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardImageIsFrame
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalHomeHorizontalInset
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalLibraryWatchedLoaded
import com.ks.streamflix.client.ui.LocalPeekCardBackdrop
import com.ks.streamflix.client.ui.LocalPeekCardBlurredImage
import com.ks.streamflix.client.ui.LocalPeekCardImage
import com.ks.streamflix.client.ui.MY_MEDIA_SCRIM_ALPHA
import com.ks.streamflix.client.ui.MyMediaCard
import com.ks.streamflix.client.ui.MyMediaRow
import com.ks.streamflix.client.ui.PosterCard
import com.ks.streamflix.client.ui.RECENT_FILMS_ROW
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesCard
import com.ks.streamflix.client.ui.SeriesGroup
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.downscaleBitmap
import com.ks.streamflix.client.ui.isGenericEpisodeName
import com.ks.streamflix.client.ui.recentlyAddedHomeRows
import com.ks.utility.theme.ThemeMode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.math.pow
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Tests for Griha Hub 1.14.0 Part 2 (Home, My Media, SeriesCard watch-state loading,
 * C1 blurred poster sides, C5 bottom fade, C6 clean episode labels, C7 frame title overlay).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class HomeAndCardsPart2Test {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
        ImageCache.clear()
        ImageCache.configure()
    }

    @AfterTest
    fun tearDown() {
        ImageCache.clear()
        ImageCache.configure()
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun solidBitmap(width: Int, height: Int, argb: Int): ImageBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(width, height, ColorAlphaType.PREMUL))
        org.jetbrains.skia.Canvas(this).clear(argb)
    }.asComposeImageBitmap()

    private fun encodePng(width: Int, height: Int, argb: Int): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) for (x in 0 until width) img.setRGB(x, y, argb)
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(img, "png", out)
            out.toByteArray()
        }
    }

    private fun movie(id: Long, libId: Long = 1L, title: String = "Cobalt Drift $id") =
        Item(id, libId, ItemKind.MOVIE, title, 2024, null, null, null, 1_000_000_000L, "mkv", true)

    private fun episode(
        id: Long,
        libId: Long,
        series: String,
        season: Int = 1,
        ep: Int = 1,
        title: String = "S0${season}E0${ep}",
        displayTitle: String? = null,
    ) = Item(id, libId, ItemKind.EPISODE, title, 2025, series, season, ep, 400_000_000L, "mkv", true, displayTitle = displayTitle)

    private fun srgbToLinear(c: Double): Double =
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    // ---- #12 Recently added ----------------------------------------------------------------------

    @Test
    fun recentlyAddedRowsHideAtTwelveOrFewerAndShowNewestTwelveWhenMore() {
        val moviesLibA = Library(1L, "Films A", LibraryKind.MOVIES, emptyList(), 7)
        val moviesLibB = Library(2L, "Films B", LibraryKind.MOVIES, emptyList(), 6)
        val showsLib = Library(3L, "Series", LibraryKind.SHOWS, emptyList(), 26)

        val twelveMovies = (1L..12L).map { movie(it, libId = 1L) }
        val twelveSeriesEps = (1..12).map { i -> episode(100L + i, 3L, "Signal $i", 1, 1) }
        val atLimit = recentlyAddedHomeRows(
            listOf(
                LibraryRow(moviesLibA, twelveMovies),
                LibraryRow(showsLib, twelveSeriesEps),
            ),
        )
        assertTrue(atLimit.recentFilms.isEmpty(), "12 movies should hide Recently added films")
        assertTrue(atLimit.recentSeries.isEmpty(), "12 series should hide Recently added series")

        // 13 movies split across two MOVIES libraries + 1 mixed episode inside moviesLibB.
        val mixedEpisode = episode(500L, moviesLibB.id, "Mixed Special", 1, 1)
        val thirteenMovies = (1L..7L).map { movie(it, moviesLibA.id) } +
            (8L..13L).map { movie(it, moviesLibB.id) }
        // 12 series in showsLib + 1 mixed series in moviesLibB = 13 series total.
        // Give "Signal 3" a newer episode id (900L) so it sorts first by max episode id.
        val showsEpisodes = (1..12).flatMap { i ->
            listOf(
                episode(100L + i, showsLib.id, "Signal $i", 1, 1),
                episode(if (i == 3) 900L else 200L + i, showsLib.id, "Signal $i", 1, 2),
            )
        }
        val overLimit = recentlyAddedHomeRows(
            listOf(
                LibraryRow(moviesLibA, thirteenMovies.filter { it.libraryId == moviesLibA.id }),
                LibraryRow(moviesLibB, thirteenMovies.filter { it.libraryId == moviesLibB.id } + mixedEpisode),
                LibraryRow(showsLib, showsEpisodes),
            ),
        )
        assertEquals(12, overLimit.recentFilms.size)
        assertEquals((13L downTo 2L).toList(), overLimit.recentFilms.map { it.id })
        assertEquals(12, overLimit.recentSeries.size)
        assertEquals("Signal 3", overLimit.recentSeries.first().second.name, "Newest max episode id must lead")
        assertEquals("Mixed Special", overLimit.recentSeries[1].second.name, "Mixed episode in MOVIES library must group as series")
    }

    @Test
    fun homeRendersRecentlyAddedAndRestoresFocusToRecentRow() = runDesktopComposeUiTest(1920, 1080) {
        val moviesLib = Library(1L, "Films", LibraryKind.MOVIES, emptyList(), 14)
        val films = (1L..14L).map { movie(it, moviesLib.id, "Harbor Film $it") }
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(
            screen = Screen.Home,
            rows = listOf(LibraryRow(moviesLib, films)),
            link = ServerLink.OK,
            lastFocused = mapOf(HOME_ROW to RECENT_FILMS_ROW, "home" to 14L),
        )
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            HomeScreen(vm, state)
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Recently added films").assertIsDisplayed()
        onNodeWithTag("home-bottom-fade").assertIsDisplayed()
        // Duplicate film 14 exists in both Recently added films and A–Z Films; ONLY the focused recent card receives focus.
        val focusedCards = onAllNodes(hasClickAction() and hasText("Harbor Film 14", substring = true) and androidx.compose.ui.test.isFocused())
            .fetchSemanticsNodes()
        assertEquals(1, focusedCards.size, "Back must restore focus to the single card opened from RECENT_FILMS_ROW")
    }

    @Test
    fun homeHidesRecentlyAddedWhenTwelveOrFewer() = runDesktopComposeUiTest(1920, 1080) {
        val moviesLib = Library(1L, "Films", LibraryKind.MOVIES, emptyList(), 12)
        val films = (1L..12L).map { movie(it, moviesLib.id, "Quiet Film $it") }
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Home, rows = listOf(LibraryRow(moviesLib, films)), link = ServerLink.OK)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            HomeScreen(vm, state)
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertTrue(onAllNodes(hasText("Recently added films")).fetchSemanticsNodes().isEmpty())
        assertTrue(onAllNodes(hasText("Recently added series")).fetchSemanticsNodes().isEmpty())
    }

    // ---- #13 Slow progress hides unwatched count and tick until loaded ---------------------------

    @Test
    fun seriesCardHidesCountAndTickWhileLibraryProgressIsPending() = runDesktopComposeUiTest(960, 540) {
        val gate = CompletableDeferred<HttpResponse>()
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                return gate.await()
            }
        }
        val client = StreamflixClient(transport, "http://127.0.0.1:19999", token = "dev")
        val vm = apps.keep(AppViewModel(TvHost(), listOf(WatchStatePlugin())))
        val eps = listOf(
            episode(11L, 7L, "Night Harbour", 1, 1),
            episode(12L, 7L, "Night Harbour", 1, 2),
            episode(13L, 7L, "Night Harbour", 1, 3),
        )
        val series = SeriesGroup("Night Harbour", eps)
        var refreshScope: kotlinx.coroutines.CoroutineScope? = null

        setContent {
            refreshScope = rememberCoroutineScope()
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardWatched provides { id -> vm.plugins.cardWatched?.invoke(id) == true },
                LocalCardProgress provides { id -> vm.plugins.cardProgress?.invoke(id) },
                LocalCardRemainingMs provides { id -> vm.plugins.cardRemainingMs?.invoke(id) },
                LocalLibraryWatchedLoaded provides { libId -> vm.plugins.cardLibraryWatchedLoaded?.invoke(libId) ?: true },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            SeriesCard(series, Modifier.width(140.dp)) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        refreshScope!!.launch { vm.plugins.watched!!.refreshLibrary(client, 7L) }
        waitForIdle()

        // While progress(7L) is pending: NO full count "3" and NO tick "✓".
        assertTrue(onAllNodes(hasText("3")).fetchSemanticsNodes().isEmpty(), "Must not flash full unwatched count while pending")
        assertTrue(onAllNodes(hasText("✓")).fetchSemanticsNodes().isEmpty(), "Must not show watched tick while pending")

        // Resolve with 1 of 3 watched -> exact count "2" appears.
        val body = ApiV1.json.encodeToString(
            ProgressList(listOf(WatchProgress(11L, 0L, 1800_000L, watched = true, updatedAt = 1L))),
        )
        gate.complete(HttpResponse(200, body.encodeToByteArray()))
        waitForIdle()
        onNodeWithText("2").assertIsDisplayed()
        assertTrue(onAllNodes(hasText("✓")).fetchSemanticsNodes().isEmpty())

        // Reopening on the same server+profile must preserve loadedLibraries[7L] == true.
        assertEquals(true, vm.plugins.cardLibraryWatchedLoaded?.invoke(7L))
    }

    // ---- #16 C1 downscaleBitmap + blur24 cache + PosterCard blurred sides ------------------------

    @Test
    fun downscaleBitmapCreatesTinyCachedBlurWithZeroExtraRequests() {
        val full = solidBitmap(320, 480, org.jetbrains.skia.Color.makeARGB(255, 64, 128, 192))
        val tiny = downscaleBitmap(full, 24)
        assertEquals(24, tiny.width)
        assertEquals(36, tiny.height)
        val approxBytes = tiny.width.toLong() * tiny.height.toLong() * 4L
        assertTrue(approxBytes <= 4096L, "Expected ~4 KB blur thumbnail, got $approxBytes bytes")

        val calls = AtomicInteger(0)
        val png = encodePng(160, 240, 0xFF336699.toInt())
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                calls.incrementAndGet()
                return HttpResponse(200, png, mapOf("X-KS-Image-Source" to "frame-posters"))
            }
        }
        val client = StreamflixClient(transport, "http://127.0.0.1:19998", token = "dev")
        val vm = apps.keep(AppViewModel(TvHost(), listOf(MetadataPlugin())))
        val item = movie(42L, 1L, "Amber Sky")
        val loader = vm.plugins.cardImages.single()

        val loaded = runBlocking { loader(client, item, 160) }
        assertNotNull(loaded)
        assertEquals(1, calls.get(), "Must make only 1 image request (0 extra for blur24)")
        assertTrue(ImageCache.isFrameSource("${client.cacheKey}|${item.id}"))
        val cachedBlur = ImageCache.peek("${client.cacheKey}|${item.id}|poster|160|blur24")
        assertNotNull(cachedBlur, "blur24 thumbnail must be stored in ImageCache")
        assertEquals(24, cachedBlur.width)
        assertTrue(ImageCache.currentBytes() <= ImageCache.DEFAULT_MAX_BYTES)

        ImageCache.clear()
        assertFalse(ImageCache.isFrameSource("${client.cacheKey}|${item.id}"), "ImageCache.clear() must clear frameSources")
        assertNull(ImageCache.peek("${client.cacheKey}|${item.id}|poster|160|blur24"))
    }

    @Test
    fun posterFallbackDrawsBlurredSidesInContinueWatching() = runDesktopComposeUiTest(600, 400) {
        val item = movie(88L, 1L, "Silver Line")
        val poster = solidBitmap(160, 240, org.jetbrains.skia.Color.makeARGB(255, 180, 90, 40))
        val blur = downscaleBitmap(poster, 24)
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalCardBackdrop provides { _, _ -> null },
                LocalPeekCardBackdrop provides { _, _ -> null },
                LocalCardImage provides { _, _ -> poster },
                LocalPeekCardImage provides { _, _ -> poster },
                LocalCardBlurredImage provides { _, _ -> blur },
                LocalPeekCardBlurredImage provides { _, _ -> blur },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        ItemCard(item, Modifier.width(224.dp), forceWide = true) {}
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("card-blurred-sides", useUnmergedTree = true).assertIsDisplayed()
    }

    // ---- #16 C2 My Media 5 across, no second line, Documents vector icon, contrast >= 4.5:1 ------

    @Test
    fun myMediaFiveAcrossFillsWidthHasNoSecondLineAndDocumentsUsesVectorIcon() = runDesktopComposeUiTest(1280, 400) {
        val rows = listOf(
            LibraryRow(Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), 10), listOf(movie(1L, 1L))),
            LibraryRow(Library(2L, "Series", LibraryKind.SHOWS, emptyList(), 5), listOf(episode(2L, 2L, "Pulse", 1, 1))),
            LibraryRow(Library(3L, "Songs", LibraryKind.SONGS, emptyList(), 3), emptyList()),
            LibraryRow(Library(4L, "Photos", LibraryKind.PHOTOS, emptyList(), 2), emptyList()),
            LibraryRow(Library(5L, "Documents", LibraryKind.DOCUMENTS, emptyList(), 4), emptyList()),
        )
        val whiteBmp = solidBitmap(240, 135, org.jetbrains.skia.Color.makeARGB(255, 255, 255, 255))
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalHomeHorizontalInset provides 16.dp,
                LocalCardBackdrop provides { _, _ -> whiteBmp },
                LocalPeekCardBackdrop provides { _, _ -> whiteBmp },
                LocalCardImage provides { _, _ -> whiteBmp },
                LocalPeekCardImage provides { _, _ -> whiteBmp },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.LIGHT) {
                        MyMediaRow(rows, restoreId = null, onFocused = {}) {}
                    }
                }
            }
        }
        waitForIdle()
        val first = onNode(hasClickAction() and hasText("Movies")).getBoundsInRoot()
        val last = onNode(hasClickAction() and hasText("Documents & Files")).getBoundsInRoot()
        // Five cards span nearly the entire 1280 dp width (16+6 dp inset each side = 1236 dp span).
        assertTrue(first.left.value <= 28f, "First card should start near left inset, got ${first.left}")
        assertTrue(last.right.value >= 1230f, "Fifth card should reach near right inset, got ${last.right}")
        assertTrue(first.right.value - first.left.value > 220f, "Each of 5 cards should be ~237dp wide at 1280dp, got ${first.right - first.left}")
        // Documents uses vector icon, NOT letter "D".
        onNodeWithTag("my-media-doc-icon", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(onAllNodes(hasText("D")).fetchSemanticsNodes().isEmpty(), "Must not render placeholder letter 'D'")

        // Verify white text contrast over scrim alpha on pure #FFFFFF bitmap >= 4.5:1 (WCAG AA).
        val blendedSrgb = 1.0 - MY_MEDIA_SCRIM_ALPHA
        val bgLuminance = srgbToLinear(blendedSrgb)
        val contrast = (1.0 + 0.05) / (bgLuminance + 0.05)
        assertTrue(contrast >= 4.5, "Expected white-on-scrim contrast >= 4.5 over pure white, got $contrast")
    }

    @Test
    fun myMediaCardShowsOnlyTitleWithNoKindSubtitle() = runDesktopComposeUiTest(400, 300) {
        val customMovies = LibraryRow(Library(9L, "Cinema Vault", LibraryKind.MOVIES, emptyList(), 3, displayName = "Cinema Vault"), emptyList())
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalIsTv provides false, LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        MyMediaCard(customMovies, Modifier.width(220.dp)) {}
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Cinema Vault").assertIsDisplayed()
        assertTrue(onAllNodes(hasText("Movies")).fetchSemanticsNodes().isEmpty(), "Must remove second line kind label underneath card")
    }

    // ---- #16 C6 Clean episode labels -------------------------------------------------------------

    @Test
    fun cleanEpisodeLabelsInEnglishAndHindiAndCustomNamePreserved() {
        assertTrue(isGenericEpisodeName(null))
        assertTrue(isGenericEpisodeName(""))
        assertTrue(isGenericEpisodeName("   "))
        assertTrue(isGenericEpisodeName("S01E02"))
        assertTrue(isGenericEpisodeName("S1 E2"))
        assertTrue(isGenericEpisodeName("Episode 2"))
        assertTrue(isGenericEpisodeName("एपिसोड 2"))
        assertFalse(isGenericEpisodeName("Harbor Lights"))
    }

    @Test
    fun episodeCardRendersCleanNumberedTitleInEnAndHiWithoutSeasonPrefix() = runDesktopComposeUiTest(600, 400) {
        val unnamed = episode(301L, 2L, "Night Harbour", season = 1, ep = 2, title = "S01E02", displayTitle = "Episode 2")
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalCardRemainingMs provides { 12 * 60_000L },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        ItemCard(unnamed, Modifier.width(EPISODE_CARD_WIDTH), forceWide = true) {}
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Episode 2").assertIsDisplayed()
        onNodeWithText("Night Harbour · 12 min left", substring = true).assertIsDisplayed()
        assertTrue(onAllNodes(hasText("S1 E2 · Episode 2")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun episodeCardRendersCleanNumberedTitleInHindi() = runDesktopComposeUiTest(600, 400) {
        val unnamed = episode(302L, 2L, "Night Harbour", season = 1, ep = 2, title = "S01E02", displayTitle = null)
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "hi",
            ) {
                ProvideLanguage("hi") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        ItemCard(unnamed, Modifier.width(EPISODE_CARD_WIDTH), forceWide = true) {}
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithText("एपिसोड 2").assertIsDisplayed()
        onNodeWithText("Night Harbour").assertIsDisplayed()
    }

    // ---- #16 C7 Title overlay on video frame only, never on real poster --------------------------

    @Test
    fun posterCardOverlaysTitleOnlyOnVideoFrameNeverOnRealPoster() = runDesktopComposeUiTest(600, 400) {
        val frameItem = movie(401L, 1L, "Echo Valley")
        val realPosterItem = movie(402L, 1L, "Paper Lantern")
        val fallbackItem = movie(403L, 1L, "Amber Mist")
        val bmp = solidBitmap(160, 240, org.jetbrains.skia.Color.makeARGB(255, 80, 100, 120))
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalIsTv provides false,
                LocalAppLanguage provides "en",
                LocalCardImage provides { _, _ -> bmp },
                LocalPeekCardImage provides { _, _ -> bmp },
                LocalCardBackdrop provides { _, _ -> null },
                LocalPeekCardBackdrop provides { _, _ -> null },
                LocalCardImageIsFrame provides { it.id == frameItem.id || it.id == fallbackItem.id },
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false, mode = ThemeMode.DARK) {
                        androidx.compose.foundation.layout.Row {
                            PosterCard(frameItem, "E", frameItem.title, "2024", Modifier.width(140.dp), false, {}) {}
                            PosterCard(realPosterItem, "P", realPosterItem.title, "2024", Modifier.width(140.dp), false, {}) {}
                            PosterCard(fallbackItem, "A", fallbackItem.title, "2024", Modifier.width(140.dp), false, {}, forceWide = true) {}
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(1, onAllNodes(hasTestTag("frame-title-overlay"), useUnmergedTree = true).fetchSemanticsNodes().size)
        onNode(hasText("Echo Valley") and hasAnyAncestor(hasTestTag("frame-title-overlay")), useUnmergedTree = true).assertIsDisplayed()
    }
}
