package com.ks.streamflix.client.ledger

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DeviceProfile
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.PlayMethod
import com.ks.streamflix.api.PlaybackDecision
import com.ks.streamflix.api.PlaybackRequest
import com.ks.streamflix.api.ServerInfo
import com.ks.streamflix.client.LocalNetworkHost
import com.ks.streamflix.client.PlatformHost
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.client.PlaybackProblem
import com.ks.streamflix.client.TestApps
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.plugin.TranscodePlugin
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.Screen
import com.ks.utility.journal.EventCode
import com.ks.utility.journal.LedgerConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// issue: SF-117
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackFaultLedgerTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    @Test fun realPlaybackFailureWritesFaultJournalJsonl() {
        val tempDir = Files.createTempDirectory("griha-a7-playback-fault-")
        try {
            val store = MemorySettings().apply {
                putString(SettingKeys.SERVER, "https://srv.local:8742")
                putString(SettingKeys.SERVER_ID, "srv-1")
                putString(SettingKeys.TOKEN, "tok-1")
            }
            val localLedger = JvmLocalLedger.forAppDataDir(
                appDataDir = tempDir,
                settings = store,
                appVersion = "1.14.2",
                platform = "macos",
            )
            val transport = object : HttpTransport {
                override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse = when {
                    url.endsWith(ApiV1.INFO) -> HttpResponse(
                        200,
                        ApiV1.json.encodeToString(
                            ServerInfo(name = "Test", version = "1.14.2", apiVersion = ApiV1.VERSION, setupNeeded = false, serverId = "srv-1"),
                        ).toByteArray(),
                    )
                    url.contains(ApiV1.LIBRARIES) -> HttpResponse(200, ApiV1.json.encodeToString(LibraryList(emptyList())).toByteArray())
                    method == "POST" && url.contains("/playback") -> {
                        val req = ApiV1.json.decodeFromString<PlaybackRequest>(body!!)
                        HttpResponse(
                            200,
                            ApiV1.json.encodeToString(
                                PlaybackDecision(PlayMethod.TRANSCODE, "/api/v1/plugins/transcode/sessions/s1/index.m3u8", "s1", req.startMs, 60_000L),
                            ).toByteArray(),
                        )
                    }
                    else -> HttpResponse(404, """{"code":"common.error.notFound"}""".toByteArray())
                }
            }
            val host = object : PlatformHost by LocalNetworkHost() {
                override val settings: SettingsStore = store
                override val transport: HttpTransport = transport
                override val hasPlayer = true
                override val pinnedPlayback = true
                override val deviceProfile = DeviceProfile(listOf("mp4", "mkv"), listOf("h264"), listOf("aac"), maxHeight = 1080)
                override val ledger: LocalLedger = localLedger
            }
            val vm = apps.keep(AppViewModel(host, listOf(TranscodePlugin())))
            val deadline = System.currentTimeMillis() + 5_000L
            while (vm.state.value.screen != Screen.Home && System.currentTimeMillis() < deadline) Thread.sleep(20)
            val film = Item(7L, 1L, ItemKind.MOVIE, "Broken.mkv", 2026, null, null, null, 500_000L, "mkv", available = true)
            vm.openScreenForTest(Screen.Playing(film, PlayRequest("https://srv.local:8742/api/v1/items/7/stream", emptyMap(), film.title, 0L, item = film)))

            assertTrue(vm.playbackFailed(film, 4_000L, PlaybackProblem.FORMAT))

            val faultFile = tempDir.resolve(LedgerConstants.LEDGER_DIR_NAME).resolve(LedgerConstants.FAULT_JOURNAL_FILE)
            assertTrue(Files.isRegularFile(faultFile), "expected fault-journal.jsonl on disk after real playback failure")
            val entries = localLedger.faultEntries()
            assertEquals(1, entries.size)
            assertEquals(EventCode.DecodeFallback, entries.single().code)
            val raw = Files.readString(faultFile)
            assertTrue(EventCode.DecodeFallback.wireName in raw, "fault-journal.jsonl missing code: $raw")
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }
}
