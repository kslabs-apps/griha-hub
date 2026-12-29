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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.AudioStream
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.SubtitleStream
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.DetailSection
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.SearchPlugin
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
import com.ks.streamflix.client.ui.LocalHomeHorizontalInset
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.LocalLoadItemDetails
import com.ks.streamflix.client.ui.LocalLoadItemMediaInfo
import com.ks.streamflix.client.ui.LocalProfileAvatar
import com.ks.streamflix.client.ui.ProfilesScreen
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.ServerSearch
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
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
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect

/**
 * Griha Hub 1.14.0 v5 visual + behavioral verification suite (M2, M4.1–M4.5).
 * Writes PNGs only when `KS_GRIHA_114_SHOTS_V5` is set; all UI assertions always run.
 * Uses only invented titles and profiles.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Griha114V5ShotsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()
    private val shotsDir = System.getenv("KS_GRIHA_114_SHOTS_V5")?.takeIf { it.isNotBlank() }?.let(::File)

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), itemCount = 7)
    private val seriesLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 13)
    private val docsLib = Library(3L, "Documents", LibraryKind.DOCUMENTS, emptyList(), itemCount = 20)
    private val songsLib = Library(4L, "Songs", LibraryKind.SONGS, emptyList(), itemCount = 4)

    private val auroraDrift = Item(101L, 1L, ItemKind.MOVIE, "Aurora Drift", 2024, null, null, null, 3_800_000_000L, "mkv", available = true)
    private val movies = listOf(
        auroraDrift,
        Item(102L, 1L, ItemKind.MOVIE, "Maple Station", 2023, null, null, null, 2_500_000_000L, "mkv", available = true),
        Item(103L, 1L, ItemKind.MOVIE, "Lantern Bay", 2025, null, null, null, 2_900_000_000L, "mp4", available = true),
        Item(104L, 1L, ItemKind.MOVIE, "Harbor Light", 2022, null, null, null, 1_950_000_000L, "mp4", available = true),
        Item(105L, 1L, ItemKind.MOVIE, "River Crossing", 2024, null, null, null, 3_100_000_000L, "mkv", available = true),
        Item(106L, 1L, ItemKind.MOVIE, "Cedar Ridge", 2021, null, null, null, 2_200_000_000L, "mkv", available = true),
        Item(107L, 1L, ItemKind.MOVIE, "Stone Bridge", 2025, null, null, null, 2_700_000_000L, "mp4", available = true),
    )

    private val seriesEpisodes = listOf(
        Item(201L, 2L, ItemKind.EPISODE, "Signal Check", 2024, "Maple Station", 1, 1, 860_000_000L, "mkv", available = true),
        Item(202L, 2L, ItemKind.EPISODE, "Night Schedule", 2024, "Maple Station", 1, 2, 790_000_000L, "mkv", available = true),
        Item(203L, 2L, ItemKind.EPISODE, "Clear Track", 2024, "Maple Station", 1, 3, 858_000_000L, "mkv", available = true),
    )

    private val thirteenSeriesItems = listOf(
        "Aurora Drift", "Maple Station", "Lantern Bay", "Harbor Light", "River Crossing",
        "Cedar Ridge", "Stone Bridge", "Pine Hollow", "North Ferry", "Amber Dock",
        "Silver Pier", "Meadow Line", "Creek Bend",
    ).mapIndexed { idx, name ->
        Item(300L + idx, 2L, ItemKind.EPISODE, "Opening", 2024, name, 1, 1, 700_000_000L, "mkv", available = true)
    }

    private val twentyDocs = (1..20).map { n ->
        Item(400L + n, 3L, ItemKind.DOCUMENT, "Harbor Note $n", 2025, null, null, null, 240_000L * n, if (n % 2 == 0) "pdf" else "txt", available = true)
    }

    private val songs = listOf(
        Item(501L, 4L, ItemKind.SONG, "Harbor Evening", 2024, null, null, null, 28_000_000L, "flac", available = true),
        Item(502L, 4L, ItemKind.SONG, "Bay Breeze", 2023, null, null, null, 24_000_000L, "flac", available = true),
    )

    private val profiles = listOf(
        Profile(id = 1L, name = "Aarav", displayNames = mapOf("hi" to "आरव"), owner = true, pin = true, avatar = "preset:indigo"),
        Profile(id = 2L, name = "Meera", displayNames = mapOf("hi" to "मीरा"), owner = false, pin = false, avatar = "preset:coral"),
    )

    private val auroraDetails = ItemDetails(
        itemId = 101L,
        title = "Aurora Drift",
        plot = "A coastal meteorologist charts drifting northern lights across Lantern Bay while repairing the harbor beacon before winter.",
        genres = listOf("Drama", "Adventure"),
        rating = 8.6,
        images = listOf(ImageKind.POSTER, ImageKind.BACKDROP, ImageKind.LOGO),
        hasLogo = true,
        sources = listOf("tmdb"),
    )
    private val auroraInfo = MediaInfo(
        itemId = 101L,
        durationMs = 6_360_000L, // 1:46:00
        video = VideoStream(codec = "hevc", width = 3840, height = 1608, hdr = true),
        audio = listOf(
            AudioStream(index = 1, codec = "eac3", language = "en", channels = 6, atmos = true, default = true),
            AudioStream(index = 2, codec = "aac", language = "hi", channels = 2),
        ),
        subtitles = listOf(
            SubtitleStream(index = 3, codec = "subrip", language = "en", default = true),
            SubtitleStream(index = 4, codec = "subrip", language = "hi"),
        ),
    )

    private val ep1Details = ItemDetails(
        itemId = 201L,
        title = "Signal Check",
        plot = "An engineer calibrates the winter relay before the storm.",
        genres = listOf("Mystery"),
        rating = 8.1,
        images = listOf(ImageKind.BACKDROP, ImageKind.LOGO),
        hasLogo = true,
        sources = listOf("tmdb"),
    )
    private val ep1Info = MediaInfo(
        itemId = 201L,
        durationMs = 2_530_000L, // 42:10
        video = VideoStream(codec = "h264", width = 1920, height = 1080, hdr = false),
        audio = listOf(AudioStream(index = 1, codec = "aac", language = "en", channels = 2, default = true)),
        subtitles = listOf(SubtitleStream(index = 2, codec = "subrip", language = "en", default = true)),
    )
    private val ep2Details = ItemDetails(
        itemId = 202L,
        title = "Night Schedule",
        plot = "A late freight stops unexpectedly at the closed platform.",
    )
    private val ep2Info = MediaInfo(itemId = 202L, durationMs = 2_385_000L) // 39:45

    private val homeRows = listOf(
        LibraryRow(moviesLib, movies),
        LibraryRow(seriesLib, thirteenSeriesItems),
        LibraryRow(docsLib, twentyDocs.take(6)),
        LibraryRow(songsLib, songs),
    )

    private class ContinuePlugin(private val itemsList: List<Item>) : ClientPlugin {
        override val id = "v5-continue"
        override fun install(context: ClientPluginContext) {
            context.addHomeSection(object : HomeSection {
                override var items by mutableStateOf(itemsList)
                override suspend fun refresh(client: StreamflixClient) = Unit

                @Composable
                override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                    val isTv = LocalIsTv.current
                    val homeInset = LocalHomeHorizontalInset.current
                    val rowInset = if (isTv) 8.dp else 6.dp
                    val heading = if (LocalAppLanguage.current == "hi") "देखना जारी रखें" else "Continue watching"
                    Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 8.dp)) {
                        Text(
                            heading,
                            style = if (isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            modifier = Modifier.padding(start = homeInset + rowInset, end = homeInset),
                        )
                        ItemRow(items, focusId, onFocused, wideOnly = true, open = open)
                    }
                }
            })
        }
    }

    private class FakeTracksPlugin : ClientPlugin {
        override val id = "v5-tracks"
        override fun install(context: ClientPluginContext) {
            context.addDetailSection(object : DetailSection {
                override suspend fun load(client: StreamflixClient, item: Item) = Unit

                @Composable
                override fun Content(item: Item) {
                    val hi = LocalAppLanguage.current == "hi"
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.ks.streamflix.client.plugin.TrackButton(if (hi) "ऑडियो: अंग्रेज़ी ▾" else "Audio: English ▾", "2") {}
                        com.ks.streamflix.client.plugin.TrackButton(if (hi) "सबटाइटल: अंग्रेज़ी ▾" else "Subtitles: English ▾", "2") {}
                    }
                }
            })
        }
    }

    private fun posterArt(seed: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(200, 300, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        val palettes = listOf(
            intArrayOf(0xFF0B1E3B.toInt(), 0xFF1D4ED8.toInt(), 0xFF38BDF8.toInt()),
            intArrayOf(0xFF14382E.toInt(), 0xFF0F766E.toInt(), 0xFF2DD4BF.toInt()),
            intArrayOf(0xFF3B1D5A.toInt(), 0xFF7C3AED.toInt(), 0xFFF472B6.toInt()),
            intArrayOf(0xFF431E0E.toInt(), 0xFFB45309.toInt(), 0xFFFBBF24.toInt()),
            intArrayOf(0xFF1E293B.toInt(), 0xFF475569.toInt(), 0xFFE2E8F0.toInt()),
        )
        val pal = palettes[abs(seed) % palettes.size]
        val p = Paint()
        c.clear(pal[0])
        p.color = pal[1]
        c.drawRect(Rect.makeLTRB(0f, 110f, 200f, 300f), p)
        p.color = pal[2] and 0xCCFFFFFF.toInt()
        c.drawCircle(100f + ((seed * 29) % 48 - 24), 100f, 54f, p)
        p.color = pal[0] and 0xAAFFFFFF.toInt()
        c.drawRect(Rect.makeLTRB(18f, 232f, 182f, 258f), p)
        return bmp.asComposeImageBitmap()
    }

    private fun backdropArt(seed: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(640, 360, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        val bases = listOf(0xFF0B1F3A.toInt(), 0xFF10333A.toInt(), 0xFF2D1B4E.toInt(), 0xFF3B2111.toInt())
        val accents = listOf(0xFF38BDF8.toInt(), 0xFF34D399.toInt(), 0xFFF472B6.toInt(), 0xFFFBBF24.toInt())
        val p = Paint()
        c.clear(bases[abs(seed) % bases.size])
        p.color = accents[abs(seed) % accents.size] and 0x88FFFFFF.toInt()
        c.drawCircle(460f, 128f, 126f, p)
        p.color = 0x55FFFFFF
        c.drawRect(Rect.makeLTRB(0f, 250f, 640f, 360f), p)
        return bmp.asComposeImageBitmap()
    }

    /** Crisp transparent wordmark emblem in solid white or deep slate (tests `isLogoTooBrightForLight`). */
    private fun logoMark(rgb: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(360, 84, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        c.clear(Color.TRANSPARENT)
        val p = Paint().apply { color = rgb; isAntiAlias = true }
        // Minimalist geometric mark (beacon + clean bars) — zero font dependency in headless Skia.
        c.drawCircle(36f, 42f, 22f, p)
        c.drawRect(Rect.makeLTRB(76f, 20f, 148f, 36f), p)
        c.drawRect(Rect.makeLTRB(76f, 48f, 210f, 64f), p)
        c.drawRect(Rect.makeLTRB(226f, 20f, 338f, 36f), p)
        c.drawRect(Rect.makeLTRB(226f, 48f, 298f, 64f), p)
        return bmp.asComposeImageBitmap()
    }

    private fun savePng(name: String, img: ImageBitmap) {
        val dir = shotsDir ?: return
        dir.mkdirs()
        val data = Image.makeFromBitmap(img.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG, 100) ?: return
        File(dir, "$name.png").writeBytes(data.bytes)
    }

    @Composable
    private fun Harness(
        isTv: Boolean,
        density: Float,
        mode: ThemeMode,
        lang: String,
        logoForItem: (Item) -> ImageBitmap? = { null },
        content: @Composable (PaddingValues) -> Unit,
    ) {
        val pad = if (isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
        val progress = mapOf(101L to 0.32f, 102L to 0.18f, 201L to 0.55f)
        val remaining = mapOf(101L to 4_320_000L, 102L to 2_880_000L)
        val watched = setOf(104L, 105L)
        val detailsMap = mapOf(101L to auroraDetails, 201L to ep1Details, 202L to ep2Details)
        val infoMap = mapOf(101L to auroraInfo, 201L to ep1Info, 202L to ep2Info)
        CompositionLocalProvider(LocalDensity provides Density(density), LocalAppLanguage provides lang) {
            ProvideLanguage(lang) {
                StreamflixTheme(isTv = isTv, mode = mode) {
                    CompositionLocalProvider(
                        LocalIsTv provides isTv,
                        LocalCardImage provides { item, _ -> posterArt(item.id.toInt()) },
                        LocalCardBackdrop provides { item, _ -> backdropArt(item.id.toInt()) },
                        LocalCardLogo provides { item, _ -> logoForItem(item) },
                        LocalCardProgress provides { id -> progress[id] },
                        LocalCardRemainingMs provides { id -> remaining[id] },
                        LocalCardWatched provides { id -> id in watched },
                        LocalItemDetails provides { id -> detailsMap[id] },
                        LocalItemMediaInfo provides { id -> infoMap[id] },
                        LocalLoadItemDetails provides { item -> detailsMap[item.id] },
                        LocalLoadItemMediaInfo provides { item -> infoMap[item.id] },
                        LocalProfileAvatar provides { null },
                        LocalClockMillis provides { (20L * 60 + 15L) * 60_000L },
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) { content(pad) }
                        }
                    }
                }
            }
        }
    }

    private data class Spec(val name: String, val w: Int, val h: Int, val density: Float, val isTv: Boolean, val mode: ThemeMode, val lang: String)

    @Test fun homeEdgeToEdgeAndMultiSizeShots() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), ContinuePlugin(movies.take(4)), FakeTracksPlugin())))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin(), ContinuePlugin(movies.take(4)), FakeTracksPlugin())))
        val homeState = UiState(screen = Screen.Home, serverName = "Home", rows = homeRows, busy = false)

        listOf(
            Spec("home-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Spec("home-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Spec("home-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Spec("home-tv-hi-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "hi"),
            Spec("home-pixel-en-dark", 411, 915, 1f, false, ThemeMode.DARK, "en"),
            Spec("home-tablet-en-dark", 1280, 800, 1f, false, ThemeMode.DARK, "en"),
            Spec("home-computer-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang) { pad ->
                        HomeScreen(if (s.isTv) tvVm else deskVm, homeState, contentPadding = pad)
                    }
                }
                waitForIdle()
                onNodeWithText(if (s.lang == "hi") "होम" else "Home").assertIsDisplayed()
                onNodeWithText(if (s.lang == "hi") "मेरा मीडिया" else "My Media").assertIsDisplayed()
                onNodeWithText(if (s.lang == "hi") "देखना जारी रखें" else "Continue watching").assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }

    @Test fun wallKindCountsAndSeriesEpisodeRows() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin())))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin())))

        // Series wall counts: "13 series" / "13 सीरीज़"
        listOf("en" to "Series · 13 series", "hi" to "सीरीज़ · 13 सीरीज़").forEach { (lang, expected) ->
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                val state = UiState(screen = Screen.LibraryPage(seriesLib), libraryItems = thirteenSeriesItems, busy = false)
                setContent {
                    Harness(true, 2f, ThemeMode.DARK, lang) { pad ->
                        Box(Modifier.fillMaxSize().padding(pad)) {
                            LibraryScreen(tvVm, state, Screen.LibraryPage(seriesLib))
                        }
                    }
                }
                waitForIdle()
                onNodeWithText(expected).assertIsDisplayed()
                savePng("wall-series-tv-$lang-dark", onRoot().captureToImage())
            }
        }

        // Documents wall counts: "20 files" / "20 फ़ाइलें" — never "films" / "फ़िल्म"
        listOf("en" to "Documents & Files · 20 files", "hi" to "दस्तावेज़ और फ़ाइलें · 20 फ़ाइलें").forEach { (lang, expected) ->
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                val state = UiState(screen = Screen.LibraryPage(docsLib), libraryItems = twentyDocs, busy = false)
                setContent {
                    Harness(true, 2f, ThemeMode.DARK, lang) { pad ->
                        Box(Modifier.fillMaxSize().padding(pad)) {
                            LibraryScreen(tvVm, state, Screen.LibraryPage(docsLib))
                        }
                    }
                }
                waitForIdle()
                onNodeWithText(expected).assertIsDisplayed()
                assertEquals(0, onAllNodesWithText("film", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
                assertEquals(0, onAllNodesWithText("फ़िल्म", substring = true).fetchSemanticsNodes().size)
                savePng("wall-docs-tv-$lang-dark", onRoot().captureToImage())
            }
        }

        // Series page: episode cards must NOT repeat "Maple Station" underneath!
        listOf(
            Spec("series-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Spec("series-computer-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                val state = UiState(screen = Screen.Series(seriesLib, "Maple Station"), libraryItems = seriesEpisodes, busy = false)
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang) { pad ->
                        Box(Modifier.fillMaxSize().padding(pad)) {
                            SeriesScreen(if (s.isTv) tvVm else deskVm, state, Screen.Series(seriesLib, "Maple Station"))
                        }
                    }
                }
                waitForIdle()
                assertEquals(1, onAllNodesWithText("Maple Station", substring = true).fetchSemanticsNodes().size)
                assertTrue(onAllNodesWithText("40 min", substring = true).fetchSemanticsNodes().isNotEmpty(), "episode duration should appear on series page")
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }

    @Test fun detailLogoFallbackEpisodeTitleAndTmdbFooter() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeTracksPlugin())))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin(), FakeTracksPlugin())))
        val whiteLogo = logoMark(Color.WHITE)
        val darkLogo = logoMark(0xFF0F172A.toInt())
        val filmState = UiState(screen = Screen.Detail(auroraDrift), resumeMs = 1_500_000L, watched = false, busy = false)
        val epState = UiState(screen = Screen.Detail(seriesEpisodes[0]), watched = false, busy = false)
        val tmdbEn = "This product uses the TMDB API but is not endorsed or certified by TMDB."
        val tmdbHi = "यह प्रोडक्ट TMDB API का इस्तेमाल करता है, पर TMDB इसका समर्थन या प्रमाणन नहीं करता।"

        // Dark TV film page: crisp white logo + TMDB notice at very bottom below technical footer
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(true, 2f, ThemeMode.DARK, "en", logoForItem = { whiteLogo }) { pad ->
                    DetailScreen(tvVm, filmState, auroraDrift, contentPadding = pad)
                }
            }
            waitForIdle()
            onNodeWithContentDescription("Aurora Drift").assertIsDisplayed()
            val techTop = onNodeWithText("MKV · ", substring = true).getUnclippedBoundsInRoot().top
            val tmdbTop = onNodeWithText(tmdbEn).assertIsDisplayed().getUnclippedBoundsInRoot().top
            assertTrue(tmdbTop > techTop, "TMDB notice must sit underneath the technical footer")
            savePng("detail-film-tv-en-dark", onRoot().captureToImage())
        }

        // Light TV film page with PURE WHITE logo: falls back to dark text title + TMDB notice at bottom!
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(true, 2f, ThemeMode.LIGHT, "en", logoForItem = { whiteLogo }) { pad ->
                    DetailScreen(tvVm, filmState, auroraDrift, contentPadding = pad)
                }
            }
            waitForIdle()
            assertEquals(0, onAllNodesWithContentDescription("Aurora Drift").fetchSemanticsNodes().size, "white logo must fall back to dark text on light theme")
            onNodeWithText("Aurora Drift").assertIsDisplayed()
            onNodeWithText(tmdbEn).assertIsDisplayed()
            savePng("detail-film-tv-en-light-white-logo", onRoot().captureToImage())
        }

        // Episode detail page on TV: series logo + episode title underneath
        runDesktopComposeUiTest(width = 1920, height = 1080) {
            setContent {
                Harness(true, 2f, ThemeMode.DARK, "en", logoForItem = { whiteLogo }) { pad ->
                    DetailScreen(tvVm, epState, seriesEpisodes[0], contentPadding = pad)
                }
            }
            waitForIdle()
            onNodeWithContentDescription("Signal Check").assertIsDisplayed()
            onNodeWithText("Signal Check").assertIsDisplayed()
            onNodeWithText(tmdbEn).assertIsDisplayed()
            savePng("detail-episode-tv-en-dark", onRoot().captureToImage())
        }

        // Pixel, Tablet, Computer light detail pages with dark logo
        listOf(
            Spec("detail-film-pixel-en-light", 411, 915, 1f, false, ThemeMode.LIGHT, "en"),
            Spec("detail-film-tablet-hi-light", 1280, 800, 1f, false, ThemeMode.LIGHT, "hi"),
            Spec("detail-film-computer-en-light", 1440, 900, 1f, false, ThemeMode.LIGHT, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang, logoForItem = { darkLogo }) { pad ->
                        DetailScreen(deskVm, filmState, auroraDrift, contentPadding = pad)
                    }
                }
                waitForIdle()
                onNodeWithText(if (s.lang == "hi") tmdbHi else tmdbEn).assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }

    @Test fun profilesCirclesEqualHeightAndOfflineRetryShots() {
        val tvVm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        val profileState = UiState(screen = Screen.Profiles, profiles = profiles, activeProfile = profiles.first())

        listOf(
            Spec("profiles-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Spec("profiles-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Spec("profiles-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Spec("profiles-pixel-hi-dark", 411, 915, 1f, false, ThemeMode.DARK, "hi"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent {
                    Harness(s.isTv, s.density, s.mode, s.lang) { pad ->
                        Box(Modifier.fillMaxSize().padding(pad)) {
                            ProfilesScreen(if (s.isTv) tvVm else deskVm, profileState)
                        }
                    }
                }
                waitForIdle()
                val c1 = onNodeWithTag("profile-1").getUnclippedBoundsInRoot()
                val c2 = onNodeWithTag("profile-2").getUnclippedBoundsInRoot()
                val h1 = (c1.bottom - c1.top).value
                val h2 = (c2.bottom - c2.top).value
                assertTrue(abs(h1 - h2) <= 1f, "profile cards must have equal height (with/without badges): $h1 vs $h2")
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // Offline / unreachable server screen on TV with primary Retry button (common.retry: "Retry" / "फिर से कोशिश करें").
        val unreachable = ServerLink.entries.first { it != ServerLink.OK && it != ServerLink.SEARCHING }
        val offlineState = UiState(
            screen = Screen.Home,
            serverName = "Lantern Home",
            server = "192.168.1.40:8742",
            link = unreachable,
            rows = homeRows,
            busy = false,
        )
        listOf("en" to "Retry", "hi" to "फिर से कोशिश करें").forEach { (lang, retryLabel) ->
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                setContent {
                    Harness(true, 2f, ThemeMode.DARK, lang) { pad ->
                        HomeScreen(tvVm, offlineState, contentPadding = pad) {
                            ServerSearch(tvVm, offlineState)
                        }
                    }
                }
                waitForIdle()
                onNodeWithText(retryLabel).assertIsDisplayed()
                savePng("offline-tv-$lang-dark", onRoot().captureToImage())
            }
        }
    }
}
