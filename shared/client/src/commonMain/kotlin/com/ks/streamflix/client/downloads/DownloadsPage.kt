package com.ks.streamflix.client.downloads

import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.client.plugin.PluginPage
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_downloads_albums
import com.ks.streamflix.client.resources.client_downloads_broken
import com.ks.streamflix.client.resources.client_downloads_count
import com.ks.streamflix.client.resources.client_downloads_delete
import com.ks.streamflix.client.resources.client_downloads_delete_all
import com.ks.streamflix.client.resources.client_downloads_documents
import com.ks.streamflix.client.resources.client_downloads_empty
import com.ks.streamflix.client.resources.client_downloads_expired
import com.ks.streamflix.client.resources.client_downloads_expires
import com.ks.streamflix.client.resources.client_downloads_hide_items
import com.ks.streamflix.client.resources.client_downloads_movies
import com.ks.streamflix.client.resources.client_downloads_never_expires
import com.ks.streamflix.client.resources.client_downloads_open
import com.ks.streamflix.client.resources.client_downloads_pause
import com.ks.streamflix.client.resources.client_downloads_pin
import com.ks.streamflix.client.resources.client_downloads_problem_broken
import com.ks.streamflix.client.resources.client_downloads_problem_offline
import com.ks.streamflix.client.resources.client_downloads_problem_refused
import com.ks.streamflix.client.resources.client_downloads_problem_space
import com.ks.streamflix.client.resources.client_downloads_profile
import com.ks.streamflix.client.resources.client_downloads_resume
import com.ks.streamflix.client.resources.client_downloads_seasons
import com.ks.streamflix.client.resources.client_downloads_show_items
import com.ks.streamflix.client.resources.client_downloads_space
import com.ks.streamflix.client.resources.client_downloads_status_downloading
import com.ks.streamflix.client.resources.client_downloads_status_paused
import com.ks.streamflix.client.resources.client_downloads_status_queued
import com.ks.streamflix.client.resources.client_downloads_title
import com.ks.streamflix.client.resources.client_downloads_unlock
import com.ks.streamflix.client.resources.client_downloads_wrong_pin
import com.ks.streamflix.client.resources.client_item_play
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.BackRow
import com.ks.streamflix.client.ui.CardShape
import com.ks.streamflix.client.ui.DropDownOption
import com.ks.streamflix.client.ui.Muted
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.SettingDropDown
import com.ks.streamflix.client.ui.SettingRow
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.focusRing
import com.ks.streamflix.client.ui.formatSize
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

/** The size to show before and after a download: the usual short form with the bytes it stands for. */
internal fun exactSize(bytes: Long): String = "${formatSize(bytes)} (${grouped(bytes)} B)"

private fun grouped(value: Long): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

/** The Downloads screen: what this profile keeps on this device, and works without the server. */
class DownloadsPage(private val downloads: OfflineDownloads) : PluginPage {
    @Composable
    override fun Content(vm: AppViewModel, state: UiState) {
        val view by downloads.view.collectAsState()
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            downloads.refresh()
            // The check-in renews the time the downloads stay usable; without the server, nothing changes.
            vm.client?.let { client -> runCatching { downloads.checkIn(client) } }
        }
        var profiles by remember { mutableStateOf(emptyList<DownloadProfile>()) }
        LaunchedEffect(view.profile, view.rows.size) { profiles = downloads.profiles() }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackRow(vm, stringResource(Res.string.client_downloads_title))
            if (profiles.size > 1) Box(Modifier.widthIn(max = 520.dp)) {
                SettingRow(stringResource(Res.string.client_downloads_profile)) {
                    SettingDropDown(
                        view.profile,
                        profiles.map { DropDownOption(it.id, it.name) },
                        { id -> scope.launch { downloads.unlock(id, null) } },
                        tag = "downloads-profile",
                    )
                }
            }
            when {
                view.pinNeeded -> PinGate(view.profile)
                view.broken -> {
                    Text(stringResource(Res.string.client_downloads_broken), color = MaterialTheme.colorScheme.error)
                    Button(stringResource(Res.string.client_downloads_delete_all)) { scope.launch { downloads.deleteAll(DownloadKind.MOVIES) } }
                }
                else -> Downloads(vm, view)
            }
        }
    }

    @Composable
    private fun PinGate(profile: Long) {
        val scope = rememberCoroutineScope()
        var pin by remember(profile) { mutableStateOf("") }
        var wrong by remember(profile) { mutableStateOf(false) }
        Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                pin, { pin = it.filter(Char::isDigit).take(12); wrong = false },
                label = { Text(stringResource(Res.string.client_downloads_pin)) },
                visualTransformation = PasswordVisualTransformation(), singleLine = true,
            )
            if (wrong) Text(stringResource(Res.string.client_downloads_wrong_pin), color = MaterialTheme.colorScheme.error)
            Button(stringResource(Res.string.client_downloads_unlock)) {
                scope.launch {
                    wrong = !downloads.unlock(profile, pin)
                    pin = ""
                }
            }
        }
    }

    @Composable
    private fun Downloads(vm: AppViewModel, view: DownloadsView) {
        val scope = rememberCoroutineScope()
        var open by remember { mutableStateOf(emptySet<String>()) }
        Muted(stringResource(Res.string.client_downloads_space, formatSize(view.used), formatSize(view.free)))
        val days = view.daysLeft
        if (view.locked) {
            Text(stringResource(Res.string.client_downloads_expired, view.serverName), color = MaterialTheme.colorScheme.error)
        } else if (view.rows.isNotEmpty()) {
            Muted(if (days == null) stringResource(Res.string.client_downloads_never_expires) else stringResource(Res.string.client_downloads_expires, days.toString()))
        }
        if (view.rows.isEmpty()) Muted(stringResource(Res.string.client_downloads_empty))
        LazyColumn(Modifier.widthIn(max = 960.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in DownloadKind.entries) {
                val rows = view.rows.filter { it.kind == kind }
                if (rows.isEmpty()) continue
                item(key = "head-$kind") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(kindName(kind), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Muted(stringResource(Res.string.client_downloads_count, rows.size.toString(), view.caps.of(kind).toString()))
                        }
                        Button(stringResource(Res.string.client_downloads_delete_all)) { scope.launch { downloads.deleteAll(kind) } }
                    }
                }
                items(rows, key = { it.id }) { row ->
                    DownloadCard(vm, view, row, row.id in open) { open = if (row.id in open) open - row.id else open + row.id }
                }
            }
        }
    }

    @Composable
    private fun kindName(kind: DownloadKind) = stringResource(
        when (kind) {
            DownloadKind.MOVIES -> Res.string.client_downloads_movies
            DownloadKind.SEASONS -> Res.string.client_downloads_seasons
            DownloadKind.ALBUMS -> Res.string.client_downloads_albums
            DownloadKind.DOCUMENTS -> Res.string.client_downloads_documents
        },
    )

    private fun play(vm: AppViewModel, row: DownloadRow, file: DownloadedItem, scope: kotlinx.coroutines.CoroutineScope) {
        scope.launch {
            if (file.item.kind == ItemKind.DOCUMENT) vm.showDownloadedDocument(file.item) { downloads.document(row.id) }
            else downloads.play(row.id, file.item.id)?.let(vm::playPrepared)
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun DownloadCard(vm: AppViewModel, view: DownloadsView, row: DownloadRow, expanded: Boolean, toggle: () -> Unit) {
        val scope = rememberCoroutineScope()
        val usable = !view.locked
        var poster by remember(row.id) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(row.id, row.status) { if (poster == null) poster = downloads.poster(row.id)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } }
        Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, CardShape).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 600.dp
                val picture: @Composable () -> Unit = {
                    Box(Modifier.width(48.dp).height(72.dp).clip(CardShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        poster?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                }
                val names: @Composable () -> Unit = {
                    Column {
                        Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (row.subtitle.isNotEmpty()) Muted(row.subtitle)
                        status(row).takeIf { it.isNotEmpty() }?.let { Muted(it) }
                    }
                }
                val size: @Composable () -> Unit = { Muted(formatSize(row.size)) }
                val actions: @Composable () -> Unit = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val first = row.files.firstOrNull { it.done }
                        if (usable && first != null) {
                            val label = if (first.item.kind == ItemKind.DOCUMENT) Res.string.client_downloads_open else Res.string.client_item_play
                            Button(stringResource(label)) { play(vm, row, first, scope) }
                        }
                        when (row.status) {
                            DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> Button(stringResource(Res.string.client_downloads_pause)) { scope.launch { downloads.pause(row.id) } }
                            DownloadStatus.PAUSED, DownloadStatus.FAILED -> vm.client?.let { client ->
                                Button(stringResource(Res.string.client_downloads_resume)) { scope.launch { downloads.resume(client, row.id) } }
                            }
                            DownloadStatus.DONE -> Unit
                        }
                        if (row.files.size > 1) Button(stringResource(if (expanded) Res.string.client_downloads_hide_items else Res.string.client_downloads_show_items), toggle)
                        Button(stringResource(Res.string.client_downloads_delete)) { scope.launch { downloads.delete(row.id) } }
                    }
                }
                if (wide) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        picture()
                        Box(Modifier.weight(1f)) { names() }
                        Box(Modifier.width(80.dp), contentAlignment = Alignment.CenterEnd) { size() }
                        Box(Modifier.width(360.dp), contentAlignment = Alignment.CenterEnd) { actions() }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            picture()
                            Box(Modifier.weight(1f)) { names() }
                            size()
                        }
                        actions()
                    }
                }
            }
            if (row.status != DownloadStatus.DONE && row.size > 0) {
                LinearProgressIndicator(progress = { (row.done.toFloat() / row.size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
            if (expanded) row.files.forEach { file ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(file.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (usable && file.done) Button(stringResource(Res.string.client_item_play)) { play(vm, row, file, scope) }
                }
            }
        }
    }

    @Composable
    private fun status(row: DownloadRow): String = when {
        row.problem == DownloadProblem.OFFLINE -> stringResource(Res.string.client_downloads_problem_offline)
        row.problem == DownloadProblem.SPACE -> stringResource(Res.string.client_downloads_problem_space)
        row.problem == DownloadProblem.REFUSED -> stringResource(Res.string.client_downloads_problem_refused)
        row.problem == DownloadProblem.BROKEN -> stringResource(Res.string.client_downloads_problem_broken)
        row.status == DownloadStatus.QUEUED -> stringResource(Res.string.client_downloads_status_queued)
        row.status == DownloadStatus.DOWNLOADING -> stringResource(Res.string.client_downloads_status_downloading, formatSize(row.done), formatSize(row.size))
        row.status == DownloadStatus.PAUSED -> stringResource(Res.string.client_downloads_status_paused, formatSize(row.done), formatSize(row.size))
        // Whole: its size stands in the size column.
        else -> ""
    }

    @Composable
    private fun Button(text: String, onClick: () -> Unit) {
        OutlinedButton(onClick = onClick, modifier = Modifier.focusRing(PillShape)) { Text(text) }
    }
}
