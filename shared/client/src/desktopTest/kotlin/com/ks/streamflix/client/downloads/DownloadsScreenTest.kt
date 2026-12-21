package com.ks.streamflix.client.downloads

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.OfflineCaps
import com.ks.streamflix.client.LocalNetworkHost
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.client.TestApps
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.setMain
import java.io.File
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** The Downloads screen at the phone's, a tablet's and a desktop window's size, saved as pictures (specs/d73-screenshots). */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class DownloadsScreenTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    private fun item(id: Long, kind: ItemKind, title: String, episode: Int? = null) =
        Item(id, 1, kind, title, season = episode?.let { 2 }, episode = episode, size = 1, container = if (kind == ItemKind.DOCUMENT) "pdf" else "mp4")

    private fun row(id: String, kind: DownloadKind, title: String, subtitle: String, status: DownloadStatus, size: Long, done: Long, items: List<Item>, problem: DownloadProblem? = null) =
        DownloadRow(id, kind, id, title, subtitle, status, problem, size, done, items.map { DownloadedItem(it, it.title, status == DownloadStatus.DONE, 0) })

    private val rows = listOf(
        row("a", DownloadKind.MOVIES, "The Long Road Home", "2019", DownloadStatus.DONE, 3_221_225_472, 3_221_225_472, listOf(item(1, ItemKind.MOVIE, "The Long Road Home"))),
        row("b", DownloadKind.MOVIES, "A Winter in the Hills with a Rather Long Title That Wraps", "2021", DownloadStatus.DOWNLOADING, 2_147_483_648, 912_000_000, listOf(item(2, ItemKind.MOVIE, "Winter"))),
        row("c", DownloadKind.SEASONS, "Harbour Stories", "S2", DownloadStatus.PAUSED, 6_442_450_944, 2_000_000_000, (1..3L).map { item(10 + it, ItemKind.EPISODE, "Episode $it", it.toInt()) }, DownloadProblem.OFFLINE),
        row("d", DownloadKind.ALBUMS, "Morning Ragas", "Test Artist", DownloadStatus.DONE, 104_857_600, 104_857_600, (1..3L).map { item(20 + it, ItemKind.SONG, "Track $it") }),
        row("e", DownloadKind.DOCUMENTS, "House manual", "", DownloadStatus.DONE, 2_621_440, 2_621_440, listOf(item(30, ItemKind.DOCUMENT, "House manual"))),
    )

    private class Fake(view: DownloadsView) : OfflineDownloads {
        override val view = MutableStateFlow(view)
        override suspend fun refresh() = Unit
        override suspend fun checkIn(client: StreamflixClient) = Unit
        override suspend fun plan(client: StreamflixClient, request: DownloadRequest): DownloadPlan = DownloadPlan.AlreadyThere
        override suspend fun start(client: StreamflixClient, plan: DownloadPlan.Ready) = Unit
        override suspend fun pause(id: String) = Unit
        override suspend fun resume(client: StreamflixClient, id: String) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun deleteAll(kind: DownloadKind) = Unit
        override suspend fun wipe(server: String) = Unit
        override suspend fun profiles() = listOf(DownloadProfile(0, "Asha", false), DownloadProfile(1, "Ravi", true))
        override suspend fun unlock(profile: Long, pin: String?) = true
        override suspend fun profileChosen(profile: Long, name: String, pin: String?) = Unit
        override suspend fun play(id: String, itemId: Long, startMs: Long?): PlayRequest? = null
        override suspend fun playNext(itemId: Long, startMs: Long): PlayRequest? = null
        override suspend fun document(id: String): ByteArray? = null
        override suspend fun poster(id: String): ByteArray? = null
        override suspend fun progress(itemId: Long, positionMs: Long, durationMs: Long) = Unit
    }

    private fun shot(name: String, width: Int, height: Int, view: DownloadsView, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit = {}) =
        runDesktopComposeUiTest(width, height) {
            val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
            val page = DownloadsPage(Fake(view))
            setContent {
                StreamflixTheme(isTv = false) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) { page.Content(vm, UiState()) }
                    }
                }
            }
            waitForIdle()
            check()
            val folder = File("../../specs/d73-screenshots").apply { mkdirs() }
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(folder, "$name.png"))
        }

    private val full = DownloadsView(rows = rows, daysLeft = 30, caps = OfflineCaps(), serverName = "Home server", free = 48_000_000_000, used = 6_361_000_000)

    @Test fun phone() = shot("downloads-phone-411x891", 411, 891, full) {
        onNodeWithText("Downloads").assertIsDisplayed()
        onAllNodesWithText("Delete")[0].assertIsDisplayed()
    }

    @Test fun tablet() = shot("downloads-tablet-1280x800", 1280, 800, full) { onNodeWithText("Morning Ragas", useUnmergedTree = true).assertExists() }

    @Test fun desktop() = shot("downloads-desktop-1440x900", 1440, 900, full) { onNodeWithText("Harbour Stories", useUnmergedTree = true).assertExists() }

    @Test fun expiredDownloadsCannotBePlayed() = shot("downloads-expired-phone-411x891", 411, 891, full.copy(daysLeft = 0, locked = true)) {
        onNodeWithText("Connect to Home server to keep using your downloads.").assertIsDisplayed()
        onAllNodesWithText("Play")[0].assertDoesNotExist()
    }
}
