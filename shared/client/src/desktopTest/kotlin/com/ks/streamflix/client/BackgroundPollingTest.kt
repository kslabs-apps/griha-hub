package com.ks.streamflix.client

import androidx.compose.runtime.Composable
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.playback.Viewer
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import com.ks.streamflix.server.pinnedContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** G1 (Spec 17 B14): poll gently while visible & idle, stop completely in the background, speed up only when needed. */
@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundPollingTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private class GatedClock : AppClock {
        val pauses = CopyOnWriteArrayList<Long>()
        @Volatile var gate = CompletableDeferred<Unit>()
        override fun now() = System.currentTimeMillis()
        override fun elapsed() = System.nanoTime() / 1_000_000
        override suspend fun pause(millis: Long) {
            pauses += millis
            gate.await()
        }
    }

    private class CountingPairing(val probes: AtomicInteger) : DevicePairing {
        override val deviceName = "Test phone"
        override fun trust(serverId: String) = Unit
        override fun trustOnly(serverId: String?) = Unit
        override suspend fun begin(server: String) = Unit
        override suspend fun pair(client: StreamflixClient, pin: String, name: String): PairedServer = error("unused")
        override fun transport(serverId: String): HttpTransport {
            val factory = pinnedContext(serverId).socketFactory
            val real = UrlConnectionTransport(5_000, 2_000, prepare = { c: HttpURLConnection ->
                (c as HttpsURLConnection).sslSocketFactory = factory
                c.hostnameVerifier = HostnameVerifier { _, _ -> true }
            })
            return object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                    if (url.endsWith("/api/v1/info")) probes.incrementAndGet()
                    return real.request(method, url, headers, body)
                }
            }
        }
    }

    private class Host(override val settings: MemorySettings, override val pairing: CountingPairing) : PlatformHost {
        override val isTv = false
        override val transport: HttpTransport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?) = throw IOException("unpinned")
        }
        override val preferredLanguages = listOf("en")
        override val appVersion = "test"
        override val hasPlayer = true
        override suspend fun discover() = emptyList<FoundServer>()
        @Composable override fun Player(request: PlayRequest, onProgress: (Long, Long) -> Unit, onExit: (Long, Long) -> Unit, onFailure: (PlaybackProblem, Long) -> Boolean, onNext: (Long, Viewer) -> Unit) = Unit
        override fun openExternally(url: String) = false
    }

    @Test fun pausesPollingInBackgroundAndUsesGentleIntervalWhenVisibleIdle() = TestServer().use { server ->
        server.setupOwner()
        val credential = runBlocking {
            val lib = server.server.ensureLibrary("Films", LibraryKind.MOVIES, mediaFolder("Alpha (2001).mkv" to 100).toString())
            server.server.libraries.scan(lib.id)
            server.server.auth.addDevice(1, "Phone").second
        }
        val address = "https://127.0.0.1:${server.ports.network}"
        val id = server.server.identity.id
        val settings = MemorySettings().apply {
            putString(SettingKeys.SERVER, address)
            putString(SettingKeys.SERVER_ID, id)
            putString(SettingKeys.SERVER_NAME, "Home")
            putString(SettingKeys.TOKEN, credential)
        }
        val clock = GatedClock()
        val probes = AtomicInteger(0)
        val vm = apps.keep(AppViewModel(Host(settings, CountingPairing(probes)), emptyList(), clock = clock, watchServer = true))
        val end = System.currentTimeMillis() + 10_000
        while ((vm.state.value.screen != Screen.Home || vm.state.value.busy) && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(Screen.Home, vm.state.value.screen)

        // Visible & idle: uses WATCH_MILLIS (20 s), not the old 4 s interval (900 -> 180 probes/hr).
        assertEquals(20_000L, Search.WATCH_MILLIS)
        assertEquals(Search.WATCH_MILLIS, vm.watchIntervalMillis())

        // Playing elsewhere switches to the quicker 4 s interval only then.
        vm.playingElsewhere = true
        assertEquals(Search.WATCH_FAST_MILLIS, vm.watchIntervalMillis())
        vm.playingElsewhere = false
        assertEquals(Search.WATCH_MILLIS, vm.watchIntervalMillis())

        // Backgrounded: stops polling immediately; zero probes or rescheduled timers occur.
        val waitPause = System.currentTimeMillis() + 5_000
        while (clock.pauses.isEmpty() && System.currentTimeMillis() < waitPause) Thread.sleep(10)
        assertTrue(clock.pauses.all { it == Search.WATCH_MILLIS }, "expected 20 s pauses, got ${clock.pauses}")

        val probesBeforeBg = probes.get()
        val pausesBeforeBg = clock.pauses.size
        vm.onBackground()
        clock.gate.complete(Unit)
        Thread.sleep(250)
        assertEquals(probesBeforeBg, probes.get(), "no server probes may run in background")
        assertEquals(pausesBeforeBg, clock.pauses.size, "no polling timer may reschedule in background")

        // Back in foreground: polling resumes cleanly.
        clock.gate = CompletableDeferred()
        vm.onForeground()
        val waitResume = System.currentTimeMillis() + 5_000
        while (clock.pauses.size <= pausesBeforeBg && System.currentTimeMillis() < waitResume) Thread.sleep(10)
        assertTrue(clock.pauses.size > pausesBeforeBg, "polling must resume when returning to foreground")
    }
}
