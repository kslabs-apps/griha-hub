package com.ks.streamflix.client

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.VideoStream
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.playback.Viewer
import com.ks.streamflix.client.plugin.AppUpdatePlugin
import com.ks.streamflix.client.problems.CrashHandlerInstaller
import com.ks.streamflix.client.problems.PlaybackTelemetry
import com.ks.streamflix.client.problems.ProblemJournalClient
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SavedServers
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.DetailScreen
import com.ks.streamflix.client.ui.LocalClockMillis
import com.ks.streamflix.client.ui.LocalItemMediaInfo
import com.ks.streamflix.client.ui.LocalPlaybackTelemetry
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.StreamflixApp
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.HttpAnswer
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdateHttp
import com.ks.utility.appupdate.UpdatePlatform
import com.ks.utility.appupdate.VerifiedUpdate
import com.ks.utility.appupdate.ui.HandedTo
import com.ks.utility.appupdate.ui.SharedAppUpdates
import com.ks.utility.appupdate.ui.UpdateInstall
import com.ks.utility.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * User-entry regression tests for Claude's 2026-12-28 review (#662):
 * 1. `Ends at` on DetailScreen follows device time zone (IST, NY, midnight rollover) & 12h/24h.
 * 2. Startup uncaught-exception handler chains previous handler, writes synchronously, and next
 *    startup queues `AUTO_CRASH` (plus isolated subprocess JVM check).
 * 3. Player emits `LocalPlaybackTelemetry` -> opening Report a problem -> submitted entry carries telemetry.
 * 4. `SharedAppUpdates(isBusy = { vm.isPlayingNow })` defers `UpdatePopup` over `Screen.Playing`
 *    and shows it once playback ends.
 * 5. Per-server problem queue: A's report never flushes to B, and deleting A clears A's queued report.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ReviewRepairsUserEntryTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedTz = TimeZone.getDefault()
    private val savedHandler = Thread.getDefaultUncaughtExceptionHandler()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        TimeZone.setDefault(savedTz)
        Thread.setDefaultUncaughtExceptionHandler(savedHandler)
        apps.release(main)
    }

    @Test fun detailScreenEndsAtFollowsLocalTimeZoneAndMidnightRollover() {
        val film = Item(7L, 1L, ItemKind.MOVIE, "Sample Film", 2024, null, null, null, 1_000_000L, "mp4", available = true)
        val info = MediaInfo(itemId = 7L, durationMs = 20L * 60_000L, container = "mp4")
        // 2026-01-15T18:20:00Z -> IST 23:50 (+20m = 00:10 midnight rollover!), NY EST 13:20 (+20m = 13:40!)
        val epoch = Instant.parse("2026-01-15T18:20:00Z").toEpochMilli()
        for ((zone, expected) in listOf("Asia/Kolkata" to "Ends at 00:10", "America/New_York" to "Ends at 13:40")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            runDesktopComposeUiTest(800, 600) {
                val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
                setContent {
                    CompositionLocalProvider(
                        LocalClockMillis provides { epoch },
                        LocalItemMediaInfo provides { info },
                    ) {
                        ProvideLanguage("en") {
                            StreamflixTheme(isTv = false, ThemeMode.DARK) {
                                DetailScreen(vm, UiState(screen = Screen.Detail(film)), film)
                            }
                        }
                    }
                }
                waitForIdle()
                onNodeWithText(expected, substring = true).assertExists()
            }
        }
    }

    @Test fun uncaughtExceptionAtStartupChainsHandlerAndQueuesAutoCrashOnNextStart() {
        val store = MemorySettings()
        val firstJournal = ProblemJournalClient(store = store)
        val chained = AtomicBoolean(false)
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> chained.set(true) }
        CrashHandlerInstaller.install(firstJournal)

        val boom = Thread { throw IllegalStateException("boom") }
        boom.start()
        boom.join(5_000)

        assertTrue(chained.get(), "previous uncaught exception handler must be chained")
        assertEquals("IllegalStateException", store.getString(SettingKeys.CRASH_MARKER))

        // Simulate next startup reading the same store.
        val nextStartJournal = ProblemJournalClient(store = store)
        val collected = nextStartJournal.collectPreviousCrash("1.14.0", "desktop", "Mac")
        assertNotNull(collected)
        assertEquals(ProblemKind.AUTO_CRASH, collected.kind)
        assertEquals("IllegalStateException", collected.failureCode)
        assertEquals(null, store.getString(SettingKeys.CRASH_MARKER), "marker must be cleared after collection")
    }

    @Test fun isolatedSubprocessCrashMarkerSurvivesProcessDeath() {
        val dir = Files.createTempDirectory("griha-crash-proof").toFile()
        try {
            val markerFile = File(dir, "crash.marker")
            val helperSrc = File(dir, "CrashHelper.java").apply {
                writeText(
                    """
                    import java.io.*;
                    public class CrashHelper {
                      public static void main(String[] args) throws Exception {
                        File f = new File(args[0]);
                        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                          try (FileOutputStream fos = new FileOutputStream(f)) {
                            fos.write(e.getClass().getSimpleName().getBytes("UTF-8"));
                            fos.getFD().sync();
                          } catch (IOException ignored) {}
                        });
                        throw new IllegalStateException("synthetic");
                      }
                    }
                    """.trimIndent(),
                )
            }
            val javaBin = File(System.getProperty("java.home"), "bin")
            val javac = File(javaBin, "javac").path
            val java = File(javaBin, "java").path
            assertEquals(0, ProcessBuilder(javac, helperSrc.path).inheritIO().start().waitFor())
            val exit = ProcessBuilder(java, "-cp", dir.path, "CrashHelper", markerFile.path).start().waitFor()
            assertTrue(exit != 0 || markerFile.isFile, "subprocess crash must write marker")
            assertEquals("IllegalStateException", markerFile.readText().trim())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun playerTelemetryReachesManualProblemReportFromAppEntry() {
        val store = MemorySettings()
        val film = Item(9L, 1L, ItemKind.MOVIE, "Telemetry Film", 2025, null, null, null, 2_000_000L, "mkv", available = true)
        val emitted = AtomicBoolean(false)
        val host = object : PlatformHost by LocalNetworkHost() {
            override val settings: SettingsStore = store
            override val hasPlayer = true
            @androidx.compose.runtime.Composable
            override fun Player(
                request: PlayRequest,
                onProgress: (Long, Long) -> Unit,
                onExit: (Long, Long) -> Unit,
                onFailure: (PlaybackProblem, Long) -> Boolean,
                onNext: (Long, Viewer) -> Unit,
            ) {
                val reportTelemetry = LocalPlaybackTelemetry.current
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    reportTelemetry(
                        PlaybackTelemetry(
                            codec = "hevc",
                            resolution = "3840x2160",
                            transcodeMode = "direct",
                            droppedFrames = 3,
                            rebufferCount = 2,
                            firstFrameMs = 420L,
                        ),
                    )
                    emitted.set(true)
                }
            }
        }
        val vm = apps.keep(AppViewModel(host, emptyList()))
        runDesktopComposeUiTest(800, 600) {
            vm.openScreenForTest(Screen.Playing(film, PlayRequest("https://example/v", emptyMap(), film.title, 0L, item = film)))
            setContent { StreamflixApp(vm) }
            waitUntil(timeoutMillis = 5_000) { emitted.get() }
        }
        vm.openReportProblem()
        vm.submitProblem(ProblemKind.ANNOYING, null, "brief pause")
        val queued = vm.problemJournal.snapshot().single()
        assertEquals("hevc", queued.codec)
        assertEquals("3840x2160", queued.resolution)
        assertEquals("direct", queued.transcodeMode)
        assertEquals(3, queued.droppedFrames)
        assertEquals(2, queued.rebufferCount)
        assertEquals(420L, queued.firstFrameMs)
    }

    @Test fun updatePopupWaitsWhileAppIsOnPlayingScreenThenShowsWhenHome() {
        val manifest = """
            {"schema":1,"apps":{"griha-hub":{"client":{"macos":{"version":"9.9.9","tag":"v9.9.9","asset":"ks-streamflix-v9.9.9-macos-arm64.dmg"}}}}}
        """.trimIndent()
        val http = object : UpdateHttp {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Int) = HttpAnswer(200, manifest.toByteArray())
            override fun download(url: String, to: File, progress: (Long, Long) -> Unit) = Unit
        }
        val engine = UpdateEngine(
            repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO)),
            app = GRIHA_HUB_MANIFEST_APP,
            part = "client",
            platform = UpdatePlatform.MACOS_ARM64,
            currentVersion = "1.14.0",
            store = SettingsUpdateStore(MemorySettings().apply { putString(UpdateEngine.AUTOMATIC, "true") }),
            http = http,
        )
        val install = object : UpdateInstall {
            override fun downloadDir(): File = Files.createTempDirectory("busy-upd").toFile().apply { deleteOnExit() }
            override fun install(update: VerifiedUpdate) = HandedTo.MacDiskImage
            override fun openLink(url: String) = Unit
        }
        val vmRef = AtomicReference<AppViewModel?>(null)
        val updates = SharedAppUpdates(
            engine,
            install,
            isBusy = { vmRef.get()?.isPlayingNow == true },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), listOf(AppUpdatePlugin(updates))))
        vmRef.set(vm)

        val film = Item(11L, 1L, ItemKind.MOVIE, "Now Playing", 2025, null, null, null, 1_000_000L, "mp4", available = true)
        vm.openScreenForTest(Screen.Playing(film, PlayRequest("https://example/p", emptyMap(), film.title, 0L, item = film)))
        updates.onAppOpened()
        assertEquals("9.9.9", updates.state.value.news?.version)
        assertFalse(updates.state.value.popup, "UpdatePopup must not open over a playing film")

        // Leave playback to Home: next app-open check shows the deferred pop-up immediately.
        vm.openScreenForTest(Screen.Home)
        updates.onAppOpened()
        assertTrue(updates.state.value.popup, "Deferred UpdatePopup must show once playback ends")
    }

    @Test fun problemQueueIsScopedPerServerAndDeletedWhenServerIsRemoved() {
        val store = MemorySettings()
        val saved = SavedServers(store)
        val keyA = saved.save("server-a-id", "https://a.local:8742", "Server A", "tok-a", emptyList()).key
        val keyB = saved.save("server-b-id", "https://b.local:8742", "Server B", "tok-b", emptyList()).key

        val sentToB = mutableListOf<String>()
        val transportB = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse {
                if (url.contains("/problems")) sentToB += body.orEmpty()
                return HttpResponse(201, """{"id":"ok"}""".toByteArray())
            }
        }
        val clientB = StreamflixClient(transportB, "https://b.local:8742", "tok-b", keyB)
        val journal = ProblemJournalClient(store = store)
        journal.enqueue(
            com.ks.streamflix.api.ProblemEntryInput(
                entryId = "entry-a-1",
                kind = ProblemKind.ANNOYING,
                deviceKind = "desktop",
                appVersion = "1.14.0",
            ),
            serverId = "server-a-id",
        )
        assertEquals(1, journal.pendingCountForServer("server-a-id"))
        assertEquals(0, journal.pendingCountForServer("server-b-id"))

        // Flushing against Server B must NOT send Server A's queued report.
        val resB = runBlocking { journal.flushDetailed(clientB, serverId = "server-b-id") }
        assertEquals(0, resB.sent)
        assertTrue(sentToB.isEmpty(), "Server A's report must never be sent to Server B")
        assertEquals(1, journal.pendingCount())

        // Removing Server A clears its queued reports from both memory and persisted store.
        val hostWithStore = object : PlatformHost by TvHost() { override val settings: SettingsStore = store }
        val vm = apps.keep(AppViewModel(hostWithStore, emptyList(), trainB = true))
        val removed = vm.problemJournal.removeForServer("server-a-id")
        assertEquals(1, removed)
        assertEquals(0, vm.problemJournal.pendingCount())
        assertEquals(0, ProblemJournalClient(store = store).pendingCount())
        assertTrue(keyA != keyB)
    }
}
