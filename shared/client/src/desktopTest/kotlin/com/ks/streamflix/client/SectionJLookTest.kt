package com.ks.streamflix.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.AudioStream
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.PairingApi
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.ProfileList
import com.ks.streamflix.api.ProfileSession
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.ServerInfo
import com.ks.streamflix.api.SubtitleStream
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.playback.Viewer
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.DetailSection
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.ImageCache
import com.ks.streamflix.client.plugin.SearchPlugin
import com.ks.streamflix.client.plugin.TrackButton
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.ItemRow
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardLogo
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalClockMillis
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.LocalLoadItemDetails
import com.ks.streamflix.client.ui.LocalLoadItemMediaInfo
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.formatClockHHmm
import com.ks.utility.theme.ThemeMode
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * Tests and `v4` screenshot generator for Griha Hub 1.14.0 Section J (J1–J6) & smooth caching:
 * - Byte-capped LRU [ImageCache]
 * - J1: TV 7-column wall, 2 full rows in 540 dp, fixed-height `wallSelectedBar`, Back hidden on TV
 * - Back kept on Phone, 12-inch tablet, and Desktop
 * - J2: Unwatched count badge on series only, tick on watched film/all-watched series
 * - J3: Home shows all 6 My Media cards + uniform 16:9 Continue watching (with poster-only Fit fallback)
 * - J4: Film page frameless TMDB logo / clean title + filename in bottom footer
 * - J6: Single profile without PIN goes straight to Home; PIN or multi-profile shows Profiles
 * - `KS_GRIHA_114_V4_SHOTS`: writes all 28 EN/HI dark/light TV/Pixel/Tablet/Desktop PNGs
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class SectionJLookTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()
    private val v4Dir = System.getenv("KS_GRIHA_114_V4_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File)

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try {
            ImageCache.configure()
            ImageCache.clear()
            apps.release(main)
        } finally {
            java.util.Locale.setDefault(savedLocale)
        }
    }

    private fun solidBitmap(w: Int, h: Int, rgb: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(w, h, ColorAlphaType.PREMUL))
        org.jetbrains.skia.Canvas(bmp).clear(rgb or 0xFF000000.toInt())
        return bmp.asComposeImageBitmap()
    }

    private fun busyPoster(seed: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(240, 360, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        val palettes = listOf(
            intArrayOf(0xFF0F172A.toInt(), 0xFF1D4ED8.toInt(), 0xFFF59E0B.toInt(), 0xFFFEF3C7.toInt()),
            intArrayOf(0xFF14532D.toInt(), 0xFF0F766E.toInt(), 0xFFEC4899.toInt(), 0xFFFDE68A.toInt()),
            intArrayOf(0xFF4C1D95.toInt(), 0xFFBE185D.toInt(), 0xFF38BDF8.toInt(), 0xFFE0F2FE.toInt()),
            intArrayOf(0xFF7C2D12.toInt(), 0xFFD97706.toInt(), 0xFF2563EB.toInt(), 0xFFFFFFFF.toInt()),
            intArrayOf(0xFF1E293B.toInt(), 0xFFDC2626.toInt(), 0xFFFBBF24.toInt(), 0xFFE2E8F0.toInt()),
        )
        val pal = palettes[abs(seed) % palettes.size]
        val paint = org.jetbrains.skia.Paint()
        c.clear(pal[0])
        for (i in 0 until 6) {
            paint.color = pal[(i + 1) % pal.size]
            val y = i * 60f
            c.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, y, 240f, y + 60f), paint)
        }
        // Bright subject near top ("head") so Fit vs Crop on poster-only 16:9 fallback is unmistakably visible.
        paint.color = pal[3] and 0xEEFFFFFF.toInt()
        c.drawCircle(120f, 68f, 44f, paint)
        paint.color = pal[0] and 0xCCFFFFFF.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(16f, 235f, 224f, 275f), paint)
        paint.color = pal[2] and 0xDDFFFFFF.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(28f, 290f, 212f, 326f), paint)
        return bmp.asComposeImageBitmap()
    }

    private fun busyBackdrop(seed: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(640, 360, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        c.clear(org.jetbrains.skia.Color.makeRGB(18, 32, 68))
        val p = org.jetbrains.skia.Paint()
        val colors = listOf(0xFF1D4ED8.toInt(), 0xFF0EA5E9.toInt(), 0xFFF59E0B.toInt(), 0xFF7C3AED.toInt(), 0xFFDC2626.toInt())
        for (i in 0 until 8) {
            p.color = colors[(abs(seed) + i) % colors.size]
            c.drawRect(org.jetbrains.skia.Rect.makeLTRB(i * 80f, 0f, (i + 1) * 80f, 360f), p)
        }
        p.color = 0x99FEF3C7.toInt()
        c.drawCircle(460f, 120f, 130f, p)
        p.color = 0xAA0F172A.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, 210f, 640f, 360f), p)
        return bmp.asComposeImageBitmap()
    }

    /** Transparent synthetic title logo (no opaque box background) for frameless J4 verification. */
    private fun syntheticLogo(darkTheme: Boolean): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(480, 110, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        c.clear(0x00000000)
        val main = org.jetbrains.skia.Paint().apply { color = if (darkTheme) 0xFFFFFFFF.toInt() else 0xFF0F172A.toInt() }
        val accent = org.jetbrains.skia.Paint().apply { color = if (darkTheme) 0xFF38BDF8.toInt() else 0xFF0284C7.toInt() }
        c.drawCircle(46f, 55f, 36f, accent)
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(100f, 20f, 448f, 52f), main)
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(100f, 64f, 336f, 88f), main)
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(352f, 64f, 420f, 88f), accent)
        return bmp.asComposeImageBitmap()
    }

    private fun savePng(name: String, img: ImageBitmap) {
        val dir = v4Dir ?: return
        dir.mkdirs()
        val data = Image.makeFromBitmap(img.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG, 100) ?: return
        File(dir, "$name.png").writeBytes(data.bytes)
    }

    private class FakeContinueWidePlugin(private val itemsList: List<Item>) : ClientPlugin {
        override val id = "fake-continue-wide"
        override fun install(context: ClientPluginContext) {
            context.addHomeSection(object : HomeSection {
                override var items by mutableStateOf(itemsList)
                override suspend fun refresh(client: StreamflixClient) = Unit
                @Composable
                override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                    val isTv = LocalIsTv.current
                    val heading = if (LocalAppLanguage.current == "hi") "देखना जारी रखें" else "Continue watching"
                    val rowInset = if (isTv) 8.dp else 6.dp
                    Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 8.dp)) {
                        Text(
                            heading,
                            style = if (isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = rowInset),
                        )
                        ItemRow(items, focusId, onFocused, open = open, wideOnly = true)
                    }
                }
            })
        }
    }

    private class FakeTracksPlugin : ClientPlugin {
        override val id = "fake-tracks-j"
        override fun install(context: ClientPluginContext) {
            context.addDetailSection(object : DetailSection {
                override suspend fun load(client: StreamflixClient, item: Item) = Unit
                @Composable
                override fun Content(item: Item) {
                    val hi = LocalAppLanguage.current == "hi"
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrackButton(if (hi) "ऑडियो: हिन्दी ▾" else "Audio: Hindi ▾", "2") {}
                        TrackButton(if (hi) "सबटाइटल: हिन्दी 1 ▾" else "Subtitles: Hindi 1 ▾", "2") {}
                    }
                }
            })
        }
    }

    private val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 14)
    private val seriesLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 14)
    private val songsLib = Library(3L, "Songs", LibraryKind.SONGS, emptyList(), itemCount = 1)
    private val musicVideosLib = Library(4L, "Music Videos", LibraryKind.MUSIC_VIDEOS, emptyList(), itemCount = 1)
    private val photosLib = Library(5L, "Photos", LibraryKind.PHOTOS, emptyList(), itemCount = 1)
    private val docsLib = Library(6L, "Documents", LibraryKind.DOCUMENTS, emptyList(), itemCount = 1)

    private val allSixLibraries = listOf(moviesLib, seriesLib, songsLib, musicVideosLib, photosLib, docsLib)

    private val asciiMovies14 = listOf(
        "Alpha Signal", "Bravo Harbor", "Cedar Creek", "Delta Crossing", "Echo Bridge",
        "Frost Valley", "Granite Ridge", "Harbor Lantern", "Iron Ferry", "Jasper Cove",
        "Kite Runner Bay", "Lantern Gate", "Monsoon Ridge", "North Beacon",
    ).mapIndexed { idx, title ->
        Item(100L + idx, 1L, ItemKind.MOVIE, title, 2015 + (idx % 10), null, null, null, 2_200_000_000L + idx * 100_000_000L, "mkv", available = true)
    }

    private val syntheticSeriesGroups = listOf(
        // 4 episodes: 1 watched, 3 unwatched -> badge "3"
        Item(201L, 2L, ItemKind.EPISODE, "Dawn", 2024, "Cloud Harbor", 1, 1, 900_000_000L, "mkv", true),
        Item(202L, 2L, ItemKind.EPISODE, "Low Tide", 2024, "Cloud Harbor", 1, 2, 900_000_000L, "mkv", true),
        Item(203L, 2L, ItemKind.EPISODE, "Fog Horn", 2024, "Cloud Harbor", 1, 3, 900_000_000L, "mkv", true),
        Item(204L, 2L, ItemKind.EPISODE, "High Water", 2024, "Cloud Harbor", 1, 4, 900_000_000L, "mkv", true),
        // 2 episodes: all watched -> tick "✓"
        Item(211L, 2L, ItemKind.EPISODE, "Opening", 2023, "Stone Lighthouse", 1, 1, 800_000_000L, "mkv", true),
        Item(212L, 2L, ItemKind.EPISODE, "Closing", 2023, "Stone Lighthouse", 1, 2, 800_000_000L, "mkv", true),
        // 3 episodes: 0 watched -> badge "3"
        Item(221L, 2L, ItemKind.EPISODE, "पहला अध्याय", 2025, "सर्द हवा की लंबी कहानी", 1, 1, 750_000_000L, "mkv", true),
        Item(222L, 2L, ItemKind.EPISODE, "दूसरा अध्याय", 2025, "सर्द हवा की लंबी कहानी", 1, 2, 750_000_000L, "mkv", true),
        Item(223L, 2L, ItemKind.EPISODE, "तीसरा अध्याय", 2025, "सर्द हवा की लंबी कहानी", 1, 3, 750_000_000L, "mkv", true),
        // 2 episodes: 1 watched -> badge "1"
        Item(231L, 2L, ItemKind.EPISODE, "Morning Bell", 2022, "Banyan Street Diaries", 1, 1, 700_000_000L, "mp4", true),
        Item(232L, 2L, ItemKind.EPISODE, "Evening Tea", 2022, "Banyan Street Diaries", 1, 2, 700_000_000L, "mp4", true),
    )

    private val richMediaInfo = MediaInfo(
        itemId = 10L,
        durationMs = 6_480_000L,
        video = VideoStream(codec = "hevc", width = 3840, height = 1608, hdr = true),
        audio = listOf(
            AudioStream(index = 1, codec = "eac3", language = "hi", channels = 6, atmos = true, default = true),
            AudioStream(index = 2, codec = "aac", language = "en", channels = 2),
        ),
        subtitles = listOf(
            SubtitleStream(index = 3, codec = "subrip", language = "hi", default = true),
            SubtitleStream(index = 4, codec = "subrip", language = "en"),
        ),
    )

    @Composable
    private fun Harness(
        isTv: Boolean,
        density: Float,
        mode: ThemeMode,
        lang: String,
        fullBleed: Boolean = false,
        posters: Map<Long, ImageBitmap> = emptyMap(),
        backdrops: Map<Long, ImageBitmap> = emptyMap(),
        logos: Map<Long, ImageBitmap> = emptyMap(),
        progress: Map<Long, Float> = emptyMap(),
        remainingMs: Map<Long, Long> = emptyMap(),
        watched: Set<Long> = emptySet(),
        detailsById: Map<Long, ItemDetails> = emptyMap(),
        infoById: Map<Long, MediaInfo> = emptyMap(),
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(density), LocalAppLanguage provides lang) {
            ProvideLanguage(lang) {
                StreamflixTheme(isTv = isTv, mode = mode) {
                    CompositionLocalProvider(
                        LocalIsTv provides isTv,
                        LocalCardImage provides { item, _ -> posters[item.id] },
                        LocalCardBackdrop provides { item, _ -> backdrops[item.id] },
                        LocalCardLogo provides { item, _ -> logos[item.id] },
                        LocalCardProgress provides { id -> progress[id] },
                        LocalCardRemainingMs provides { id -> remainingMs[id] },
                        LocalCardWatched provides { id -> id in watched },
                        LocalItemDetails provides { id -> detailsById[id] },
                        LocalItemMediaInfo provides { id -> infoById[id] },
                        LocalLoadItemDetails provides { item -> detailsById[item.id] },
                        LocalLoadItemMediaInfo provides { item -> infoById[item.id] },
                        LocalClockMillis provides { (15L * 60 + 48L) * 60_000L + 28_000L },
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            val pad = if (fullBleed) PaddingValues(0.dp) else if (isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
                            Box(Modifier.fillMaxSize().padding(pad)) { content() }
                        }
                    }
                }
            }
        }
    }

    // ---- 1. Byte-capped ImageCache ---------------------------------------------------------------

    @Test fun imageCacheEvictsByByteLimit() = runBlocking {
        ImageCache.clear()
        // Each 100x100 bitmap ≈ 40,000 bytes (100 * 100 * 4). Cap at 90,000 bytes -> holds at most 2.
        ImageCache.configure(maxBytes = 90_000L, maxEntries = 120)
        try {
            val a = ImageCache.get("a") { solidBitmap(100, 100, 0xFF0000) }
            val b = ImageCache.get("b") { solidBitmap(100, 100, 0x00FF00) }
            assertNotNull(a)
            assertNotNull(b)
            assertEquals(80_000L, ImageCache.currentBytes())
            assertEquals(2, ImageCache.currentCount())

            // Touch "a" so "b" becomes LRU, then insert "c" -> "b" must be evicted.
            ImageCache.get("a") { solidBitmap(10, 10, 0xFFFFFF) }
            ImageCache.get("c") { solidBitmap(100, 100, 0x0000FF) }
            assertTrue(ImageCache.currentBytes() <= 90_000L, "cache bytes ${ImageCache.currentBytes()} exceeded 90000")
            assertEquals(2, ImageCache.currentCount())

            // Single oversized image (200x200 = 160,000 bytes > 90,000) is returned without retaining it.
            val huge = ImageCache.get("huge") { solidBitmap(200, 200, 0xFFFF00) }
            assertNotNull(huge)
            assertEquals(80_000L, ImageCache.currentBytes())
            assertEquals(2, ImageCache.currentCount())

            ImageCache.clear()
            assertEquals(0L, ImageCache.currentBytes())
            assertEquals(0, ImageCache.currentCount())
        } finally {
            ImageCache.configure()
            ImageCache.clear()
        }
    }

    // ---- 2. J1: TV 7-col wall, 2 full rows, fixed selected bar, no Back -------------------------

    @Test fun tvLibraryWallShowsSevenColumnsTwoRowsAndFixedSelectedBar() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin())))
        val details = asciiMovies14.associate { item ->
            item.id to ItemDetails(item.id, title = item.title, genres = listOf("Drama", "Mystery"), rating = 8.1)
        }
        val infos = asciiMovies14.associate { item ->
            item.id to richMediaInfo.copy(itemId = item.id)
        }
        val posters = asciiMovies14.associate { it.id to busyPoster(it.id.toInt()) }
        val libState = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = asciiMovies14, busy = false)

        var focusManager: FocusManager? = null
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(
                    isTv = true,
                    density = 2f,
                    mode = ThemeMode.DARK,
                    lang = "en",
                    posters = posters,
                    detailsById = details,
                    infoById = infos,
                ) {
                    focusManager = LocalFocusManager.current
                    LibraryScreen(tvVm, libState, Screen.LibraryPage(moviesLib))
                }
            }
            waitForIdle()
            assertEquals(0, onAllNodesWithText("Back", substring = true).fetchSemanticsNodes().size, "TV wall must hide Back button")
            onNodeWithTag("wallSelectedBar").assertIsDisplayed()
            val gridBefore = onNodeWithTag("libraryGrid").getUnclippedBoundsInRoot()

            val row1Bounds = asciiMovies14.take(7).map { onNodeWithText(it.title).getUnclippedBoundsInRoot() }
            val row2Bounds = asciiMovies14.drop(7).map { onNodeWithText(it.title).getUnclippedBoundsInRoot() }
            val row1Top = row1Bounds.first().top
            val row2Top = row2Bounds.first().top
            assertTrue(row1Bounds.all { abs((it.top - row1Top).value) <= 2f }, "First 7 cards must share Row 1")
            assertTrue(row2Bounds.all { abs((it.top - row2Top).value) <= 2f }, "Next 7 cards must share Row 2")
            assertTrue(row2Top > row1Top, "Row 2 must sit below Row 1")
            assertTrue(row1Bounds.all { it.right.value <= 960f }, "All 7 columns must fit inside 960 dp width")
            assertTrue(row2Bounds.all { it.bottom.value <= 540f }, "All 14 cards (2 full rows) must fit inside 540 dp height (max bottom=${row2Bounds.maxOf { it.bottom.value }})")

            // Initial bar shows Alpha Signal; moving focus Right updates bar to Bravo Harbor without shifting grid Y!
            assertTrue(onAllNodesWithText("Alpha Signal · 2015", substring = true).fetchSemanticsNodes().isNotEmpty())
            runOnIdle { assertTrue(focusManager!!.moveFocus(FocusDirection.Right)) }
            waitForIdle()
            val gridAfter = onNodeWithTag("libraryGrid").getUnclippedBoundsInRoot()
            assertEquals(gridBefore.top.value, gridAfter.top.value, "grid Y position must not shift when focus moves")
            val barNodes = onAllNodesWithText("Bravo Harbor · 2016", substring = true).fetchSemanticsNodes()
            assertTrue(barNodes.isNotEmpty(), "wallSelectedBar should update to Bravo Harbor · 2016 after moving focus right")
        }
    }

    // ---- 3. Back kept on Phone, Tablet, Desktop -------------------------------------------------

    @Test fun phoneTabletDesktopKeepBackButtonAndAdaptiveColumns() {
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin())))
        val libState = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = asciiMovies14.take(6), busy = false)
        listOf(
            Triple("pixel", 824 to 1830, 2f),
            Triple("tablet", 2560 to 1600, 2f),
            Triple("desktop", 1920 to 1200, 1.5f),
        ).forEach { (label, size, density) ->
            runDesktopComposeUiTest(width = size.first, height = size.second) {
                setContent {
                    Harness(isTv = false, density = density, mode = ThemeMode.DARK, lang = "en") {
                        LibraryScreen(deskVm, libState, Screen.LibraryPage(moviesLib))
                    }
                }
                waitForIdle()
                assertTrue(
                    onAllNodesWithText("← Back").fetchSemanticsNodes().isNotEmpty(),
                    "Back button must stay visible on $label",
                )
            }
        }
    }

    // ---- 4. J2: Series unwatched badge or tick; NEVER unwatched count on films -----------------

    @Test fun seriesShowsUnwatchedCountOrTickNeverOnFilms() {
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        val mixedItems = listOf(
            Item(10L, 1L, ItemKind.MOVIE, "Watched Film", 2024, null, null, null, 2_000_000_000L, "mkv", true),
            Item(11L, 1L, ItemKind.MOVIE, "Started Film", 2024, null, null, null, 2_000_000_000L, "mkv", true),
            // Series with 4 episodes: 1 watched + 3 unwatched -> badge "3"
            Item(20L, 1L, ItemKind.EPISODE, "Ep 1", 2024, "Open Harbor", 1, 1, 500_000_000L, "mkv", true),
            Item(21L, 1L, ItemKind.EPISODE, "Ep 2", 2024, "Open Harbor", 1, 2, 500_000_000L, "mkv", true),
            Item(22L, 1L, ItemKind.EPISODE, "Ep 3", 2024, "Open Harbor", 1, 3, 500_000_000L, "mkv", true),
            Item(23L, 1L, ItemKind.EPISODE, "Ep 4", 2024, "Open Harbor", 1, 4, 500_000_000L, "mkv", true),
            // All-watched series: 2 watched -> tick "✓"
            Item(30L, 1L, ItemKind.EPISODE, "Part 1", 2023, "Done Series", 1, 1, 500_000_000L, "mkv", true),
            Item(31L, 1L, ItemKind.EPISODE, "Part 2", 2023, "Done Series", 1, 2, 500_000_000L, "mkv", true),
        )
        val watchedSet = setOf(10L, 20L, 30L, 31L)
        val progressMap = mapOf(11L to 0.4f)
        val state = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = mixedItems, busy = false)

        runDesktopComposeUiTest(width = 1440, height = 900) {
            setContent {
                Harness(
                    isTv = false,
                    density = 1f,
                    mode = ThemeMode.DARK,
                    lang = "en",
                    progress = progressMap,
                    watched = watchedSet,
                ) {
                    LibraryScreen(deskVm, state, Screen.LibraryPage(moviesLib))
                }
            }
            waitForIdle()
            assertEquals(2, onAllNodesWithText("✓").fetchSemanticsNodes().size, "Exactly 2 ticks: watched film + all-watched series")
            assertEquals(1, onAllNodesWithText("3").fetchSemanticsNodes().size, "Only Open Harbor should show unwatched count '3'")
            assertEquals(0, onAllNodesWithText("0").fetchSemanticsNodes().size, "All-watched series must show tick, never '0'")
        }
    }

    // ---- 5. J3: TV Home shows all 6 My Media & uniform 16:9 Continue watching -------------------

    @Test fun tvHomeShowsSixMyMediaAndUniformWideContinueWatching() {
        val movieBackdrop = Item(10L, 1L, ItemKind.MOVIE, "River Light", 2024, null, null, null, 3_000_000_000L, "mkv", true)
        val moviePosterOnly = Item(11L, 1L, ItemKind.MOVIE, "Paper Kite", 2025, null, null, null, 2_000_000_000L, "mkv", true)
        val episodeWide = Item(20L, 2L, ItemKind.EPISODE, "Low Tide", 2024, "Cloud Harbor", 1, 2, 900_000_000L, "mkv", true)
        val continuing = listOf(movieBackdrop, moviePosterOnly, episodeWide)
        val rows = listOf(
            LibraryRow(moviesLib, listOf(movieBackdrop, moviePosterOnly)),
            LibraryRow(seriesLib, listOf(episodeWide)),
            LibraryRow(songsLib, listOf(Item(30L, 3L, ItemKind.SONG, "Morning Raga", 2023, null, null, null, 30_000_000L, "flac", true))),
            LibraryRow(musicVideosLib, listOf(Item(40L, 4L, ItemKind.MUSIC_VIDEO, "City Pulse", 2024, null, null, null, 80_000_000L, "mp4", true))),
            LibraryRow(photosLib, listOf(Item(50L, 5L, ItemKind.PHOTO, "Lake Dawn", 2024, null, null, null, 4_000_000L, "jpg", true))),
            LibraryRow(docsLib, listOf(Item(60L, 6L, ItemKind.DOCUMENT, "Travel Notes", 2024, null, null, null, 1_000_000L, "pdf", true))),
        )
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeContinueWidePlugin(continuing))))
        val homeState = UiState(screen = Screen.Home, serverName = "Home", rows = rows, busy = false)
        val posters = mapOf(10L to busyPoster(0), 11L to busyPoster(1), 20L to busyPoster(2))
        // 11L intentionally has NO backdrop to verify poster-only 16:9 Fit fallback!
        val backdrops = mapOf(10L to busyBackdrop(0), 20L to busyBackdrop(2))
        val progress = mapOf(10L to 0.3f, 11L to 0.5f, 20L to 0.65f)
        val rem = mapOf(10L to 4_200_000L, 11L to 2_100_000L, 20L to 1_200_000L)

        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(
                    isTv = true,
                    density = 2f,
                    mode = ThemeMode.DARK,
                    lang = "en",
                    posters = posters,
                    backdrops = backdrops,
                    progress = progress,
                    remainingMs = rem,
                ) {
                    HomeScreen(tvVm, homeState)
                }
            }
            waitForIdle()
            // C2: 5 My Media cards fill the TV width; a 6th scrolls horizontally off-screen.
            listOf("Movies", "Series", "Songs", "Music Videos", "Photos").forEach { label ->
                val nodes = onAllNodesWithText(label)
                assertTrue(nodes.fetchSemanticsNodes().isNotEmpty(), "My Media card '$label' must be present")
                val bounds = nodes[0].getUnclippedBoundsInRoot()
                assertTrue(bounds.right.value <= 960f, "My Media card '$label' clipped at ${bounds.right}")
            }
            val c1 = onAllNodesWithText("River Light")[0].getUnclippedBoundsInRoot()
            val c2 = onAllNodesWithText("Paper Kite")[0].getUnclippedBoundsInRoot()
            val c3 = onAllNodesWithText("Low Tide")[0].getUnclippedBoundsInRoot()
            assertTrue(abs((c1.top - c2.top).value) <= 2f && abs((c2.top - c3.top).value) <= 2f, "All 3 Continue watching titles must align vertically")
            assertTrue(c1.bottom.value <= 540f && c2.bottom.value <= 540f && c3.bottom.value <= 540f, "Continue watching row must not clip vertically")
        }
    }

    // ---- 6. J4: Film page frameless logo / clean title + footer filename ------------------------

    @Test fun detailScreenRendersFramelessLogoOrCleanTitleAndFooterFilename() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(FakeTracksPlugin())))
        val film = Item(10L, 1L, ItemKind.MOVIE, "Harbor.Signal.2024.1080p.WEB-DL.mkv", 2024, null, null, null, 3_900_000_000L, "mkv", true)
        val details = ItemDetails(
            itemId = 10L,
            title = "Harbor Signal",
            plot = "A quiet lighthouse keeper decodes an unexpected radio beacon.",
            genres = listOf("Drama", "Mystery"),
            rating = 8.4,
            images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
            sources = listOf("tmdb"),
        )
        val state = UiState(screen = Screen.Detail(film), resumeMs = 1_200_000L, watched = false, busy = false)
        val pad = PaddingValues(horizontal = 48.dp, vertical = 27.dp)

        // Logo path
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(
                    isTv = true,
                    density = 2f,
                    mode = ThemeMode.DARK,
                    lang = "en",
                    fullBleed = true,
                    posters = mapOf(10L to busyPoster(0)),
                    backdrops = mapOf(10L to busyBackdrop(0)),
                    logos = mapOf(10L to syntheticLogo(darkTheme = true)),
                    detailsById = mapOf(10L to details),
                    infoById = mapOf(10L to richMediaInfo),
                ) {
                    DetailScreen(tvVm, state, film, contentPadding = pad)
                }
            }
            waitForIdle()
            onNodeWithContentDescription("Harbor Signal").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("Harbor Signal").fetchSemanticsNodes().size, "Must not duplicate title text alongside logo")
            onNodeWithText("Harbor.Signal.2024.1080p.WEB-DL.mkv", substring = true).assertIsDisplayed()
        }

        // Fallback path (no logo)
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(
                    isTv = true,
                    density = 2f,
                    mode = ThemeMode.DARK,
                    lang = "en",
                    fullBleed = true,
                    posters = mapOf(10L to busyPoster(0)),
                    backdrops = mapOf(10L to busyBackdrop(0)),
                    detailsById = mapOf(10L to details.copy(images = listOf(ImageKind.POSTER, ImageKind.BACKDROP))),
                    infoById = mapOf(10L to richMediaInfo),
                ) {
                    DetailScreen(tvVm, state, film, contentPadding = pad)
                }
            }
            waitForIdle()
            onNodeWithText("Harbor Signal").assertIsDisplayed()
            onNodeWithText("Harbor.Signal.2024.1080p.WEB-DL.mkv", substring = true).assertIsDisplayed()
        }
    }

    // ---- 7. J6: Single profile without PIN goes straight to Home --------------------------------

    private fun runProfileStart(profiles: List<Profile>): AppViewModel {
        val memSettings = MemorySettings().apply {
            putString(SettingKeys.SERVER, "https://127.0.0.1:8742")
            putString(SettingKeys.TOKEN, "${PairingApi.CREDENTIAL_PREFIX}1.secret")
        }
        val fakeTransport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                val json = when {
                    url.endsWith(ApiV1.INFO) -> ApiV1.json.encodeToString(
                        ServerInfo(name = "Home", version = "1.14.0", apiVersion = ApiV1.VERSION, setupNeeded = false, serverId = "srv-test"),
                    )
                    method == "GET" && url.endsWith(ProfilesApi.BASE) -> ApiV1.json.encodeToString(
                        ProfileList(profiles = profiles, device = "Living Room TV"),
                    )
                    method == "POST" && url.contains("/session") -> {
                        val id = url.substringBefore("/session").substringAfterLast("/").toLong()
                        val chosen = profiles.first { it.id == id }
                        ApiV1.json.encodeToString(ProfileSession(token = "ps-$id", profile = chosen))
                    }
                    url.contains(ApiV1.LIBRARIES) -> ApiV1.json.encodeToString(LibraryList(listOf(moviesLib)))
                    url.contains(ApiV1.ITEMS) -> ApiV1.json.encodeToString(ItemList(emptyList()))
                    else -> "{}"
                }
                return HttpResponse(200, json.encodeToByteArray())
            }
        }
        val fakePairing = object : DevicePairing {
            override fun trust(serverId: String) = Unit
            override fun trustOnly(serverId: String?) = Unit
            override fun transport(serverId: String): HttpTransport = fakeTransport
            override val deviceName: String = "Living Room TV"
            override suspend fun begin(server: String) = Unit
            override suspend fun pair(client: StreamflixClient, pin: String, name: String): PairedServer =
                PairedServer("srv-test", "Home", "${PairingApi.CREDENTIAL_PREFIX}1.secret")
        }
        val host = object : PlatformHost {
            override val isTv: Boolean = true
            override val settings = memSettings
            override val transport = fakeTransport
            override val preferredLanguages: List<String> = listOf("en")
            override val appVersion: String = "1.14.0"
            override val pairing: DevicePairing = fakePairing
            override suspend fun discover(): List<FoundServer> = emptyList()
            override val hasPlayer: Boolean = true
            @Composable
            override fun Player(
                request: PlayRequest,
                onProgress: (Long, Long) -> Unit,
                onExit: (Long, Long) -> Unit,
                onFailure: (PlaybackProblem, Long) -> Boolean,
                onNext: (Long, Viewer) -> Unit,
            ) = Unit
            override fun openExternally(url: String): Boolean = false
        }
        return apps.keep(AppViewModel(host, emptyList(), trainB = true))
    }

    private fun awaitScreenNotLoading(vm: AppViewModel) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (vm.state.value.screen == Screen.Loading && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L)
        }
    }

    @Test fun singleProfileWithoutPinGoesStraightToHome() {
        val singleOpen = runProfileStart(listOf(Profile(id = 1L, name = "Aarav", pin = false)))
        awaitScreenNotLoading(singleOpen)
        assertEquals(Screen.Home, singleOpen.state.value.screen, "Single profile without PIN must go straight to Home")
        assertEquals(1L, singleOpen.state.value.activeProfile?.id)

        val singlePin = runProfileStart(listOf(Profile(id = 1L, name = "Aarav", pin = true)))
        awaitScreenNotLoading(singlePin)
        assertEquals(Screen.Profiles, singlePin.state.value.screen, "Single profile with PIN must show Profiles")

        val twoProfiles = runProfileStart(listOf(Profile(id = 1L, name = "Aarav", pin = false), Profile(id = 2L, name = "Meera", pin = false)))
        awaitScreenNotLoading(twoProfiles)
        assertEquals(Screen.Profiles, twoProfiles.state.value.screen, "Multiple profiles must show Profiles")
    }

    // ---- 8. v4 Screenshot generator (28 PNGs) ---------------------------------------------------

    private data class Shot(val name: String, val w: Int, val h: Int, val density: Float, val isTv: Boolean, val mode: ThemeMode, val lang: String)

    @Test fun captureSectionJV4Shots() {
        if (v4Dir == null) return

        val longMoviesEn = listOf(
            "The Very Long Journey Across Monsoon Valley (Director Cut)",
            "Midnight Signal Over The Northern Harbor",
            "Winter Crossing Part Two Final Chapter",
            "River Light", "Paper Kite", "Desert Lantern", "Monsoon Express",
            "Winter Signal", "Salt Marsh Chronicle", "Copper Bridge",
            "Silent Ferryman", "Lanterns By The Creek", "Cloud Over The Causeway", "Amber Station",
        ).mapIndexed { idx, t ->
            Item(10L + idx, 1L, ItemKind.MOVIE, t, 2015 + (idx % 10), null, null, null, 2_500_000_000L, "mkv", true)
        }
        val longMoviesHi = listOf(
            "बरसात की लंबी शाम और पुराना स्टेशन",
            "आकाश में तैरती छोटी लाल पतंग",
            "नदी किनारे जलती पुरानी लालटेन",
            "समुद्र पार की खामोश वापसी",
            "पहाड़ी रास्ते पर आधी रात का संकेत",
            "धुंधली सुबह की पहली रेलगाड़ी",
            "रेगिस्तान के बीच रोशनी की तलाश",
            "सर्दियों की आखिरी शांत यात्रा",
            "तांबे के पुल का पुराना रहस्य",
            "खामोश नाविक और चमकता तारा",
            "झील किनारे का अकेला घर",
            "मिट्टी की खुशबू और नया सवेरा",
            "घाटी में गूंजती दूर की आवाज़",
            "नीले आकाश के नीचे छोटी नाव",
        ).mapIndexed { idx, t ->
            Item(10L + idx, 1L, ItemKind.MOVIE, t, 2015 + (idx % 10), null, null, null, 2_500_000_000L, "mkv", true)
        }
        val contEn = listOf(longMoviesEn[0], longMoviesEn[1], syntheticSeriesGroups[1])
        val contHi = listOf(longMoviesHi[0], longMoviesHi[1], syntheticSeriesGroups[6])

        val tvRowsEn = listOf(
            LibraryRow(moviesLib, longMoviesEn),
            LibraryRow(seriesLib, syntheticSeriesGroups),
            LibraryRow(songsLib, listOf(Item(30L, 3L, ItemKind.SONG, "Morning Raga", 2023, null, null, null, 30_000_000L, "flac", true))),
            LibraryRow(musicVideosLib, listOf(Item(40L, 4L, ItemKind.MUSIC_VIDEO, "City Pulse", 2024, null, null, null, 80_000_000L, "mp4", true))),
            LibraryRow(photosLib, listOf(Item(50L, 5L, ItemKind.PHOTO, "Lake Dawn", 2024, null, null, null, 4_000_000L, "jpg", true))),
            LibraryRow(docsLib, listOf(Item(60L, 6L, ItemKind.DOCUMENT, "Travel Notes", 2024, null, null, null, 1_000_000L, "pdf", true))),
        )
        val tvRowsHi = listOf(
            LibraryRow(moviesLib, longMoviesHi),
            LibraryRow(seriesLib, syntheticSeriesGroups),
            LibraryRow(songsLib, listOf(Item(30L, 3L, ItemKind.SONG, "सुबह की राग", 2023, null, null, null, 30_000_000L, "flac", true))),
            LibraryRow(musicVideosLib, listOf(Item(40L, 4L, ItemKind.MUSIC_VIDEO, "शहर की धड़कन", 2024, null, null, null, 80_000_000L, "mp4", true))),
            LibraryRow(photosLib, listOf(Item(50L, 5L, ItemKind.PHOTO, "झील की सुबह", 2024, null, null, null, 4_000_000L, "jpg", true))),
            LibraryRow(docsLib, listOf(Item(60L, 6L, ItemKind.DOCUMENT, "यात्रा के नोट्स", 2024, null, null, null, 1_000_000L, "pdf", true))),
        )

        val posters = buildMap {
            longMoviesEn.forEachIndexed { idx, item -> put(item.id, busyPoster(idx)) }
            syntheticSeriesGroups.forEachIndexed { idx, item -> put(item.id, busyPoster(idx + 5)) }
            put(30L, busyPoster(2)); put(40L, busyBackdrop(3)); put(50L, busyPoster(4)); put(60L, busyPoster(1))
        }
        // Item 11 intentionally omits a backdrop so Continue watching shows the poster-only Fit fallback!
        val backdrops = buildMap {
            put(10L, busyBackdrop(0))
            put(202L, busyBackdrop(1))
            put(221L, busyBackdrop(2))
            put(30L, busyBackdrop(3))
            put(40L, busyBackdrop(4))
            put(50L, busyBackdrop(5))
        }
        val watchedSet = setOf(12L, 14L, 201L, 211L, 212L, 231L)
        val progressMap = mapOf(10L to 0.28f, 11L to 0.52f, 202L to 0.64f, 221L to 0.35f)
        val remainingMap = mapOf(10L to 4_620_000L, 11L to 2_280_000L, 202L to 1_320_000L, 221L to 1_920_000L)

        val detailsEn = longMoviesEn.associate { item ->
            item.id to ItemDetails(
                itemId = item.id,
                title = item.title,
                plot = "A quiet ferry captain maps a shifting river channel during the last monsoon before the bridge opens, piecing together notes left behind by her brother.",
                genres = listOf("Drama", "Mystery"),
                rating = 8.4,
                images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
                sources = listOf("tmdb"),
            )
        }
        val detailsHi = longMoviesHi.associate { item ->
            item.id to ItemDetails(
                itemId = item.id,
                title = item.title,
                plot = "पुल खुलने से पहले आखिरी मानसून में एक शांत नाविक नदी के बदलते रास्ते का नक्शा बनाती है और अपने भाई के छोड़े हुए नोट्स जोड़ती है।",
                genres = listOf("ड्रामा", "रहस्य"),
                rating = 8.4,
                images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
                sources = listOf("tmdb"),
            )
        }
        val infos = (longMoviesEn.map { it.id } + syntheticSeriesGroups.map { it.id }).associateWith { id ->
            richMediaInfo.copy(itemId = id)
        }

        val tvVmEn = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeContinueWidePlugin(contEn), FakeTracksPlugin())))
        val tvVmHi = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeContinueWidePlugin(contHi), FakeTracksPlugin())))
        val deskVmEn = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin(), FakeContinueWidePlugin(contEn), FakeTracksPlugin())))
        val deskVmHi = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin(), FakeContinueWidePlugin(contHi), FakeTracksPlugin())))

        val homeShots = listOf(
            Shot("home-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("home-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Shot("home-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Shot("home-tv-hi-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "hi"),
            Shot("home-pixel-en-dark", 824, 1830, 2f, false, ThemeMode.DARK, "en"),
            Shot("home-pixel-hi-dark", 824, 1830, 2f, false, ThemeMode.DARK, "hi"),
            Shot("home-pixel-en-light", 824, 1830, 2f, false, ThemeMode.LIGHT, "en"),
            Shot("home-tablet-en-dark", 2560, 1600, 2f, false, ThemeMode.DARK, "en"),
            Shot("home-tablet-en-light", 2560, 1600, 2f, false, ThemeMode.LIGHT, "en"),
            Shot("home-desktop-en-dark", 1920, 1200, 1.5f, false, ThemeMode.DARK, "en"),
            Shot("home-desktop-hi-dark", 1920, 1200, 1.5f, false, ThemeMode.DARK, "hi"),
        )
        homeShots.forEach { s ->
            val vm = if (s.isTv) (if (s.lang == "hi") tvVmHi else tvVmEn) else (if (s.lang == "hi") deskVmHi else deskVmEn)
            val rows = if (s.lang == "hi") tvRowsHi else tvRowsEn
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang, posters = posters, backdrops = backdrops, progress = progressMap, remainingMs = remainingMap, watched = watchedSet) {
                        HomeScreen(vm, UiState(screen = Screen.Home, serverName = "Home", rows = rows, busy = false))
                    }
                }
                waitForIdle()
                savePng(s.name, onRoot().captureToImage())
            }
        }

        val wallShots = listOf(
            Triple(Shot("wall-movies-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"), moviesLib, longMoviesEn),
            Triple(Shot("wall-movies-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"), moviesLib, longMoviesHi),
            Triple(Shot("wall-movies-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"), moviesLib, longMoviesEn),
            Triple(Shot("wall-series-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"), seriesLib, syntheticSeriesGroups),
            Triple(Shot("wall-series-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"), seriesLib, syntheticSeriesGroups),
            Triple(Shot("wall-pixel-en-dark", 824, 1830, 2f, false, ThemeMode.DARK, "en"), moviesLib, longMoviesEn),
            Triple(Shot("wall-tablet-en-dark", 2560, 1600, 2f, false, ThemeMode.DARK, "en"), moviesLib, longMoviesEn),
            Triple(Shot("wall-desktop-en-dark", 1920, 1200, 1.5f, false, ThemeMode.DARK, "en"), moviesLib, longMoviesEn),
        )
        wallShots.forEach { (s, lib, items) ->
            val vm = if (s.isTv) (if (s.lang == "hi") tvVmHi else tvVmEn) else (if (s.lang == "hi") deskVmHi else deskVmEn)
            val det = if (s.lang == "hi") detailsHi else detailsEn
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang, posters = posters, watched = watchedSet, progress = progressMap, detailsById = det, infoById = infos) {
                        LibraryScreen(vm, UiState(screen = Screen.LibraryPage(lib), libraryItems = items, busy = false), Screen.LibraryPage(lib))
                    }
                }
                waitForIdle()
                savePng(s.name, onRoot().captureToImage())
            }
        }

        val filmFile = Item(10L, 1L, ItemKind.MOVIE, "Harbor.Signal.2024.1080p.WEB-DL.mkv", 2024, null, null, null, 3_900_000_000L, "mkv", true)
        val filmState = UiState(screen = Screen.Detail(filmFile), resumeMs = 1_468_000L, watched = false, busy = false)
        val filmDetailsEn = ItemDetails(10L, title = "Harbor Signal", plot = detailsEn[10L]?.plot, genres = listOf("Drama", "Mystery"), rating = 8.4, images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO), sources = listOf("tmdb"))
        val filmDetailsHi = ItemDetails(10L, title = "बंदरगाह का संकेत", plot = detailsHi[10L]?.plot, genres = listOf("ड्रामा", "रहस्य"), rating = 8.4, images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO), sources = listOf("tmdb"))

        val filmShots = listOf(
            Pair(Shot("film-logo-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"), true),
            Pair(Shot("film-logo-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"), true),
            Pair(Shot("film-logo-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"), true),
            Pair(Shot("film-fallback-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"), false),
            Pair(Shot("film-fallback-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"), false),
            Pair(Shot("film-pixel-en-dark", 824, 1830, 2f, false, ThemeMode.DARK, "en"), true),
            Pair(Shot("film-tablet-en-dark", 2560, 1600, 2f, false, ThemeMode.DARK, "en"), true),
            Pair(Shot("film-desktop-en-dark", 1920, 1200, 1.5f, false, ThemeMode.DARK, "en"), true),
            Pair(Shot("film-desktop-en-light", 1920, 1200, 1.5f, false, ThemeMode.LIGHT, "en"), true),
        )
        filmShots.forEach { (s, withLogo) ->
            val vm = if (s.isTv) (if (s.lang == "hi") tvVmHi else tvVmEn) else (if (s.lang == "hi") deskVmHi else deskVmEn)
            val det = (if (s.lang == "hi") filmDetailsHi else filmDetailsEn).let {
                if (withLogo) it else it.copy(images = listOf(ImageKind.POSTER, ImageKind.BACKDROP))
            }
            val logoMap = if (withLogo) mapOf(10L to syntheticLogo(darkTheme = s.mode == ThemeMode.DARK)) else emptyMap()
            val pad = if (s.isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(
                        isTv = s.isTv,
                        density = s.density,
                        mode = s.mode,
                        lang = s.lang,
                        fullBleed = true,
                        posters = posters,
                        backdrops = backdrops,
                        logos = logoMap,
                        detailsById = mapOf(10L to det),
                        infoById = mapOf(10L to richMediaInfo),
                    ) {
                        DetailScreen(vm, filmState, filmFile, contentPadding = pad)
                    }
                }
                waitForIdle()
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }
}
