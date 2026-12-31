package com.ks.streamflix.client.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Item
import com.ks.streamflix.client.TitledItems
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_continue_heading
import com.ks.streamflix.client.ui.ItemRow
import org.jetbrains.compose.resources.stringResource

/**
 * Plugin `watch-state` (pairs with the server plugin of the same id): the "Continue watching" row,
 * Resume on an item's page, and the player's progress saved on the server. Quiet when the server
 * does not have the plugin.
 */
class WatchStatePlugin : ClientPlugin {
    override val id = "watch-state"

    override fun install(context: ClientPluginContext) {
        val progressByItem = mutableStateMapOf<Long, Float>()
        val remainingByItem = mutableStateMapOf<Long, Long>()
        val watchedByItem = mutableStateMapOf<Long, Boolean>()
        val watchProgressByItem = mutableStateMapOf<Long, com.ks.streamflix.api.WatchProgress>()
        val loadedLibraries = mutableStateMapOf<Long, Boolean>()
        context.setCardProgressProvider { itemId -> progressByItem[itemId] }
        context.setCardRemainingMsProvider { itemId -> remainingByItem[itemId] }
        context.setCardWatchedProvider { itemId -> watchedByItem[itemId] == true }
        context.setCardWatchProgressProvider { itemId -> watchProgressByItem[itemId] }
        context.setCardLibraryWatchedLoadedProvider { libId -> loadedLibraries[libId] == true }
        val continuing = object : HomeSection {
            override val id = "continue-watching"
            override var items by mutableStateOf<List<Item>>(emptyList())

            override suspend fun refresh(client: StreamflixClient) {
                val list = try {
                    client.continueWatching()
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    return
                }
                list.forEach { entry ->
                    watchProgressByItem[entry.item.id] = entry.progress
                    if (entry.progress.watched) {
                        watchedByItem[entry.item.id] = true
                        progressByItem.remove(entry.item.id)
                        remainingByItem.remove(entry.item.id)
                    } else if (entry.progress.durationMs > 0) {
                        watchedByItem.remove(entry.item.id)
                        if (entry.progress.positionMs > 0) {
                            progressByItem[entry.item.id] = (entry.progress.positionMs.toFloat() / entry.progress.durationMs.toFloat()).coerceIn(0f, 1f)
                            remainingByItem[entry.item.id] = (entry.progress.durationMs - entry.progress.positionMs).coerceAtLeast(0L)
                        } else {
                            progressByItem.remove(entry.item.id)
                            remainingByItem.remove(entry.item.id)
                        }
                    }
                }
                val available = list.map { it.item }.filter { it.available }.distinctBy { it.id }
                items = try {
                    TitledItems.of(client, available)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    available
                }
            }

            @Composable
            override fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit) {
                if (items.isEmpty()) return
                val spotlightActive = com.ks.streamflix.client.ui.LocalContinueSpotlightActive.current
                val rowItems = if (spotlightActive) items.drop(1) else items
                if (rowItems.isEmpty()) return
                val isTv = com.ks.streamflix.client.ui.LocalIsTv.current
                val homeInset = com.ks.streamflix.client.ui.LocalHomeHorizontalInset.current
                val rowInset = if (isTv) 8.dp else 6.dp
                Column(verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 8.dp)) {
                    Text(
                        stringResource(Res.string.client_continue_heading),
                        style = if (isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = homeInset + rowInset, end = homeInset),
                    )
                    ItemRow(rowItems, focusId, onFocused, open = open, wideOnly = true)
                }
            }
        }
        fun clearAll() {
            continuing.items = emptyList()
            progressByItem.clear()
            remainingByItem.clear()
            watchedByItem.clear()
            watchProgressByItem.clear()
            loadedLibraries.clear()
        }
        context.addHomeSection(continuing)
        context.addProfileListener { _, _ -> clearAll() }
        context.addServerListener(object : ServerListener {
            override fun switched() {
                clearAll()
            }
        })
        context.addResumePosition { client, item ->
            client.itemProgress(item.id).takeIf { !it.watched && it.positionMs > 0L }?.positionMs
        }
        fun applyProgress(all: List<com.ks.streamflix.api.WatchProgress>) {
            all.forEach { p ->
                watchProgressByItem[p.itemId] = p
                if (p.durationMs > 0 && !p.watched && p.positionMs > 0) {
                    progressByItem[p.itemId] = (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f)
                    remainingByItem[p.itemId] = (p.durationMs - p.positionMs).coerceAtLeast(0L)
                } else {
                    progressByItem.remove(p.itemId)
                    remainingByItem.remove(p.itemId)
                }
                if (p.watched) watchedByItem[p.itemId] = true else watchedByItem.remove(p.itemId)
            }
        }
        context.setWatchedState(object : WatchedState {
            override suspend fun isWatched(client: StreamflixClient, item: Item): Boolean {
                val all = client.progress(item.libraryId)
                applyProgress(all)
                loadedLibraries[item.libraryId] = true
                return all.any { it.itemId == item.id && it.watched }
            }

            override suspend fun refreshLibrary(client: StreamflixClient, libraryId: Long) {
                applyProgress(client.progress(libraryId))
                loadedLibraries[libraryId] = true
            }

            override suspend fun set(client: StreamflixClient, item: Item, watched: Boolean) {
                client.setWatched(item.id, watched)
                watchProgressByItem[item.id] = com.ks.streamflix.api.WatchProgress(
                    itemId = item.id,
                    positionMs = 0L,
                    durationMs = watchProgressByItem[item.id]?.durationMs ?: item.durationMs ?: 0L,
                    watched = watched,
                    updatedAt = com.ks.streamflix.client.SystemClock.now(),
                )
                if (watched) {
                    watchedByItem[item.id] = true
                    progressByItem.remove(item.id)
                    remainingByItem.remove(item.id)
                } else {
                    watchedByItem.remove(item.id)
                }
            }
        })
        context.addPlaybackListener(object : PlaybackListener {
            override suspend fun progress(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) {
                if (durationMs > 0) {
                    progressByItem[item.id] = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    if (positionMs > 0) remainingByItem[item.id] = (durationMs - positionMs).coerceAtLeast(0L)
                    watchProgressByItem[item.id] = com.ks.streamflix.api.WatchProgress(
                        itemId = item.id,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        watched = false,
                        updatedAt = com.ks.streamflix.client.SystemClock.now(),
                    )
                }
                client.saveProgress(item.id, positionMs, durationMs)
            }

            override suspend fun stopped(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) {
                if (durationMs > 0) {
                    val share = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    watchProgressByItem[item.id] = com.ks.streamflix.api.WatchProgress(
                        itemId = item.id,
                        positionMs = if (share >= 0.9f) 0L else positionMs,
                        durationMs = durationMs,
                        watched = share >= 0.9f,
                        updatedAt = com.ks.streamflix.client.SystemClock.now(),
                    )
                    if (share >= 0.9f) {
                        watchedByItem[item.id] = true
                        progressByItem.remove(item.id)
                        remainingByItem.remove(item.id)
                    } else {
                        progressByItem[item.id] = share
                        if (positionMs > 0) remainingByItem[item.id] = (durationMs - positionMs).coerceAtLeast(0L)
                    }
                    client.saveProgress(item.id, positionMs, durationMs)
                }
            }
        })
    }
}
