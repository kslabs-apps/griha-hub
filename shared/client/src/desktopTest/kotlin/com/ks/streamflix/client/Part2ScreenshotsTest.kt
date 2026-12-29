package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.SearchPlugin
import com.ks.streamflix.client.settings.LayoutMode
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.ItemRow
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardBlurredImage
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardImageIsFrame
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalClockMillis
import com.ks.streamflix.client.ui.LocalHomeHorizontalInset
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.LocalLibraryWatchedLoaded
import com.ks.streamflix.client.ui.LocalPeekCardBackdrop
import com.ks.streamflix.client.ui.LocalPeekCardBlurredImage
import com.ks.streamflix.client.ui.LocalPeekCardImage
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader

/**
 * Generates invented-title before/after screenshots for Page 60 Part 2.
 * Runs only when `-Dgriha.shots.dir=/path/to/dir` is supplied.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class Part2ScreenshotsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()
    private val shotsDir = (System.getenv("GRIHA_SHOTS_DIR") ?: System.getProperty("griha.shots.dir"))?.takeIf { it.isNotBlank() }?.let(::File)

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun save(name: String, bitmap: ImageBitmap) {
        val dir = shotsDir ?: return
        dir.mkdirs()
        val data = Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG) ?: return
        File(dir, "$name.png").writeBytes(data.bytes)
    }

    private fun gradientArt(w: Int, h: Int, seed: Int, brightBottom: Boolean = false): ImageBitmap {
        val palette = listOf(
            Color.makeARGB(255, 29, 78, 216) to Color.makeARGB(255, 14, 165, 233),
            Color.makeARGB(255, 124, 45, 18) to Color.makeARGB(255, 234, 88, 12),
            Color.makeARGB(255, 6, 78, 59) to Color.makeARGB(255, 16, 185, 129),
            Color.makeARGB(255, 88, 28, 135) to Color.makeARGB(255, 192, 38, 211),
            Color.makeARGB(255, 136, 19, 55) to Color.makeARGB(255, 244, 63, 94),
            Color.makeARGB(255, 30, 58, 138) to Color.makeARGB(255, 99, 102, 241),
        )
        val (c1, c2) = palette[kotlin.math.abs(seed) % palette.size]
        val top = if (brightBottom) Color.makeARGB(255, 245, 245, 248) else c1
        val bot = if (brightBottom) Color.makeARGB(255, 255, 255, 255) else c2
        return Bitmap().apply {
            allocPixels(ImageInfo.makeN32(w, h, ColorAlphaType.PREMUL))
            val c = Canvas(this)
            val steps = 24
            val r1 = (top ushr 16) and 0xFF; val g1 = (top ushr 8) and 0xFF; val b1 = top and 0xFF
            val r2 = (bot ushr 16) and 0xFF; val g2 = (bot ushr 8) and 0xFF; val b2 = bot and 0xFF
            for (s in 0 until steps) {
                val t = s.toFloat() / (steps - 1)
                val p = Paint().apply {
                    color = Color.makeARGB(
                        255,
                        (r1 + (r2 - r1) * t).toInt(),
                        (g1 + (g2 - g1) * t).toInt(),
                        (b1 + (b2 - b1) * t).toInt(),
                    )
                }
                val y0 = h.toFloat() * s / steps
                val y1 = h.toFloat() * (s + 1) / steps + 1f
                c.drawRect(Rect.makeLTRB(0f, y0, w.toFloat(), y1), p)
            }
            val accent = Paint().apply { color = Color.makeARGB(90, 255, 255, 255) }
            c.drawCircle(w * 0.68f, h * 0.34f, minOf(w, h) * 0.22f, accent)
        }.asComposeImageBitmap()
    }

    private fun blurredPoster(src: ImageBitmap): ImageBitmap {
        val w = 24
        val h = maxOf(1, (src.height.toFloat() * w / src.width).toInt())
        val dst = Bitmap().apply { allocPixels(ImageInfo.makeN32(w, h, ColorAlphaType.PREMUL)) }
        val c = Canvas(dst)
        val srcImg = Image.makeFromBitmap(src.asSkiaBitmap())
        c.drawImageRect(srcImg, Rect.makeWH(src.width.toFloat(), src.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()))
        return dst.asComposeImageBitmap()
    }

    private val moviesLib = Library(1L, "Movies", LibraryKind.MOVIES, emptyList(), 16)
    private val showsLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), 15)
    private val songsLib = Library(3L, "Songs", LibraryKind.SONGS, emptyList(), 12)
    private val photosLib = Library(4L, "Photos", LibraryKind.PHOTOS, emptyList(), 48)
    private val docsLib = Library(5L, "Documents", LibraryKind.DOCUMENTS, emptyList(), 9)

    private val movies: List<Item> = (1..16).map { i ->
        val titles = listOf(
            "Amber Ridge", "Harbor Lantern", "Northbound Express", "Quiet Meridian",
            "Cedar Valley", "Cobalt Sky", "Glass Compass", "Copper Signal",
            "Meadow Line", "Silver Drift", "Willow Crossing", "Iron Coast",
            "Paper Horizon", "Starlight Ferry", "Pine Hollow", "Dawn Crossing",
        )
        Item(
            id = 100L + i,
            libraryId = 1L,
            kind = ItemKind.MOVIE,
            title = titles[i - 1],
            year = 2014 + (i % 12),
            size = 1_400_000_000L + i * 50_000_000L,
            container = "mkv",
            available = true,
            durationMs = (95L + i * 5L) * 60_000L,
            rating = 6.2 + (i % 3) * 0.7,
            genres = listOf(if (i % 2 == 0) "Drama" else "Mystery", if (i % 3 == 0) "Thriller" else "Adventure"),
            plotLine = "An engineer uncovers a forgotten signal station above the valley and charts a quiet path home.",
        )
    }

    private val episodes: List<Item> = (1..15).flatMap { sIdx ->
        val epCount = if (sIdx == 1) 6 else 2
        val seasons = if (sIdx == 1) 2 else 1
        (1..epCount).map { eIdx ->
            val season = if (seasons == 2 && eIdx > 3) 2 else 1
            val epNum = if (season == 2) eIdx - 3 else eIdx
            val epTitle = if (sIdx == 1 && eIdx == 2) "Episode $epNum" else "Signal $epNum"
            Item(
                id = 1000L + sIdx * 20L + eIdx,
                libraryId = 2L,
                kind = ItemKind.EPISODE,
                title = epTitle,
                year = 2024,
                series = "Beacon Line ${sIdx.toString().padStart(2, '0')}",
                season = season,
                episode = epNum,
                size = 650_000_000L,
                container = "mkv",
                available = true,
                durationMs = (42L + eIdx * 2L) * 60_000L,
                rating = 7.8,
                genres = listOf("Drama", "Sci-Fi"),
                plotLine = "A crew tracks repeating weather beacons across coastal islands.",
                displayTitle = if (sIdx == 1 && eIdx == 2) null else "Daylight Check $epNum",
            )
        }
    }

    private val songs = (1..4).map { Item(300L + it, 3L, ItemKind.SONG, "Track $it", 2023, size = 8_000_000L, container = "flac") }
    private val photos = (1..4).map { Item(400L + it, 4L, ItemKind.PHOTO, "Photo $it", 2025, size = 3_000_000L, container = "jpg") }
    private val docs = (1..3).map { Item(500L + it, 5L, ItemKind.DOCUMENT, "Guide $it", 2025, size = 400_000L, container = "pdf") }

    private val allRows = listOf(
        LibraryRow(moviesLib, movies),
        LibraryRow(showsLib, episodes),
        LibraryRow(songsLib, songs),
        LibraryRow(photosLib, photos),
        LibraryRow(docsLib, docs),
    )

    private val continueItems = listOf(movies[0], episodes[1], movies[2])
    private val watchedIds = setOf(episodes[0].id)
    private val progressMap = mapOf(movies[0].id to 0.42f, episodes[1].id to 0.65f, movies[2].id to 0.25f)
    private val remainingMap = mapOf(movies[0].id to 48L * 60_000L, episodes[1].id to 16L * 60_000L, movies[2].id to 78L * 60_000L)

    private val seriesDetails = ItemDetails(
        itemId = episodes.first().id,
        title = "Beacon Line 01",
        plot = "Along a stormy stretch of coast, a radio watch team uncovers archived broadcasts predicting ships that have not yet sailed.",
        genres = listOf("Drama", "Mystery"),
        rating = 8.2,
        images = listOf(ImageKind.POSTER, ImageKind.BACKDROP),
        sources = listOf("tmdb"),
    )

    private fun hostFor(isTv: Boolean) = if (isTv) TvHost() else object : PlatformHost by TvHost() {
        override val isTv = false
    }

    private fun continuePlugin(): ClientPlugin = object : ClientPlugin {
        override val id = "shot-continue"
        override fun install(context: ClientPluginContext) {
            context.setSearchPage {
                object : com.ks.streamflix.client.plugin.PluginPage {
                    @Composable override fun Content(vm: AppViewModel, state: UiState) {}
                }
            }
            context.addHomeSection(object : HomeSection {
                override var items: List<Item> = continueItems
                override suspend fun refresh(client: StreamflixClient) {}
                @Composable override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                    ItemRow(items, focusId, onFocused, wideOnly = true, open = open)
                }
            })
        }
    }

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        isTv: Boolean,
        dark: Boolean,
        lang: String,
        fontScale: Float = 1f,
        content: @Composable (AppViewModel) -> Unit,
    ) {
        val density = 2f
        runDesktopComposeUiTest((widthDp * density).toInt(), (heightDp * density).toInt()) {
            val vm = apps.keep(AppViewModel(hostFor(isTv), listOf(continuePlugin())))
            val posterCache = HashMap<Long, ImageBitmap>()
            val backdropCache = HashMap<Long, ImageBitmap>()
            val blurCache = HashMap<Long, ImageBitmap>()
            fun poster(item: Item): ImageBitmap = posterCache.getOrPut(item.id) {
                gradientArt(200, 300, item.id.toInt(), brightBottom = item.id == 401L)
            }
            fun backdrop(item: Item): ImageBitmap? =
                if (item.id == movies[0].id) null // exercise C1 poster fallback inside 16:9 Continue Watching
                else backdropCache.getOrPut(item.id) { gradientArt(480, 270, item.id.toInt() + 7, brightBottom = item.id == 401L) }

            setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(density, fontScale),
                    LocalIsTv provides isTv,
                    LocalAppLanguage provides lang,
                    LocalClockMillis provides { 1_767_000_000_000L },
                    LocalHomeHorizontalInset provides if (isTv) 16.dp else 12.dp,
                    LocalCardImage provides { item, _ -> poster(item) },
                    LocalCardBackdrop provides { item, _ -> backdrop(item) },
                    LocalPeekCardImage provides { item, _ -> poster(item) },
                    LocalPeekCardBackdrop provides { item, _ -> backdrop(item) },
                    LocalCardBlurredImage provides { item, _ -> blurCache.getOrPut(item.id) { blurredPoster(poster(item)) } },
                    LocalPeekCardBlurredImage provides { item, _ -> blurCache.getOrPut(item.id) { blurredPoster(poster(item)) } },
                    LocalCardImageIsFrame provides { item -> item.id == movies[2].id },
                    LocalCardProgress provides { id -> progressMap[id] },
                    LocalCardRemainingMs provides { id -> remainingMap[id] },
                    LocalCardWatched provides { id -> id in watchedIds },
                    LocalLibraryWatchedLoaded provides { true },
                    LocalItemDetails provides { id -> if (id == episodes.first().id) seriesDetails else null },
                    LocalItemMediaInfo provides { null },
                ) {
                    ProvideLanguage(lang) {
                        StreamflixTheme(isTv = isTv, mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                Box(Modifier.fillMaxSize()) {
                                    content(vm)
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            save(name, onRoot().captureToImage())
        }
    }

    @Test fun captureAll() {
        if (shotsDir == null) return
        val baseHome = UiState(
            screen = Screen.Home,
            serverName = "Home Hub",
            profile = "Aarav",
            activeProfile = Profile(1L, "Aarav"),
            rows = allRows,
            link = ServerLink.OK,
        )
        val listState = UiState(
            screen = Screen.LibraryPage(moviesLib),
            libraryItems = movies,
            layout = LayoutMode.List,
            link = ServerLink.OK,
        )
        val seriesState = UiState(
            screen = Screen.Series(showsLib, "Beacon Line 01"),
            libraryItems = episodes + Item(1999L, 2L, ItemKind.EPISODE, "Coastline Special", 2025, "Beacon Line 01", 0, 1, 300_000_000L, "mkv", true, durationMs = 1_200_000L),
            layout = LayoutMode.Grid,
            link = ServerLink.OK,
        )
        // TV 960x540 (light + dark, EN + HI, fontScale 1.3)
        for (dark in listOf(true, false)) {
            val t = if (dark) "dark" else "light"
            render("tv-home-$t-en", 960, 540, true, dark, "en") { HomeScreen(it, baseHome) }
            render("tv-list-$t-en", 960, 540, true, dark, "en") { LibraryScreen(it, listState, Screen.LibraryPage(moviesLib)) }
            render("tv-series-$t-en", 960, 540, true, dark, "en") {
                SeriesScreen(it, seriesState, Screen.Series(showsLib, "Beacon Line 01"), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 27.dp))
            }
        }
        render("tv-home-dark-hi", 960, 540, true, true, "hi") { HomeScreen(it, baseHome) }
        render("tv-list-dark-hi", 960, 540, true, true, "hi") { LibraryScreen(it, listState, Screen.LibraryPage(moviesLib)) }
        render("tv-series-dark-hi", 960, 540, true, true, "hi") {
            SeriesScreen(it, seriesState, Screen.Series(showsLib, "Beacon Line 01"), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 27.dp))
        }
        render("tv-home-dark-en-fs13", 960, 540, true, true, "en", 1.3f) { HomeScreen(it, baseHome) }
        render("tv-list-dark-en-fs13", 960, 540, true, true, "en", 1.3f) { LibraryScreen(it, listState, Screen.LibraryPage(moviesLib)) }
        render("tv-series-dark-en-fs13", 960, 540, true, true, "en", 1.3f) {
            SeriesScreen(it, seriesState, Screen.Series(showsLib, "Beacon Line 01"), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 27.dp))
        }

        // Phone 412x915
        for (dark in listOf(true, false)) {
            val t = if (dark) "dark" else "light"
            render("phone-home-$t-en", 412, 915, false, dark, "en") { HomeScreen(it, baseHome) }
            render("phone-series-$t-en", 412, 915, false, dark, "en") {
                SeriesScreen(it, seriesState, Screen.Series(showsLib, "Beacon Line 01"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp))
            }
        }

        // Tablet / Desktop 1280x800
        for (dark in listOf(true, false)) {
            val t = if (dark) "dark" else "light"
            render("desktop-home-$t-en", 1280, 800, false, dark, "en") { HomeScreen(it, baseHome) }
            render("desktop-list-$t-en", 1280, 800, false, dark, "en") { LibraryScreen(it, listState, Screen.LibraryPage(moviesLib)) }
            render("desktop-series-$t-en", 1280, 800, false, dark, "en") {
                SeriesScreen(it, seriesState, Screen.Series(showsLib, "Beacon Line 01"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp))
            }
        }
    }
}
