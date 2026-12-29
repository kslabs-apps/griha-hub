package com.ks.streamflix.client

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.ks.streamflix.api.ApiError
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ContinueItem
import com.ks.streamflix.api.ContinueList
import com.ks.streamflix.api.DetailsApi
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.PairingApi
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.ProfileList
import com.ks.streamflix.api.ProfileSession
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.ProgressList
import com.ks.streamflix.api.ServerInfo
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.api.WatchStateApi
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.playback.Viewer
import com.ks.streamflix.client.plugin.ImageCache
import com.ks.streamflix.client.plugin.InstalledPlugins
import com.ks.streamflix.client.plugin.MediaInfoPlugin
import com.ks.streamflix.client.plugin.MetadataPlugin
import com.ks.streamflix.client.plugin.WatchStatePlugin
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.LocalCardLogo
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.ServerLink
import com.ks.streamflix.client.ui.isLogoTooBrightForLight
import com.ks.streamflix.client.ui.libraryCountLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SectionNClientTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private var savedNow: () -> Long = ImageCache.now

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
        savedNow = ImageCache.now
        ImageCache.clear()
    }

    @AfterTest
    fun tearDown() {
        ImageCache.now = savedNow
        ImageCache.clear()
        apps.release(main)
    }

    private class FakeClock(initialMs: Long = 0L) : AppClock {
        private val elapsedMs = AtomicLong(initialMs)
        @Volatile var onPause: suspend (Long) -> Unit = { delay(1) }
        override fun now(): Long = 1_700_000_000_000L + elapsedMs.get()
        override fun elapsed(): Long = elapsedMs.get()
        override suspend fun pause(millis: Long) {
            onPause(millis)
            elapsedMs.addAndGet(millis)
        }
        fun advance(millis: Long) { elapsedMs.addAndGet(millis) }
    }

    private class FakePairing(
        private val serverId: String,
        private val transportProvider: () -> HttpTransport,
    ) : DevicePairing {
        override val deviceName = "Test device"
        override fun trust(serverId: String) = Unit
        override fun trustOnly(serverId: String?) = Unit
        override fun transport(serverId: String): HttpTransport = transportProvider()
        override fun probe(serverId: String, connectMillis: Int, readMillis: Int): HttpTransport = transportProvider()
        override suspend fun begin(server: String) = Unit
        override suspend fun pair(client: StreamflixClient, pin: String, name: String): PairedServer = error("unused")
    }

    private class FakeHost(
        override val settings: SettingsStore,
        override val transport: HttpTransport,
        override val pairing: DevicePairing? = null,
        override val isTv: Boolean = false,
        private val discoverFn: suspend () -> List<FoundServer> = { emptyList() },
    ) : PlatformHost {
        override val preferredLanguages = listOf("en")
        override val appVersion = "test"
        override val hasPlayer = true
        override suspend fun discover(): List<FoundServer> = discoverFn()
        @Composable override fun Player(
            request: PlayRequest,
            onProgress: (Long, Long) -> Unit,
            onExit: (Long, Long) -> Unit,
            onFailure: (PlaybackProblem, Long) -> Boolean,
            onNext: (Long, Viewer) -> Unit,
        ) = Unit
        override fun openExternally(url: String) = false
    }

    private fun jsonResponse(status: Int, body: String) = HttpResponse(status, body.encodeToByteArray())
    private fun errorResponse(status: Int, code: String) = jsonResponse(status, ApiV1.json.encodeToString(ApiError(code)))

    private fun waitFor(what: String, detail: () -> Any? = { "" }, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Timed out waiting for $what (${detail()})" }
            Thread.sleep(15)
        }
    }

    private fun solidBitmap(color: Color, width: Int = 16, height: Int = 16): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { this.color = color })
        return bitmap
    }

    private fun pairedSettings(serverId: String, address: String = "https://127.0.0.1:8742"): MemorySettings =
        MemorySettings().apply {
            putString(SettingKeys.SERVER, address)
            putString(SettingKeys.SERVER_ID, serverId)
            putString(SettingKeys.TOKEN, "${PairingApi.CREDENTIAL_PREFIX}test-token")
        }

    // ---- N3: profileEnded auto-reenter + 60 s loop guard ----------------------------------------

    @Test
    fun n3_singlePinlessProfileAutoReentersAndGuardsImmediateSecondSelectError() {
        val serverId = "1".repeat(64)
        val clock = FakeClock(initialMs = 1_000L)
        val selectCalls = AtomicInteger(0)
        val rejectLibrariesWithSelectError = AtomicBoolean(false)
        val singleProfile = Profile(id = 1L, name = "Aarav", pin = false)
        val info = ServerInfo(name = "Home Lab", version = "1.0", setupNeeded = false, serverId = serverId)

        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                val path = url.substringAfter("://").substringAfter("/")
                return when {
                    "/$path" == ApiV1.INFO -> jsonResponse(200, ApiV1.json.encodeToString(info))
                    "/$path" == ProfilesApi.BASE -> jsonResponse(200, ApiV1.json.encodeToString(ProfileList(listOf(singleProfile), "Phone")))
                    "/$path" == ProfilesApi.session(1L) && method == "POST" -> {
                        val n = selectCalls.incrementAndGet()
                        jsonResponse(200, ApiV1.json.encodeToString(ProfileSession("sess-$n", singleProfile)))
                    }
                    "/$path".startsWith(ApiV1.LIBRARIES) -> {
                        if (rejectLibrariesWithSelectError.get()) errorResponse(403, ProfilesApi.SELECT_ERROR)
                        else jsonResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())))
                    }
                    else -> jsonResponse(200, "{}")
                }
            }
        }

        val pairing = FakePairing(serverId) { transport }
        val vm = apps.keep(AppViewModel(FakeHost(pairedSettings(serverId), transport, pairing), emptyList(), trainB = true, trainD = false, clock = clock))
        waitFor("initial home") { vm.state.value.screen == Screen.Home && vm.state.value.profile == "Aarav" }
        assertEquals(1, selectCalls.get())

        // First SELECT_ERROR triggers profileEnded -> auto-reenters single PIN-less profile.
        rejectLibrariesWithSelectError.set(true)
        vm.refreshHome()
        waitFor("auto-reenter attempt", { "${vm.state.value.screen} selects=${selectCalls.get()}" }) {
            selectCalls.get() == 2
        }
        // The library call after auto-reenter also hits SELECT_ERROR immediately within 60 s -> loop guard stops on Profiles!
        waitFor("stopped on Profiles by loop guard", { "${vm.state.value.screen} selects=${selectCalls.get()}" }) {
            vm.state.value.screen == Screen.Profiles && !vm.state.value.busy
        }
        Thread.sleep(100)
        assertEquals(2, selectCalls.get(), "loop guard must block immediate second auto-reenter within 60 s")
    }

    @Test
    fun n3_twoProfilesOrPinProfileStaysOnProfiles() {
        for (profiles in listOf(
            listOf(Profile(1L, "Aarav", pin = false), Profile(2L, "Meera", pin = false)),
            listOf(Profile(1L, "Aarav", pin = true)),
        )) {
            val serverId = "2".repeat(64)
            val selectCalls = AtomicInteger(0)
            val failNext = AtomicBoolean(false)
            val info = ServerInfo(name = "Home Lab", version = "1.0", setupNeeded = false, serverId = serverId)
            val transport = object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    val path = "/" + url.substringAfter("://").substringAfter("/")
                    return when {
                        path == ApiV1.INFO -> jsonResponse(200, ApiV1.json.encodeToString(info))
                        path == ProfilesApi.BASE -> jsonResponse(200, ApiV1.json.encodeToString(ProfileList(profiles, "Phone")))
                        path.endsWith("/session") -> {
                            selectCalls.incrementAndGet()
                            jsonResponse(200, ApiV1.json.encodeToString(ProfileSession("s1", profiles.first())))
                        }
                        path.startsWith(ApiV1.LIBRARIES) -> {
                            if (failNext.get()) errorResponse(403, ProfilesApi.SELECT_ERROR)
                            else jsonResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())))
                        }
                        else -> jsonResponse(200, "{}")
                    }
                }
            }
            val pairing = FakePairing(serverId) { transport }
            val vm = apps.keep(AppViewModel(FakeHost(pairedSettings(serverId), transport, pairing), emptyList(), trainB = true, trainD = false, clock = FakeClock()))
            waitFor("profiles picker") { vm.state.value.screen == Screen.Profiles }
            assertEquals(0, selectCalls.get())
            failNext.set(true)
            vm.pageFailed(ApiException(403, ProfilesApi.SELECT_ERROR), vm.client)
            Thread.sleep(50)
            assertEquals(Screen.Profiles, vm.state.value.screen)
            assertEquals(0, selectCalls.get())
        }
    }

    // ---- N4 & N12: WatchStatePlugin -------------------------------------------------------------

    @Test
    fun n4_n12_refreshKeepsLibraryStateAndSurvivesFailureAndClearsOnProfileAndServerSwitch() = runBlocking {
        val watchedItem = Item(10L, 1L, ItemKind.MOVIE, "Lantern Harbor", size = 100L, container = "mkv")
        val continuingItem = Item(20L, 1L, ItemKind.MOVIE, "Cedar Trail", size = 100L, container = "mkv")
        val failContinue = AtomicBoolean(false)
        val continueResult = AtomicReference(
            listOf(ContinueItem(continuingItem, WatchProgress(20L, 30_000L, 100_000L, watched = false, updatedAt = 1L))),
        )
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                val path = "/" + url.substringAfter("://").substringAfter("/")
                return when {
                    path == WatchStateApi.progress(1L) -> jsonResponse(
                        200,
                        ApiV1.json.encodeToString(
                            ProgressList(
                                listOf(WatchProgress(10L, 100_000L, 100_000L, watched = true, updatedAt = 2L)),
                            ),
                        ),
                    )
                    path == WatchStateApi.CONTINUE -> {
                        if (failContinue.get()) throw IOException("offline")
                        else jsonResponse(200, ApiV1.json.encodeToString(ContinueList(continueResult.get())))
                    }
                    path == DetailsApi.details(20L) -> jsonResponse(200, ApiV1.json.encodeToString(ItemDetails(20L, title = "Cedar Trail")))
                    else -> jsonResponse(404, "{}")
                }
            }
        }
        val host = FakeHost(MemorySettings(), transport)
        val plugins = InstalledPlugins.install(listOf(WatchStatePlugin()), host)
        val client = StreamflixClient(transport, "https://127.0.0.1:8742", "tok")
        val continuing = plugins.homeSections.single()

        plugins.watched!!.refreshLibrary(client, 1L)
        assertTrue(plugins.cardWatched!!(10L))

        continuing.refresh(client)
        // N4: refreshLibrary tick survives continuing.refresh!
        assertTrue(plugins.cardWatched!!(10L))
        assertEquals(0.3f, plugins.cardProgress!!(20L))
        assertEquals(70_000L, plugins.cardRemainingMs!!(20L))
        assertEquals(listOf(20L), continuing.items.map { it.id })

        // N12: failed continueWatching() keeps previous items and maps intact.
        failContinue.set(true)
        continuing.refresh(client)
        assertEquals(listOf(20L), continuing.items.map { it.id })
        assertTrue(plugins.cardWatched!!(10L))
        assertEquals(0.3f, plugins.cardProgress!!(20L))

        // Profile switch clears everything.
        plugins.profileListeners.forEach { it(Profile(2L, "Meera"), null) }
        assertTrue(continuing.items.isEmpty())
        assertFalse(plugins.cardWatched!!(10L))
        assertNull(plugins.cardProgress!!(20L))
        assertNull(plugins.cardRemainingMs!!(20L))

        // Server switch also clears everything.
        failContinue.set(false)
        plugins.watched!!.refreshLibrary(client, 1L)
        continuing.refresh(client)
        assertEquals(listOf(20L), continuing.items.map { it.id })
        plugins.serverListeners.forEach { it.switched() }
        assertTrue(continuing.items.isEmpty())
        assertFalse(plugins.cardWatched!!(10L))
        assertNull(plugins.cardProgress!!(20L))
        assertNull(plugins.cardRemainingMs!!(20L))
    }

    // ---- N7: LOST auto-retry + manual retry + identityChanged guard -----------------------------

    @Test
    fun n7_lostAutoRecoversWhenServerComesBackAndRetryRecoversImmediately() {
        val serverId = "3".repeat(64)
        val online = AtomicBoolean(true)
        val clock = FakeClock()
        clock.onPause = { ms -> if (ms == 5_000L) delay(40) else delay(1) }
        val info = ServerInfo(name = "Home Lab", version = "1.0", setupNeeded = false, serverId = serverId)
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                if (!online.get()) throw IOException("down")
                val path = "/" + url.substringAfter("://").substringAfter("/")
                return when {
                    path == ApiV1.INFO -> jsonResponse(200, ApiV1.json.encodeToString(info))
                    path == ProfilesApi.BASE -> errorResponse(404, "not found")
                    path.startsWith(ApiV1.LIBRARIES) -> jsonResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())))
                    else -> jsonResponse(200, "{}")
                }
            }
        }
        val pairing = FakePairing(serverId) { transport }
        val vm = apps.keep(AppViewModel(FakeHost(pairedSettings(serverId), transport, pairing), emptyList(), trainB = true, trainD = false, clock = clock))
        waitFor("initial home") { vm.state.value.screen == Screen.Home && vm.state.value.link == ServerLink.OK }

        // Server goes offline -> LOST.
        online.set(false)
        vm.onForeground()
        waitFor("lost") { vm.state.value.link == ServerLink.LOST && !vm.state.value.busy }
        assertFalse(vm.state.value.identityChanged)

        // Server comes back -> lostRetryJob recovers automatically.
        online.set(true)
        waitFor("auto-recovered", { vm.state.value.link }) { vm.state.value.link == ServerLink.OK && !vm.state.value.busy }

        // Goes offline again -> manual retry recovers immediately.
        online.set(false)
        vm.onForeground()
        waitFor("lost again") { vm.state.value.link == ServerLink.LOST && !vm.state.value.busy }
        online.set(true)
        vm.retry()
        waitFor("manual retry recovered") { vm.state.value.link == ServerLink.OK && !vm.state.value.busy }
    }

    @Test
    fun n7_identityChangedDoesNotAutoRetry() {
        val serverId = "4".repeat(64)
        val otherId = "5".repeat(64)
        val probes = AtomicInteger(0)
        val clock = FakeClock()
        clock.onPause = { delay(1) }
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                probes.incrementAndGet()
                throw IOException("unreachable")
            }
        }
        val pairing = FakePairing(serverId) { transport }
        val host = FakeHost(
            pairedSettings(serverId, "https://127.0.0.1:8742"),
            transport,
            pairing,
            discoverFn = { listOf(FoundServer("Other", "https://127.0.0.1:8742", otherId)) },
        )
        val vm = apps.keep(AppViewModel(host, emptyList(), trainB = true, trainD = false, clock = clock))
        waitFor("identityChanged LOST") { vm.state.value.link == ServerLink.LOST && vm.state.value.identityChanged }
        val countAfterLost = probes.get()
        vm.onForeground()
        Thread.sleep(120)
        assertEquals(countAfterLost, probes.get(), "identityChanged must never auto-retry")
    }

    @Test
    fun n7_lostRetryStopsOn401AndShowsPairAgain() {
        val serverId = "6".repeat(64)
        val online = AtomicBoolean(true)
        val revoked = AtomicBoolean(false)
        val clock = FakeClock()
        clock.onPause = { ms -> if (ms == 5_000L) delay(40) else delay(1) }
        val info = ServerInfo(name = "Home Lab", version = "1.0", setupNeeded = false, serverId = serverId)
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                if (!online.get()) throw IOException("down")
                if (revoked.get()) return errorResponse(401, "auth.error.signIn")
                val path = "/" + url.substringAfter("://").substringAfter("/")
                return when {
                    path == ApiV1.INFO -> jsonResponse(200, ApiV1.json.encodeToString(info))
                    path == ProfilesApi.BASE -> errorResponse(404, "not found")
                    path.startsWith(ApiV1.LIBRARIES) -> jsonResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())))
                    else -> jsonResponse(200, "{}")
                }
            }
        }
        val pairing = FakePairing(serverId) { transport }
        val vm = apps.keep(AppViewModel(FakeHost(pairedSettings(serverId), transport, pairing), emptyList(), trainB = true, trainD = false, clock = clock))
        waitFor("initial home") { vm.state.value.screen == Screen.Home && vm.state.value.link == ServerLink.OK }

        online.set(false)
        vm.onForeground()
        waitFor("lost") { vm.state.value.link == ServerLink.LOST && !vm.state.value.busy }

        // Server comes back and rejects this device with 401 -> loop stops and shows Pair screen.
        revoked.set(true)
        online.set(true)
        waitFor("unpaired pair screen") { vm.state.value.screen == Screen.Pair && vm.state.value.error == "client.error.unpaired" }
    }

    // ---- N8 & N14: DetailPlugins cancellation + no negative caching + 3 min TTL -----------------

    @Test
    fun n8_n14_detailsCancellationRethrowsTransientFailureNotCachedAndTtlExpires() {
        runBlocking {
        var now = 1_000L
        ImageCache.now = { now }
        val calls = AtomicInteger(0)
        val mode = AtomicReference("cancel")
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                calls.incrementAndGet()
                return when (mode.get()) {
                    "cancel" -> throw CancellationException("scrolled away")
                    "fail" -> errorResponse(500, "common.error.generic")
                    "v1" -> jsonResponse(200, ApiV1.json.encodeToString(ItemDetails(42L, title = "Amber Ridge")))
                    else -> jsonResponse(200, ApiV1.json.encodeToString(ItemDetails(42L, title = "Silver Creek")))
                }
            }
        }
        val host = FakeHost(MemorySettings(), transport)
        val plugins = InstalledPlugins.install(listOf(MetadataPlugin(), MediaInfoPlugin()), host)
        val client = StreamflixClient(transport, "https://127.0.0.1:8742", "tok")
        val item = Item(42L, 1L, ItemKind.MOVIE, "Amber Ridge", size = 10L, container = "mkv")

        // Cancellation rethrows and does NOT poison cache.
        assertFailsWith<CancellationException> { plugins.itemDetailsLoader!!(client, item) }
        assertEquals(1, calls.get())

        // Transient error returns null and does NOT cache missing.
        mode.set("fail")
        assertNull(plugins.itemDetailsLoader!!(client, item))
        assertEquals(2, calls.get())

        // Next call fetches v1 and caches it.
        mode.set("v1")
        assertEquals("Amber Ridge", plugins.itemDetailsLoader!!(client, item)?.title)
        assertEquals(3, calls.get())

        // Within 3 minutes: served from cache.
        mode.set("v2")
        now += 2 * 60_000L
        assertEquals("Amber Ridge", plugins.itemDetailsLoader!!(client, item)?.title)
        assertEquals(3, calls.get())

        // Past 3 minutes: reloaded so "Fix match" updates appear.
        now += 2 * 60_000L
        assertEquals("Silver Creek", plugins.itemDetailsLoader!!(client, item)?.title)
        assertEquals(4, calls.get())

        // MediaInfoPlugin also rethrows cancellation.
        mode.set("cancel")
        assertFailsWith<CancellationException> { plugins.itemMediaInfoLoader!!(client, item) }
        }
    }

    // ---- N10: isLogoTooBrightForLight -----------------------------------------------------------

    @Test
    fun n10_whiteLogoDetectedTooBrightDarkAndTransparentAreNot() {
        assertTrue(isLogoTooBrightForLight(solidBitmap(Color.White)))
        assertFalse(isLogoTooBrightForLight(solidBitmap(Color(0xFF111827))))
        assertFalse(isLogoTooBrightForLight(solidBitmap(Color(0x10FFFFFF))))
    }

    // ---- N13 + Section P Small 3: openSeries uses server displayTitle with zero /details calls --

    @Test
    fun n13_openSeriesUsesCachedDisplayTitleWithoutDetailsRequests() {
        val lib = Library(1L, "Series", LibraryKind.SHOWS, emptyList(), 1)
        val cachedEp = Item(101L, 1L, ItemKind.EPISODE, "Dawn.Crossing.S01E01", series = "Dawn Crossing", season = 1, episode = 1, size = 100L, container = "mkv", displayTitle = "First Signal")
        val detailsCalls = AtomicInteger(0)
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                val path = "/" + url.substringAfter("://").substringAfter("/")
                return when {
                    path == ApiV1.INFO -> jsonResponse(200, ApiV1.json.encodeToString(ServerInfo("Lab", "1.0", setupNeeded = false)))
                    path.startsWith(ApiV1.LIBRARIES) -> jsonResponse(200, ApiV1.json.encodeToString(LibraryList(listOf(lib))))
                    path == "${ApiV1.ITEMS}?library=1" -> jsonResponse(200, ApiV1.json.encodeToString(ItemList(listOf(cachedEp))))
                    path == DetailsApi.details(101L) -> {
                        detailsCalls.incrementAndGet()
                        jsonResponse(200, ApiV1.json.encodeToString(ItemDetails(101L, title = "First Signal")))
                    }
                    else -> jsonResponse(404, "{}")
                }
            }
        }
        val settings = MemorySettings().apply {
            putString(SettingKeys.SERVER, "http://127.0.0.1:8742")
            putString(SettingKeys.TOKEN, "session-tok")
        }
        val vm = apps.keep(AppViewModel(FakeHost(settings, transport), emptyList(), trainB = false, trainD = false, clock = FakeClock()))
        waitFor("home") { vm.state.value.screen == Screen.Home }
        vm.openSeries(lib, "Dawn Crossing")
        waitFor("series episode loaded", { vm.state.value.libraryItems }) {
            vm.state.value.libraryItems.firstOrNull { it.id == 101L }?.displayTitle == "First Signal"
        }
        Thread.sleep(50)
        assertEquals(0, detailsCalls.get(), "openSeries must not fire per-episode /details calls (P Small 3)")
    }

    // ---- N9 (client), N10 (UI), N11 (count labels EN & HI) --------------------------------------

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun n10_lightThemeWhiteLogoFallsBackToDarkTitle() = runComposeUiTest {
        val ep = Item(201L, 1L, ItemKind.EPISODE, "Maple.Station.S01E02", series = "Maple Station", season = 1, episode = 2, size = 100L, container = "mkv")
        val whiteLogo = solidBitmap(Color.White, 64, 24)
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
                jsonResponse(200, ApiV1.json.encodeToString(ServerInfo("Lab", "1.0", setupNeeded = false)))
        }
        val vm = apps.keep(AppViewModel(FakeHost(MemorySettings(), transport), emptyList(), trainB = false, trainD = false, clock = FakeClock()))
        val state = vm.state.value
        val epDetails = ItemDetails(201L, title = "Winter Timetable", images = listOf(ImageKind.LOGO))

        setContent {
            ProvideLanguage("en") {
                MaterialTheme(colorScheme = lightColorScheme()) {
                    CompositionLocalProvider(
                        LocalCardLogo provides { _, _ -> whiteLogo },
                        LocalItemDetails provides { epDetails },
                    ) {
                        DetailScreen(vm, state, ep)
                    }
                }
            }
        }
        waitForIdle()
        // White logo is hidden on light theme; dark text title is shown instead.
        onNodeWithContentDescription("Winter Timetable").assertDoesNotExist()
        onNodeWithText("Winter Timetable").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun n9_darkThemeShowsLogoAndEpisodeTitleUnderneath() = runComposeUiTest {
        val ep = Item(201L, 1L, ItemKind.EPISODE, "Maple.Station.S01E02", series = "Maple Station", season = 1, episode = 2, size = 100L, container = "mkv")
        val whiteLogo = solidBitmap(Color.White, 64, 24)
        val transport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
                jsonResponse(200, ApiV1.json.encodeToString(ServerInfo("Lab", "1.0", setupNeeded = false)))
        }
        val vm = apps.keep(AppViewModel(FakeHost(MemorySettings(), transport), emptyList(), trainB = false, trainD = false, clock = FakeClock()))
        val state = vm.state.value
        val epDetails = ItemDetails(201L, title = "Winter Timetable", images = listOf(ImageKind.LOGO))

        setContent {
            ProvideLanguage("en") {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    CompositionLocalProvider(
                        LocalCardLogo provides { _, _ -> whiteLogo },
                        LocalItemDetails provides { epDetails },
                    ) {
                        DetailScreen(vm, state, ep)
                    }
                }
            }
        }
        waitForIdle()
        // Dark theme keeps the white logo and renders the episode title underneath it.
        onNodeWithContentDescription("Winter Timetable").assertIsDisplayed()
        onNodeWithText("Winter Timetable").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun n11_libraryCountLabelsEnAndHi() = runComposeUiTest {
        var enShows = ""
        var hiShows = ""
        setContent {
            ProvideLanguage("en") { enShows = libraryCountLabel(LibraryKind.SHOWS, 13) }
            ProvideLanguage("hi") { hiShows = libraryCountLabel(LibraryKind.SHOWS, 13) }
        }
        waitForIdle()
        assertEquals("13 series", enShows)
        assertEquals("13 सीरीज़", hiShows)
    }
}
