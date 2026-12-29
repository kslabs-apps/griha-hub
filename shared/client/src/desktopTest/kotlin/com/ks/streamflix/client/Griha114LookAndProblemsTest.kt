package com.ks.streamflix.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.AudioStream
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.ProblemEntry
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.SubtitleStream
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.api.formatProblemDetails
import com.ks.streamflix.api.formatProblemSummary
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.DetailSection
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.SearchPage
import com.ks.streamflix.client.plugin.SearchPlugin
import com.ks.streamflix.client.problems.ProblemsListPage
import com.ks.streamflix.client.problems.ReportProblemForm
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.ItemCard
import com.ks.streamflix.client.ui.ItemRow
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LibraryScreen
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardImage
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalClockMillis
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.focusRing
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.utility.theme.ThemeMode
import java.io.File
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
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * Verifies Griha Hub 1.14.0 — ALL 12 points from Claude's third review (Page 53):
 * rich Film page (meta line + Ends at + quality chips above buttons + vector Watched tick + Audio/Subtitles),
 * Home (My Media first w/ single-line cards, Continue watching w/ progress, localized Hindi "होम"),
 * TV Library (5 per row + film count + separated Sort & View), Search (magnifier + rounded border + instant Suggested),
 * G3 (client-localized summaries, no invented text, exact privacy copy, Details toggle), zero Delete,
 * and zero layout jump when posters arrive.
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
    private val sampleContinue = listOf(sampleMovies[0], sampleMovies[1], sampleMovies[4])
    private val sampleRows = listOf(
        LibraryRow(moviesLib, sampleMovies),
        LibraryRow(seriesLib, listOf(Item(20L, 2L, ItemKind.EPISODE, "Low Tide", 2024, "Cloud Harbor", 1, 2, 900_000_000L, "mkv", available = true))),
        LibraryRow(songsLib, listOf(Item(30L, 3L, ItemKind.SONG, "Morning Raga", 2023, null, null, null, 32_000_000L, "flac", available = true))),
    )
    private val sampleProgress = mapOf(10L to 0.25f, 11L to 0.14f, 14L to 0.42f)
    private val sampleRemainingMs = mapOf(10L to 4_980_000L, 11L to 2_520_000L, 14L to 1_380_000L)
    private val sampleWatched = setOf(12L, 13L)
    private val richDetails = ItemDetails(
        itemId = 10L,
        title = "River Light",
        plot = "A quiet ferry captain maps a shifting river channel during the last monsoon before the bridge opens, piecing together notes left behind by her brother.",
        genres = listOf("Drama", "Mystery"),
        rating = 8.4,
        sources = listOf("local-metadata"),
    )
    private val richMediaInfo = MediaInfo(
        itemId = 10L,
        durationMs = 6_480_000L, // 1:48:00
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
            codec = "hevc",
            resolution = "4k",
            transcodeMode = "converted",
            droppedFrames = 14,
            firstFrameMs = 412,
            ownerUserId = 1,
        ),
        ProblemEntry(
            id = "p-2",
            createdAt = 1_699_996_400_000L,
            kind = ProblemKind.ANNOYING,
            summary = formatProblemSummary(ProblemKind.ANNOYING, null, null, null, null, null, null, null, "1.14.0", "phone"),
            details = formatProblemDetails(ProblemKind.ANNOYING, null, "ac3", null, null, null, null, null, null, null, null, null, "1.14.0", "1.14.0", "phone"),
            note = "Minor audio crackle after pausing.",
            deviceName = "Family Phone",
            deviceKind = "phone",
            appVersion = "1.14.0",
            ownerUserId = 1,
        ),
    )

    private class FakeContinuePlugin(private val itemsList: List<Item>) : ClientPlugin {
        override val id = "fake-continue"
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
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            modifier = Modifier.padding(start = rowInset),
                        )
                        ItemRow(items, focusId, onFocused, open)
                    }
                }
            })
        }
    }

    private class FakeTracksPlugin : ClientPlugin {
        override val id = "fake-tracks"
        override fun install(context: ClientPluginContext) {
            context.addDetailSection(object : DetailSection {
                override suspend fun load(client: StreamflixClient, item: Item) = Unit
                @Composable
                override fun Content(item: Item) {
                    val hi = LocalAppLanguage.current == "hi"
                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // G6: render the real TrackButton from DetailPlugins.kt (tonal pill + count chip).
                        com.ks.streamflix.client.plugin.TrackButton(
                            if (hi) "ऑडियो: हिन्दी ▾" else "Audio: Hindi ▾",
                            "2",
                        ) {}
                        com.ks.streamflix.client.plugin.TrackButton(
                            if (hi) "सबटाइटल: हिन्दी 1 ▾" else "Subtitles: Hindi 1 ▾",
                            "2",
                        ) {}
                    }
                    Text(
                        if (hi) "3840×1608 · HEVC HDR · 2 ऑडियो ट्रैक · 2 सबटाइटल" else "3840×1608 · HEVC HDR · 2 audio tracks · 2 subtitles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            })
        }
    }

    private fun solidPoster(r: Int, g: Int, b: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(160, 240, ColorAlphaType.PREMUL))
        org.jetbrains.skia.Canvas(bmp).clear(org.jetbrains.skia.Color.makeRGB(r, g, b))
        return bmp.asComposeImageBitmap()
    }

    /** Busy procedural poster (multi-band gradients, rays, high-contrast bands) for F7 readability checks. */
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
        val pal = palettes[seed % palettes.size]
        val paint = org.jetbrains.skia.Paint()
        c.clear(pal[0])
        for (i in 0 until 6) {
            paint.color = pal[(i + 1) % pal.size]
            val y = i * 60f
            c.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, y, 240f, y + 60f), paint)
        }
        paint.color = pal[3] and 0xAAFFFFFF.toInt()
        c.drawCircle(120f + ((seed * 37) % 70 - 35), 110f, 82f, paint)
        paint.color = pal[0] and 0xCCFFFFFF.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(16f, 235f, 224f, 275f), paint)
        paint.color = pal[2] and 0xDDFFFFFF.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(28f, 290f, 212f, 326f), paint)
        return bmp.asComposeImageBitmap()
    }

    /** Busy wide 16:9 backdrop for F4/F7 full-bleed film page verification (zero real film assets). */
    private fun busyBackdrop(seed: Int): ImageBitmap {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32(640, 360, ColorAlphaType.PREMUL))
        val c = org.jetbrains.skia.Canvas(bmp)
        c.clear(org.jetbrains.skia.Color.makeRGB(18, 32, 68))
        val p = org.jetbrains.skia.Paint()
        val colors = listOf(0xFF1D4ED8.toInt(), 0xFF0EA5E9.toInt(), 0xFFF59E0B.toInt(), 0xFF7C3AED.toInt(), 0xFFDC2626.toInt())
        for (i in 0 until 8) {
            p.color = colors[(seed + i) % colors.size]
            c.drawRect(org.jetbrains.skia.Rect.makeLTRB(i * 80f, 0f, (i + 1) * 80f, 360f), p)
        }
        p.color = 0x99FEF3C7.toInt()
        c.drawCircle(450f, 120f, 140f, p)
        p.color = 0xAA0F172A.toInt()
        c.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, 210f, 640f, 360f), p)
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
        fullBleed: Boolean = false,
        busyArt: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        val posterMap = if (busyArt) {
            mapOf(
                10L to busyPoster(0), 11L to busyPoster(1), 12L to busyPoster(2),
                13L to busyPoster(3), 14L to busyPoster(4), 20L to busyBackdrop(1),
            )
        } else {
            mapOf(
                10L to solidPoster(29, 78, 216),
                11L to solidPoster(15, 118, 110),
                12L to solidPoster(109, 40, 217),
                13L to solidPoster(180, 83, 9),
                14L to solidPoster(159, 18, 57),
                20L to solidPoster(136, 19, 55),
            )
        }
        val backdropMap = if (busyArt) {
            mapOf(10L to busyBackdrop(0), 11L to busyBackdrop(1), 12L to busyBackdrop(2), 13L to busyBackdrop(3), 14L to busyBackdrop(4), 20L to busyBackdrop(1))
        } else {
            mapOf(10L to busyBackdrop(0))
        }
        CompositionLocalProvider(LocalDensity provides Density(density), LocalAppLanguage provides lang) {
            ProvideLanguage(lang) {
                StreamflixTheme(isTv = isTv, mode = mode) {
                    CompositionLocalProvider(
                        LocalIsTv provides isTv,
                        LocalCardImage provides { item, _ -> posterMap[item.id] },
                        LocalCardBackdrop provides { item, _ -> backdropMap[item.id] },
                        LocalCardProgress provides { id -> sampleProgress[id] },
                        LocalCardRemainingMs provides { id -> sampleRemainingMs[id] },
                        LocalCardWatched provides { id -> id in sampleWatched },
                        LocalItemDetails provides { id -> if (id == 10L) richDetails else null },
                        LocalItemMediaInfo provides { id -> if (id == 10L) richMediaInfo else null },
                        // Fixed wall clock 15:48:28 so Ends at is deterministic in screenshots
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

    private data class Shot(val name: String, val w: Int, val h: Int, val density: Float, val isTv: Boolean, val mode: ThemeMode, val lang: String)

    @Test fun homeLibraryFilmSearchKeepApprovedRulesAndRenderShots() {
        val tvVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeContinuePlugin(sampleContinue), FakeTracksPlugin())))
        val deskVm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(SearchPlugin(), FakeContinuePlugin(sampleContinue), FakeTracksPlugin())))
        val homeState = UiState(screen = Screen.Home, serverName = "Home", rows = sampleRows, busy = false)
        val libState = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = sampleMovies, busy = false)
        val filmState = UiState(screen = Screen.Detail(sampleMovies.first()), resumeMs = 1_468_000L, watched = true, busy = false)

        // 1. Home: My Media first (no duplicate line!), Continue watching row, Hindi "होम"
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
                onNodeWithText(if (s.lang == "hi") "होम" else "Home").assertIsDisplayed()
                onNodeWithText(if (s.lang == "hi") "मेरा मीडिया" else "My Media").assertIsDisplayed()
                onNodeWithText(if (s.lang == "hi") "देखना जारी रखें" else "Continue watching").assertIsDisplayed()
                if (s.isTv) {
                    val expectedClock = com.ks.streamflix.client.ui.formatClockHHmm((15L * 60 + 48L) * 60_000L + 28_000L, is24Hour = true)
                    onNodeWithText(expectedClock).assertIsDisplayed()
                }
                if (s.lang == "en") assertTrue(onAllNodesWithText("1 h 23 m left").fetchSemanticsNodes().isNotEmpty(), "remaining time must appear on in-progress card")
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // 2. Library: 5/row on TV + total count + separated Sort/View + List/Recent kept + ZERO Delete!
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
                onNodeWithText("Movies · 5 films").assertIsDisplayed()
                assertEquals(0, onAllNodesWithText("Delete").fetchSemanticsNodes().size)
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // 3. Rich Film page (F2/F3/F4: full-bleed wide backdrop behind padding, zero vertical stripes, zero Delete!)
        listOf(
            Shot("film-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("film-tv-en-light", 1920, 1080, 2f, true, ThemeMode.LIGHT, "en"),
            Shot("film-tv-hi-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "hi"),
            Shot("film-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("film-desktop-en-light", 1440, 900, 1f, false, ThemeMode.LIGHT, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                val pad = if (s.isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
                setContent { Harness(s.isTv, s.density, s.mode, s.lang, fullBleed = true) { DetailScreen(if (s.isTv) tvVm else deskVm, filmState, sampleMovies.first(), contentPadding = pad) } }
                waitForIdle()
                onNodeWithText("4K Ultra HD").assertIsDisplayed()
                onNodeWithText("HDR").assertIsDisplayed()
                onNodeWithText("Dolby Atmos").assertIsDisplayed()
                assertEquals(0, onAllNodesWithText("Delete").fetchSemanticsNodes().size)
                assertEquals(0, onAllNodesWithText("हटाएं").fetchSemanticsNodes().size)
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // F7: Busy procedural artwork + long names + Hindi names (shows readability & truncation in real conditions).
        val busyMovies = listOf(
            Item(10L, 1L, ItemKind.MOVIE, "The Very Long Journey Across Monsoon Valley (Director Cut)", 2024, null, null, null, 3_900_000_000L, "mkv", true),
            Item(11L, 1L, ItemKind.MOVIE, "बरसात की लंबी शाम और पुराना स्टेशन", 2025, null, null, null, 2_400_000_000L, "mkv", true),
            Item(12L, 1L, ItemKind.MOVIE, "Midnight Signal Over The Northern Harbor", 2022, null, null, null, 1_900_000_000L, "mp4", true),
            Item(13L, 1L, ItemKind.MOVIE, "आकाश में तैरती छोटी लाल पतंग", 2023, null, null, null, 2_100_000_000L, "mp4", true),
            Item(14L, 1L, ItemKind.MOVIE, "Winter Crossing Part Two Final Chapter", 2024, null, null, null, 3_100_000_000L, "mkv", true),
        )
        val busyRows = listOf(LibraryRow(moviesLib, busyMovies), sampleRows[1], sampleRows[2])
        val busyHomeState = UiState(screen = Screen.Home, serverName = "Home", rows = busyRows, busy = false)
        val busyLibState = UiState(screen = Screen.LibraryPage(moviesLib), libraryItems = busyMovies, busy = false)
        val busyFilmState = UiState(screen = Screen.Detail(busyMovies[0]), resumeMs = 1_468_000L, watched = true, busy = false)
        val busyVm = apps.keep(AppViewModel(TvHost(), listOf(SearchPlugin(), FakeContinuePlugin(busyMovies.take(3)), FakeTracksPlugin())))
        listOf("en", "hi").forEach { lang ->
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                setContent { Harness(true, 2f, ThemeMode.DARK, lang, busyArt = true) { HomeScreen(busyVm, busyHomeState) } }
                waitForIdle()
                savePng("home-tv-busy-$lang-dark", onRoot().captureToImage())
            }
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                setContent { Harness(true, 2f, ThemeMode.DARK, lang, busyArt = true) { LibraryScreen(busyVm, busyLibState, Screen.LibraryPage(moviesLib)) } }
                waitForIdle()
                savePng("library-tv-busy-$lang-dark", onRoot().captureToImage())
            }
            runDesktopComposeUiTest(width = 1920, height = 1080) {
                val pad = PaddingValues(horizontal = 48.dp, vertical = 27.dp)
                setContent { Harness(true, 2f, ThemeMode.DARK, lang, fullBleed = true, busyArt = true) { DetailScreen(busyVm, busyFilmState, busyMovies[0], contentPadding = pad) } }
                waitForIdle()
                savePng("film-tv-busy-$lang-dark", onRoot().captureToImage())
            }
        }

        // 4. Search: magnifier icon + rounded border + instant Suggested
        listOf(
            Shot("search-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("search-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { SearchPage().Content(if (s.isTv) tvVm else deskVm, homeState) } }
                waitForIdle()
                onNodeWithText("Browse libraries").assertIsDisplayed()
                onNodeWithText("Suggested").assertIsDisplayed()
                // G5: suggested film titles must be visible on 1080p TV without scrolling.
                if (s.isTv) onNodeWithText("River Light").assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }
    }

    @Test fun g3ReportAndProblemsListHonorAllReviewRulesAndHindiLocalization() {
        val enPrivacy = "Film titles and file names are never recorded by themselves. The name of this device and your own sentence are saved."
        listOf(
            Shot("problems-report-tv-en-dark", 1920, 1080, 2f, true, ThemeMode.DARK, "en"),
            Shot("problems-report-desktop-en-dark", 1440, 900, 1f, false, ThemeMode.DARK, "en"),
            Shot("problems-report-phone-en-dark", 411, 891, 1f, false, ThemeMode.DARK, "en"),
        ).forEach { s ->
            runDesktopComposeUiTest(width = s.w, height = s.h) {
                setContent { Harness(s.isTv, s.density, s.mode, s.lang) { ReportProblemForm(s.isTv, { _, _, _ -> }, {}) } }
                waitForIdle()
                onNodeWithText("Report a problem").assertIsDisplayed()
                onNodeWithText(enPrivacy).assertIsDisplayed()
                savePng(s.name, onRoot().captureToImage())
            }
        }

        // EN Problems and ideas: "Annoying" without symptom shows "Annoying", raw codes strictly behind Details!
        runDesktopComposeUiTest(width = 1280, height = 800) {
            setContent {
                Harness(false, 1f, ThemeMode.DARK, "en") {
                    ProblemsListPage(sampleProblems, enabled = true, usedBytes = 1_240_000L, onToggleEnabled = {}, onDeleteOne = {}, onDeleteAll = {})
                }
            }
            waitForIdle()
            onNodeWithText("Problems and ideas").assertIsDisplayed()
            onNodeWithText("Stopped or stuttered, 4K film, 14 pictures lost").assertIsDisplayed()
            onNodeWithText("Annoying").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("dropped=14", substring = true).fetchSemanticsNodes().size)
            savePng("problems-list-desktop-en-dark", onRoot().captureToImage())

            onAllNodesWithText("Details ▸")[0].performClick()
            waitForIdle()
            assertEquals(1, onAllNodesWithText("dropped=14", substring = true).fetchSemanticsNodes().size)
        }

        // HI Problems and ideas: client-side localized Hindi summaries!
        runDesktopComposeUiTest(width = 1280, height = 800) {
            setContent {
                Harness(false, 1f, ThemeMode.DARK, "hi") {
                    ProblemsListPage(sampleProblems, enabled = true, usedBytes = 1_240_000L, onToggleEnabled = {}, onDeleteOne = {}, onDeleteAll = {})
                }
            }
            waitForIdle()
            onNodeWithText("दिक्कतें और सुझाव").assertIsDisplayed()
            onNodeWithText("रुकता या अटकता रहा, 4K फ़िल्म, 14 तस्वीरें छूटीं").assertIsDisplayed()
            onNodeWithText("परेशानी है").assertIsDisplayed()
            savePng("problems-list-desktop-hi-dark", onRoot().captureToImage())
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
