package com.ks.streamflix.client.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ks.streamflix.client.ui.LocalHomeHorizontalInset
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.SongEntry
import com.ks.streamflix.client.document.isPdf
import com.ks.streamflix.client.document.previewedInApp
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.plugin.ClientPluginContext
import com.ks.streamflix.client.plugin.DetailSection
import com.ks.streamflix.client.plugin.HomeSection
import com.ks.streamflix.client.plugin.PlaybackListener
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_downloads_already
import com.ks.streamflix.client.resources.client_downloads_cap
import com.ks.streamflix.client.resources.client_downloads_confirm
import com.ks.streamflix.client.resources.client_downloads_download
import com.ks.streamflix.client.resources.client_downloads_download_album
import com.ks.streamflix.client.resources.client_downloads_download_season
import com.ks.streamflix.client.resources.client_downloads_no_space
import com.ks.streamflix.client.resources.client_downloads_title
import com.ks.streamflix.client.resources.common_cancel
import com.ks.streamflix.client.resources.common_ok
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.ErrorText
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.focusRing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Offline downloads in the phone and desktop apps (D73; never on a TV). [engine] is made only when a
 * download, a records file or a server with the feature calls for it: nothing runs at start.
 * [exists]: whether this device has a records file.
 */
class DownloadsPlugin(private val exists: () -> Boolean, engine: () -> OfflineDownloads) : ClientPlugin {
    override val id = "offline"

    private val engine by lazy(engine)
    private var app: AppViewModel? = null
    private var chosen: Pair<Profile, String?>? = null

    /** The server in use has the feature, as far as its last answer told. */
    private var available by mutableStateOf(false)
    private var has by mutableStateOf(false)

    override fun install(context: ClientPluginContext) {
        has = exists()
        context.addAppListener { app = it }
        context.setDownloadsOpener(available = { available || has }, open = ::openPage)
        context.addHomeSection(object : HomeSection {
            override suspend fun refresh(client: StreamflixClient) { checkIn(client) }

            @Composable
            override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                if ((available || has) && !com.ks.streamflix.client.ui.LocalNavRailVisible.current) {
                    val inset = LocalHomeHorizontalInset.current + if (LocalIsTv.current) 8.dp else 6.dp
                    Box(Modifier.padding(horizontal = inset)) { OpenButton() }
                }
            }
        })
        context.addOfflineEntry { if (has) OpenButton() }
        context.addForegroundListener { val c = app?.client; if (c != null && has) background.launch { runCatching { checkIn(c) } } }
        context.addProfileListener { profile, pin ->
            chosen = profile to pin
            if (has) this.engine.profileChosen(profile.id, profile.name, pin)
        }
        context.addUnpairListener { server ->
            available = false
            if (exists()) background.launch { this@DownloadsPlugin.engine.wipe(server) }
        }
        context.setLocalPlay { item, startMs -> if (has) this.engine.playNext(item.id, startMs) else null }
        context.addPlaybackListener(object : PlaybackListener {
            override suspend fun progress(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) {
                if (has) this@DownloadsPlugin.engine.progress(item.id, positionMs, durationMs)
            }

            override suspend fun stopped(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) =
                progress(client, item, positionMs, durationMs)
        })
        context.addDetailSection(object : DetailSection {
            override suspend fun load(client: StreamflixClient, item: Item) { if (!available) checkIn(client) }

            @Composable
            override fun Content(item: Item) {
                val kind = when {
                    item.kind == ItemKind.MOVIE -> DownloadKind.MOVIES
                    // Only what the app can read itself: anything else would have to be handed out unencrypted.
                    item.kind == ItemKind.DOCUMENT && (isPdf(item.container) || previewedInApp(item.container)) -> DownloadKind.DOCUMENTS
                    else -> return
                }
                if (available && item.available) DownloadButton(
                    stringResource(Res.string.client_downloads_download),
                    DownloadRequest(kind, "item:${item.id}", item.title, item.year?.toString().orEmpty(), listOf(WantedItem(item))),
                )
            }
        })
        context.addSeasonAction { episodes -> SeasonButton(episodes) }
        context.addAlbumAction { album, songs -> AlbumButton(album, songs) }
    }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private suspend fun checkIn(client: StreamflixClient) {
        if (!client.isDevice) return
        try {
            // A server without the plugin answers "not found".
            if (exists()) {
                has = true
                engine.checkIn(client)
            } else client.offlinePolicy()
            available = true
        } catch (e: ApiException) {
            if (e.status == 404) available = false
        }
    }

    private suspend fun started(): OfflineDownloads {
        chosen?.let { (profile, pin) -> engine.profileChosen(profile.id, profile.name, pin) }
        return engine
    }

    private fun openPage() {
        val vm = app ?: return
        vm.openPage(DownloadsPage(engine))
    }

    @Composable
    private fun OpenButton() {
        OutlinedButton(onClick = ::openPage, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_downloads_title)) }
    }

    @Composable
    private fun SeasonButton(episodes: List<Item>) {
        val here = episodes.filter { it.available }
        val first = here.firstOrNull() ?: return
        if (!available) return
        val season = first.season ?: 0
        val series = first.series ?: return
        DownloadButton(
            stringResource(Res.string.client_downloads_download_season),
            DownloadRequest(
                DownloadKind.SEASONS, "season:${first.libraryId}:$series:$season", series, "S$season",
                here.sortedBy { it.episode ?: 0 }.map { WantedItem(it, it.title) },
            ),
        )
    }

    @Composable
    private fun AlbumButton(album: String, songs: List<SongEntry>) {
        if (!available) return
        val here = songs.filter { it.item.available }
        val first = here.firstOrNull() ?: return
        val artist = first.artist.orEmpty()
        DownloadButton(
            stringResource(Res.string.client_downloads_download_album),
            DownloadRequest(
                DownloadKind.ALBUMS, "album:${first.item.libraryId}:$album:$artist", album, artist,
                here.map { WantedItem(it.item, it.title, it.artist, it.album) },
            ),
        )
    }

    /** The button, and the check it must pass before anything is downloaded. */
    @Composable
    private fun DownloadButton(label: String, request: DownloadRequest) {
        val scope = rememberCoroutineScope()
        var plan by remember(request.key) { mutableStateOf<DownloadPlan?>(null) }
        var busy by remember(request.key) { mutableStateOf(false) }
        val there = if (has) {
            val view by engine.view.collectAsState()
            LaunchedEffect(request.key) { engine.refresh() }
            view.rows.firstOrNull { it.key == request.key }?.takeIf { row -> request.items.all { wanted -> row.files.any { it.item.id == wanted.item.id } } }
        } else null
        OutlinedButton(
            enabled = !busy,
            onClick = {
                val client = app?.client ?: return@OutlinedButton
                if (there != null) return@OutlinedButton openPage()
                busy = true
                scope.launch {
                    plan = try { started().plan(client, request) } catch (e: ApiException) { DownloadPlan.Unavailable(e.code) }
                    has = exists() || has
                    busy = false
                }
            },
            modifier = Modifier.focusRing(PillShape),
        ) { Text(if (there != null) stringResource(Res.string.client_downloads_title) else label) }
        plan?.let { shown ->
            PlanDialog(shown, request.title, onDismiss = { plan = null }) { ready ->
                plan = null
                val client = app?.client ?: return@PlanDialog
                background.launch {
                    engine.start(client, ready)
                    has = true
                }
            }
        }
    }
}

/** What the check found, with the exact numbers, and Download when it passed. */
@Composable
internal fun PlanDialog(plan: DownloadPlan, title: String, onDismiss: () -> Unit, onDownload: (DownloadPlan.Ready) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            when (plan) {
                is DownloadPlan.Ready -> Text(
                    stringResource(Res.string.client_downloads_confirm, exactSize(plan.bytes), exactSize(plan.free), exactSize(plan.floor)),
                )
                is DownloadPlan.NoSpace -> Text(
                    stringResource(
                        Res.string.client_downloads_no_space, exactSize(plan.bytes), exactSize(plan.free), exactSize(plan.floor), exactSize(plan.queued),
                    ),
                )
                is DownloadPlan.CapReached -> Text(stringResource(Res.string.client_downloads_cap, plan.used.toString(), plan.cap.toString()))
                DownloadPlan.AlreadyThere -> Text(stringResource(Res.string.client_downloads_already))
                is DownloadPlan.Unavailable -> ErrorText(plan.code)
            }
        },
        confirmButton = {
            if (plan is DownloadPlan.Ready) {
                TextButton(onClick = { onDownload(plan) }, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_downloads_download)) }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_ok)) }
            }
        },
        dismissButton = if (plan is DownloadPlan.Ready) {
            { TextButton(onClick = onDismiss, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_cancel)) } }
        } else null,
    )
}
