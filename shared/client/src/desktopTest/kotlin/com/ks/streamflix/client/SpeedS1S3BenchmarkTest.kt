package com.ks.streamflix.client

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.ServerInfo
import com.ks.streamflix.api.Session
import com.ks.streamflix.api.User
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.playback.Viewer
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.HomeScreen
import com.ks.streamflix.client.ui.LibraryRow
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString

/**
 * Repeatable median-of-10 benchmark for Page 60 S1, S2, and S3.
 * Measures real AppViewModel.refreshHome() latency (S1), HomeScreen grouping/sorting work on
 * unrelated recompositions (S2), and SeriesCard unwatched count evaluations on unrelated progress
 * changes (S3).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class SpeedS1S3BenchmarkTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    @Test fun s1_loadRowsLatencyMedian10() {
        val libs = (1L..5L).map { id ->
            Library(id, "Lib $id", if (id == 2L) LibraryKind.SHOWS else LibraryKind.MOVIES, emptyList(), 10)
        }
        val itemsByLib = libs.associate { lib ->
            lib.id to (1..10).map { idx ->
                val itemId = lib.id * 100L + idx
                if (lib.kind == LibraryKind.SHOWS) {
                    Item(itemId, lib.id, ItemKind.EPISODE, "Episode $idx", 2024, "Series ${lib.id}", 1, idx, 1000L, "mkv", true)
                } else {
                    Item(itemId, lib.id, ItemKind.MOVIE, "Film $itemId", 2024, null, null, null, 1000L, "mkv", true)
                }
            }
        }
        val libsJson = ApiV1.json.encodeToString(LibraryList(libs)).encodeToByteArray()
        val infoJson = ApiV1.json.encodeToString(ServerInfo("Bench", "1.0.0", setupNeeded = false, serverId = "srv")).encodeToByteArray()
        val delayMs = 40L
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                return when {
                    url.endsWith(ApiV1.INFO) -> HttpResponse(200, infoJson)
                    url.contains(ApiV1.LIBRARIES) -> HttpResponse(200, libsJson)
                    url.contains("${ApiV1.ITEMS}?library=") -> {
                        val libId = url.substringAfter("library=").substringBefore('&').toLong()
                        delay(delayMs)
                        val json = ApiV1.json.encodeToString(ItemList(itemsByLib[libId].orEmpty())).encodeToByteArray()
                        HttpResponse(200, json)
                    }
                    else -> HttpResponse(200, "{}".encodeToByteArray())
                }
            }
        }
        val settings = MemorySettings().apply {
            putString(SettingKeys.SERVER, "http://127.0.0.1:9")
            putString(SettingKeys.TOKEN, "tok")
        }
        val host = object : PlatformHost {
            override val isTv = true
            override val settings = settings
            override val transport = transport
            override val preferredLanguages = listOf("en")
            override val appVersion = "test"
            override val hasPlayer = true
            override suspend fun discover() = emptyList<FoundServer>()
            @Composable override fun Player(request: PlayRequest, onProgress: (Long, Long) -> Unit, onExit: (Long, Long) -> Unit, onFailure: (PlaybackProblem, Long) -> Boolean, onNext: (Long, Viewer) -> Unit) = Unit
            override fun openExternally(url: String) = false
        }
        val vm = apps.keep(AppViewModel(host, emptyList(), watchServer = false))
        // Wait for initial load
        val deadline0 = System.nanoTime() + 5_000_000_000L
        while (vm.state.value.rows.size < 5 && System.nanoTime() < deadline0) Thread.sleep(2)
        assertTrue(vm.state.value.rows.size == 5, "Initial rows should load: ${vm.state.value.rows.size}")

        val times = mutableListOf<Double>()
        repeat(10) {
            val beforeVersion = vm.state.value.homeVersion
            val start = System.nanoTime()
            vm.refreshHome()
            val deadline = start + 5_000_000_000L
            while (vm.state.value.homeVersion == beforeVersion && System.nanoTime() < deadline) Thread.sleep(1)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            times += elapsedMs
            // Confirm order preserved
            assertTrue(vm.state.value.rows.map { it.library.id } == listOf(1L, 2L, 3L, 4L, 5L))
        }
        println("BENCH S1 (5 libs x 40ms): median=${"%.1f".format(median(times))} ms, runs=${times.map { "%.1f".format(it) }}")
    }

    @Test fun s2_groupAndSortOnRecompositionMedian10() = runDesktopComposeUiTest(1920, 1080) {
        val showsLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), 500)
        val episodes = (1..500).map { i ->
            val s = (i - 1) / 10 + 1
            val ep = (i - 1) % 10 + 1
            Item(i.toLong(), 2L, ItemKind.EPISODE, "Episode $ep", 2024, "Show ${s.toString().padStart(2, '0')}", 1, ep, 1000L, "mkv", true)
        }
        val rows = listOf(LibraryRow(showsLib, episodes, 0))
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        var state by mutableStateOf(UiState(screen = Screen.Home, rows = rows, link = ServerLink.OK, busy = false))
        var tick by mutableIntStateOf(0)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column {
                                Text("tick=$tick")
                                HomeScreen(vm, state)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        // Warmup
        tick++
        state = state.copy(homeVersion = tick)
        waitForIdle()

        val times = mutableListOf<Double>()
        repeat(10) {
            val start = System.nanoTime()
            repeat(20) {
                tick++
                state = state.copy(homeVersion = tick)
                waitForIdle()
            }
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            times += elapsedMs
        }
        println("BENCH S2 (HomeScreen 500 eps, 20 recomps): median=${"%.1f".format(median(times))} ms, runs=${times.map { "%.1f".format(it) }}")

        // Direct measurement of unmemoized 20x groupSeries(500) vs 1x remembered call
        val direct20 = mutableListOf<Double>()
        val direct1 = mutableListOf<Double>()
        repeat(10) {
            val s20 = System.nanoTime()
            repeat(20) { com.ks.streamflix.client.ui.groupSeries(episodes) }
            direct20 += (System.nanoTime() - s20) / 1_000_000.0
            val s1 = System.nanoTime()
            com.ks.streamflix.client.ui.groupSeries(episodes)
            direct1 += (System.nanoTime() - s1) / 1_000_000.0
        }
        println("BENCH S2-direct (500 eps): 20x=${"%.2f".format(median(direct20))} ms vs 1x=${"%.2f".format(median(direct1))} ms")
    }

    @Test fun s3_seriesCardWatchedReadsOnUnrelatedChangeMedian10() = runDesktopComposeUiTest(1920, 1080) {
        val showsLib = Library(2L, "Series", LibraryKind.SHOWS, emptyList(), 100)
        val episodes = (1..10).flatMap { s ->
            (1..10).map { e ->
                Item((s * 100 + e).toLong(), 2L, ItemKind.EPISODE, "Ep $e", 2024, "Show ${s.toString().padStart(2, '0')}", 1, e, 1000L, "mkv", true)
            }
        }
        val rows = listOf(LibraryRow(showsLib, episodes, 0))
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Home, rows = rows, link = ServerLink.OK, busy = false)
        val watched = mutableStateMapOf<Long, Boolean>()
        val reads = AtomicInteger(0)
        val isWatched: (Long) -> Boolean = { id ->
            reads.incrementAndGet()
            watched[id] == true
        }
        var trigger by mutableIntStateOf(0)

        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f),
                LocalIsTv provides true,
                LocalAppLanguage provides "en",
                LocalCardWatched provides isWatched,
            ) {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column {
                                Text("t=$trigger")
                                HomeScreen(vm, state)
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        val readCounts = mutableListOf<Double>()
        repeat(10) { iter ->
            reads.set(0)
            repeat(10) { step ->
                // Insert a brand-new unrelated item id (as refreshLibrary does for another library)
                watched[99_999L + iter * 100L + step] = true
                trigger = iter * 100 + step
                waitForIdle()
            }
            readCounts += reads.get().toDouble()
        }
        println("BENCH S3 (visible SeriesCards x 10 eps, 10 unrelated new keys): medianReads=${median(readCounts)}, runs=$readCounts")
    }
}
