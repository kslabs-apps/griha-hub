package com.ks.streamflix.client.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.AudioStream
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.SubtitleTrack
import com.ks.streamflix.client.ChosenAudio
import com.ks.streamflix.client.EmbeddedSubtitle
import com.ks.streamflix.client.PlaySubtitle
import com.ks.streamflix.client.qualityLabels
import com.ks.streamflix.client.TrackChoice
import com.ks.streamflix.client.trackNames
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_media_audio
import com.ks.streamflix.client.resources.client_media_subtitles
import com.ks.streamflix.client.resources.client_preplay_audio
import com.ks.streamflix.client.resources.client_preplay_subtitles
import com.ks.streamflix.client.resources.client_subtitles_off
import com.ks.streamflix.client.resources.client_tracks_audio
import com.ks.streamflix.client.resources.client_tracks_count
import com.ks.streamflix.client.resources.client_tracks_few_lines
import com.ks.streamflix.client.resources.client_tracks_no_subtitles
import com.ks.streamflix.client.resources.client_tracks_subtitles
import com.ks.streamflix.client.resources.client_tracks_unnamed
import com.ks.streamflix.client.resources.details_attribution_tmdb
import com.ks.streamflix.client.ui.formatTime
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.decodeImageBitmap
import com.ks.streamflix.client.ui.downscaleBitmap
import com.ks.streamflix.client.ui.focusRing
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Decoded images, bounded by both total estimated byte size ([DEFAULT_MAX_BYTES]) and entry count
 * ([DEFAULT_MAX_ENTRIES]) so a long library does not fill a low-memory TV.
 * Images are fetched at the size they are shown (the server resizes them). A picture is kept until
 * it is pushed out; "no picture" is kept only for [MISSING_MILLIS] (SF-095: a document's thumbnail
 * that was not there at one moment, or did not decode, stayed a letter until the app was restarted);
 * a load that fails or is cancelled (a card scrolled away) is not kept.
 */
object ImageCache {
    internal const val DEFAULT_MAX_BYTES = 24L * 1024L * 1024L
    internal const val DEFAULT_MAX_ENTRIES = 120
    internal const val MISSING_MILLIS = 5_000L
    private class Entry(val image: ImageBitmap?, val bytes: Long, val until: Long)
    private var maxBytes: Long = DEFAULT_MAX_BYTES
    private var maxEntries: Int = DEFAULT_MAX_ENTRIES
    private var totalBytes: Long = 0L
    private val map = LinkedHashMap<String, Entry>(DEFAULT_MAX_ENTRIES, 0.75f, true)
    private val frameSources = HashSet<String>()
    internal var now: () -> Long = { com.ks.streamflix.client.SystemClock.elapsed() }

    fun markFrameSource(key: String, isFrame: Boolean) = synchronized(frameSources) {
        if (isFrame) frameSources.add(key) else frameSources.remove(key)
    }

    fun isFrameSource(key: String): Boolean = synchronized(frameSources) { key in frameSources }

    private fun estimateBytes(image: ImageBitmap?): Long =
        if (image == null) 0L else image.width.toLong() * image.height.toLong() * 4L

    private fun evictLocked() {
        while (map.size > maxEntries || totalBytes > maxBytes) {
            val eldest = map.keys.firstOrNull() ?: break
            val removed = map.remove(eldest)
            if (removed != null) totalBytes = (totalBytes - removed.bytes).coerceAtLeast(0L)
        }
    }

    fun peek(key: String): ImageBitmap? = synchronized(map) { map[key]?.takeIf { it.image != null }?.image }

    internal fun put(key: String, image: ImageBitmap) {
        val bytes = estimateBytes(image)
        synchronized(map) {
            if (bytes > maxBytes) {
                map.remove(key)?.let { totalBytes = (totalBytes - it.bytes).coerceAtLeast(0L) }
                return
            }
            val previous = map.put(key, Entry(image, bytes, now() + MISSING_MILLIS))
            if (previous != null) totalBytes = (totalBytes - previous.bytes).coerceAtLeast(0L)
            totalBytes += bytes
            evictLocked()
        }
    }

    suspend fun get(key: String, load: suspend () -> ImageBitmap?): ImageBitmap? {
        synchronized(map) {
            val kept = map[key]
            if (kept != null) {
                if (kept.image != null || now() < kept.until) return kept.image
                val removed = map.remove(key)
                if (removed != null) totalBytes = (totalBytes - removed.bytes).coerceAtLeast(0L)
            }
        }
        val image = load()
        val bytes = estimateBytes(image)
        synchronized(map) {
            if (image != null && bytes > maxBytes) {
                map.remove(key)?.let { totalBytes = (totalBytes - it.bytes).coerceAtLeast(0L) }
                return image
            }
            val previous = map.put(key, Entry(image, bytes, now() + MISSING_MILLIS))
            if (previous != null) totalBytes = (totalBytes - previous.bytes).coerceAtLeast(0L)
            totalBytes += bytes
            evictLocked()
        }
        return image
    }

    internal fun currentBytes(): Long = synchronized(map) { totalBytes }

    internal fun currentCount(): Int = synchronized(map) { map.size }

    internal fun configure(maxBytes: Long = DEFAULT_MAX_BYTES, maxEntries: Int = DEFAULT_MAX_ENTRIES) = synchronized(map) {
        this.maxBytes = maxBytes.coerceAtLeast(0L)
        this.maxEntries = maxEntries.coerceAtLeast(0)
        evictLocked()
    }

    internal fun clear() {
        synchronized(map) {
            map.clear()
            totalBytes = 0L
        }
        synchronized(frameSources) {
            frameSources.clear()
        }
    }
}

internal const val METADATA_LRU_MAX = 120
internal const val METADATA_TTL_MILLIS = 3 * 60_000L

private class CachedMeta<T>(val value: T, val until: Long)

internal class MetadataLru<T : Any>(private val maxEntries: Int = METADATA_LRU_MAX) {
    private val map = LinkedHashMap<String, CachedMeta<T>>(maxEntries, 0.75f, true)

    fun get(key: String, nowMs: Long): T? = synchronized(map) {
        val kept = map[key] ?: return null
        if (nowMs < kept.until) return kept.value
        map.remove(key)
        null
    }

    fun put(key: String, value: T, nowMs: Long) = synchronized(map) {
        map[key] = CachedMeta(value, nowMs + METADATA_TTL_MILLIS)
        while (map.size > maxEntries) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }

    fun clear() = synchronized(map) { map.clear() }
}

/**
 * Plugin `metadata` (pairs with the server's metadata plugins, `local-metadata` and `tmdb`):
 * posters on the cards, and the plot, genres and rating on an item's page, with TMDB's notice
 * when TMDB supplied anything.
 */
class MetadataPlugin : ClientPlugin {
    override val id = "metadata"

    override fun install(context: ClientPluginContext) {
        context.addCardImage { client, item, width ->
            val key = "${client.cacheKey}|${item.id}|poster|$width"
            ImageCache.get(key) {
                val (bytes, source) = client.imageWithSource(item.id, ImageKind.POSTER, width) ?: return@get null
                val bmp = decodeImageBitmap(bytes) ?: return@get null
                ImageCache.markFrameSource("${client.cacheKey}|${item.id}", source == "frame-posters")
                ImageCache.put("$key|blur24", downscaleBitmap(bmp, 24))
                bmp
            }
        }
        context.addCardBackdrop { client, item, width ->
            ImageCache.get("${client.cacheKey}|${item.id}|backdrop|$width") {
                client.image(item.id, ImageKind.BACKDROP, width)?.let { decodeImageBitmap(it) }
            }
        }
        context.addCardLogo { client, item, width ->
            ImageCache.get("${client.cacheKey}|${item.id}|logo|$width") {
                client.image(item.id, ImageKind.LOGO, width)?.let { decodeImageBitmap(it) }
            }
        }
        val detailsCache = MetadataLru<ItemDetails>()
        var cachedDetails by mutableStateOf<ItemDetails?>(null)
        context.setItemDetailsProvider { id -> cachedDetails?.takeIf { it.itemId == id } }
        context.setItemDetailsLoader { client, item ->
            val key = "${client.cacheKey}|${item.id}"
            detailsCache.get(key, ImageCache.now()) ?: try {
                client.details(item.id).also { detailsCache.put(key, it, ImageCache.now()) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        context.addServerListener(object : ServerListener {
            override fun switched() {
                detailsCache.clear()
                cachedDetails = null
            }
        })
        context.addDetailSection(object : DetailSection {
            var details by mutableStateOf<ItemDetails?>(null)

            override suspend fun load(client: StreamflixClient, item: Item) {
                details = null
                cachedDetails = null
                val key = "${client.cacheKey}|${item.id}"
                val loaded = detailsCache.get(key, ImageCache.now()) ?: try {
                    client.details(item.id).also { detailsCache.put(key, it, ImageCache.now()) }
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                details = loaded
                cachedDetails = loaded
            }

            @Composable
            override fun Content(item: Item) {
                val d = details?.takeIf { it.itemId == item.id } ?: return
                // Hero layout renders rating, genres, plot & TMDB attribution at the bottom of DetailScreen.
                if (com.ks.streamflix.client.ui.LocalItemDetails.current(item.id) != null) {
                    return
                }
                Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val facts = listOfNotNull(d.rating?.let { "★ ${(it * 10).toInt() / 10.0}" }, d.genres.takeIf { it.isNotEmpty() }?.joinToString(", "))
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    d.plot?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if ("tmdb" in d.sources) {
                        Text(stringResource(Res.string.details_attribution_tmdb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        })
    }
}

/** Plugin `media-info`: one line on an item's page, such as `1:42:10 · 1920×1080 · H264 · 2 audio tracks`. */
class MediaInfoPlugin : ClientPlugin {
    override val id = "media-info"

    override fun install(context: ClientPluginContext) {
        val infoCache = MetadataLru<MediaInfo>()
        var cachedInfo by mutableStateOf<MediaInfo?>(null)
        context.setItemMediaInfoProvider { id -> cachedInfo?.takeIf { it.itemId == id } }
        context.setItemMediaInfoLoader { client, item ->
            val key = "${client.cacheKey}|${item.id}"
            infoCache.get(key, ImageCache.now()) ?: try {
                client.mediaInfo(item.id).also { infoCache.put(key, it, ImageCache.now()) }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        context.addServerListener(object : ServerListener {
            override fun switched() {
                infoCache.clear()
                cachedInfo = null
            }
        })
        context.addDetailSection(object : DetailSection {
            var info by mutableStateOf<MediaInfo?>(null)

            override suspend fun load(client: StreamflixClient, item: Item) {
                info = null
                cachedInfo = null
                val key = "${client.cacheKey}|${item.id}"
                val loaded = infoCache.get(key, ImageCache.now()) ?: try {
                    client.mediaInfo(item.id).also { infoCache.put(key, it, ImageCache.now()) }
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                info = loaded
                cachedInfo = loaded
            }

            @Composable
            override fun Content(item: Item) {
                val m = info?.takeIf { it.itemId == item.id } ?: return
                val parts = buildList {
                    m.durationMs?.let { add(formatTime(it)) }
                    m.video?.let { add("${it.width}×${it.height}"); add(it.codec.uppercase() + if (it.hdr) " HDR" else "") }
                    if (m.audio.isNotEmpty()) add(pluralStringResource(Res.plurals.client_media_audio, m.audio.size, m.audio.size.toString()))
                    if (m.subtitles.isNotEmpty()) add(pluralStringResource(Res.plurals.client_media_subtitles, m.subtitles.size, m.subtitles.size.toString()))
                }
                val alreadyInHero = com.ks.streamflix.client.ui.LocalItemMediaInfo.current(item.id) != null
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!alreadyInHero) {
                        val quality = qualityLabels(m)
                        if (quality.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                quality.forEach { label ->
                                    com.ks.streamflix.client.ui.QualityChip(label)
                                }
                            }
                        }
                    }
                    if (parts.isNotEmpty()) {
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        })
    }
}

/**
 * Plugin `subtitles` (pairs with the server plugin): the audio and subtitle choice on a film or
 * episode page, two buttons opening a list each (specs/episode-page.md), which the built-in player
 * then starts with. The viewer's choice is remembered for that item on this device.
 */
class SubtitlesPlugin : ClientPlugin {
    override val id = "subtitles"

    override fun install(context: ClientPluginContext) {
        val lists = context.host.trackLists
        val settings = context.host.settings
        var forItem by mutableStateOf<Long?>(null)
        // The saved server the tracks are from: two servers use the same item IDs.
        var forServer: String? = null
        /** Null until the server has answered, and for a server without subtitles. */
        var tracks by mutableStateOf<List<SubtitleTrack>?>(null)
        var audio by mutableStateOf<List<AudioStream>>(emptyList())
        var chosen by mutableStateOf<String?>(null)
        /** The ffprobe index of the audio the viewer chose; null: left to the player. */
        var chosenAudio by mutableStateOf<Int?>(null)
        /** Tracks which item id is currently in-flight to prevent duplicate preload fetches. */
        var loadingFor: Long? = null

        suspend fun loadTracks(client: StreamflixClient, item: Item) {
            if (!com.ks.streamflix.client.ui.hasTracks(item.kind)) { forItem = null; return }
            if (forItem == item.id && forServer == client.serverKey && (tracks != null || audio.isNotEmpty() || loadingFor == item.id)) return
            loadingFor = item.id
            forItem = item.id
            forServer = client.serverKey
            tracks = null
            audio = emptyList()
            val found = runCatching { client.subtitles(item.id) }.getOrNull()
            val heard = runCatching { client.mediaInfo(item.id) }.getOrNull()?.audio.orEmpty()
            if (forServer != client.serverKey || forItem != item.id) return
            val kept = TrackMemory.read(settings.getString(TrackMemory.key(forServer, item.id)))
            val usual = pickDefaultSubtitle(found)?.id
            chosen = resolvePrePlaySubtitleId(found, kept, usual)
            chosenAudio = resolvePrePlayAudioIndex(heard, kept)
            audio = heard
            tracks = found
            loadingFor = null
        }

        fun keep(change: (KeptTracks) -> KeptTracks) {
            val itemId = forItem ?: return
            val key = TrackMemory.key(forServer, itemId)
            settings.putString(key, TrackMemory.write(change(TrackMemory.read(settings.getString(key)))))
        }

        @Composable
        fun InlineDropdowns(item: Item, modifier: Modifier, onFocusTaken: () -> Unit) {
            if (forItem != item.id || !com.ks.streamflix.client.ui.hasTracks(item.kind)) return
            val subtitles = tracks
            if (subtitles.isNullOrEmpty() && audio.isEmpty()) return
            val unnamed = stringResource(Res.string.client_tracks_unnamed, "%n%")
            fun choices(pairs: List<Pair<String, String?>>) = pairs.zip(trackNames(pairs.map { it.second to null })) { (id, language), name ->
                TrackChoice(id, language, name.ifEmpty { unnamed.replace("%n%", (pairs.indexOfFirst { it.first == id } + 1).toString()) })
            }
            val heard = choices(audio.map { it.index.toString() to it.language })
            val heardNow = (chosenAudio ?: audio.firstOrNull { it.default }?.index ?: audio.firstOrNull()?.index)?.toString()
            val subList = subtitles.orEmpty()
            val fewLabel = stringResource(Res.string.client_tracks_few_lines, "%n%")
            val read = subList.zip(subtitleDisplayNames(subList, unnamed, fewLabel)) { track, name ->
                TrackChoice(track.id, track.language, name)
            }
            if (heard.isNotEmpty()) {
                val activeName = heard.firstOrNull { it.id == heardNow }?.name.orEmpty()
                val options = heard.map { com.ks.streamflix.client.ui.DropDownOption(it.id, it.name) }
                com.ks.streamflix.client.ui.SettingDropDown(
                    current = heardNow.orEmpty(),
                    options = options,
                    onPick = { id ->
                        chosenAudio = id.toInt()
                        keep { it.copy(audio = id.toInt()) }
                    },
                    tag = "preplayAudio",
                    modifier = modifier,
                    buttonMinWidth = 0.dp,
                    menuMinWidth = 200.dp,
                    buttonLabel = stringResource(Res.string.client_preplay_audio, activeName),
                    onButtonFocused = onFocusTaken,
                )
            }
            if (read.isNotEmpty()) {
                val offLabel = stringResource(Res.string.client_subtitles_off)
                val activeName = read.firstOrNull { it.id == chosen }?.name ?: offLabel
                val options = listOf(com.ks.streamflix.client.ui.DropDownOption("", offLabel)) +
                    read.map { com.ks.streamflix.client.ui.DropDownOption(it.id, it.name) }
                com.ks.streamflix.client.ui.SettingDropDown(
                    current = chosen.orEmpty(),
                    options = options,
                    onPick = { id ->
                        val next = id.ifEmpty { null }
                        chosen = next
                        keep { it.copy(subtitle = next, subtitlesOff = next == null) }
                    },
                    tag = "preplaySubtitles",
                    modifier = modifier,
                    buttonMinWidth = 0.dp,
                    menuMinWidth = 200.dp,
                    buttonLabel = stringResource(Res.string.client_preplay_subtitles, activeName),
                    onButtonFocused = onFocusTaken,
                )
            }
        }

        context.setPrePlayTrackControls(object : PrePlayTrackControls {
            override suspend fun preload(client: StreamflixClient, item: Item) = loadTracks(client, item)

            @Composable
            override fun Content(item: Item, modifier: Modifier, onFocusTaken: () -> Unit) =
                InlineDropdowns(item, modifier, onFocusTaken)
        })

        context.addDetailSection(object : DetailSection {
            override suspend fun load(client: StreamflixClient, item: Item) = loadTracks(client, item)

            @Composable
            override fun Content(item: Item) {
                if (LocalInlinePrePlayTracks.current) return
                if (forItem != item.id || !com.ks.streamflix.client.ui.hasTracks(item.kind)) return
                val subtitles = tracks
                if (subtitles == null && audio.isEmpty()) return
                var open by remember(item.id) { mutableStateOf<String?>(null) }
                val unnamed = stringResource(Res.string.client_tracks_unnamed, "%n%")
                fun choices(pairs: List<Pair<String, String?>>) = pairs.zip(trackNames(pairs.map { it.second to null })) { (id, language), name ->
                    TrackChoice(id, language, name.ifEmpty { unnamed.replace("%n%", (pairs.indexOfFirst { it.first == id } + 1).toString()) })
                }
                val heard = choices(audio.map { it.index.toString() to it.language })
                val heardNow = (chosenAudio ?: audio.firstOrNull { it.default }?.index ?: audio.firstOrNull()?.index)?.toString()
                val subList = subtitles.orEmpty()
                val fewLabel = stringResource(Res.string.client_tracks_few_lines, "%n%")
                val read = subList.zip(subtitleDisplayNames(subList, unnamed, fewLabel)) { track, name ->
                    TrackChoice(track.id, track.language, name)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (heard.isNotEmpty()) {
                        TrackButton(
                            stringResource(Res.string.client_tracks_audio, heard.firstOrNull { it.id == heardNow }?.name.orEmpty()),
                            pluralStringResource(Res.plurals.client_tracks_count, heard.size, heard.size.toString()),
                        ) { open = "audio" }
                    }
                    if (subtitles != null) {
                        if (read.isEmpty()) TrackButton(stringResource(Res.string.client_tracks_no_subtitles), null, enabled = false) {}
                        else TrackButton(
                            stringResource(Res.string.client_tracks_subtitles, read.firstOrNull { it.id == chosen }?.name ?: stringResource(Res.string.client_subtitles_off)),
                            pluralStringResource(Res.plurals.client_media_subtitles, read.size, read.size.toString()),
                        ) { open = "subtitles" }
                    }
                }
                when (open) {
                    "audio" -> lists.Audio(heard, heardNow, { id ->
                        chosenAudio = id.toInt()
                        keep { it.copy(audio = id.toInt()) }
                        open = null
                    }) { open = null }
                    "subtitles" -> lists.Subtitles(read, chosen, { id ->
                        chosen = id
                        keep { it.copy(subtitle = id, subtitlesOff = id == null) }
                        open = null
                    }) { open = null }
                }
            }
        })
        context.addPlayDecorator { client, item, request ->
            if (forItem != item.id || forServer != client.serverKey) return@addPlayDecorator request.copy(subtitles = emptyList())
            val available = tracks.orEmpty()
            fun asPlay(track: SubtitleTrack) = PlaySubtitle(client.url(track.path), track.language, track.label, embedded = track.id.startsWith(EMBEDDED))
            // The player can switch between the text tracks while watching.
            val all = request.copy(
                subtitles = available.filterNot { it.burnIn }.map(::asPlay),
                audio = audio.indexOfFirst { it.index == chosenAudio }.takeIf { it >= 0 }?.let { ChosenAudio(audio[it].index, it) },
            )
            val track = available.firstOrNull { it.id == chosen } ?: return@addPlayDecorator all
            // A picture track is burned in by the server's transcode plugin; a text track is drawn by the player.
            if (track.burnIn) all.copy(burnSubtitleIndex = track.streamIndex)
            else all.copy(
                subtitle = asPlay(track),
                embeddedSubtitle = available.filter { it.id.startsWith(EMBEDDED) }.sortedBy { it.streamIndex }
                    .indexOfFirst { it.id == track.id }.takeIf { it >= 0 }?.let { EmbeddedSubtitle(it, track.language) },
            )
        }
    }
}

/** How the server names a subtitle track that is inside the file (`stream-<index>`). */
private const val EMBEDDED = "stream-"

/** A page's choice for one item: an audio stream, a subtitle, or subtitles off. */
data class KeptTracks(val audio: Int? = null, val subtitle: String? = null, val subtitlesOff: Boolean = false)

/** How a page's choice is kept in the settings: `audio|subtitle`, with `-` for subtitles off. */
object TrackMemory {
    fun key(server: String?, item: Long) = "tracks.${server.orEmpty()}.$item"

    fun write(kept: KeptTracks) = "${kept.audio ?: ""}|${if (kept.subtitlesOff) "-" else kept.subtitle.orEmpty()}"

    fun read(value: String?): KeptTracks {
        val parts = value?.split('|', limit = 2) ?: return KeptTracks()
        val subtitle = parts.getOrNull(1).orEmpty()
        return KeptTracks(parts[0].toIntOrNull(), subtitle.takeIf { it.isNotEmpty() && it != "-" }, subtitle == "-")
    }
}

/** True when a screen already displays inline pre-play Audio / Subtitle dropdowns beside Play / Resume. */
internal val LocalInlinePrePlayTracks = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Resolves initial pre-play audio stream index from persisted [TrackMemory], falling back to null (player default). */
internal fun resolvePrePlayAudioIndex(audio: List<AudioStream>, kept: KeptTracks): Int? =
    kept.audio?.takeIf { index -> audio.any { it.index == index } }

/** Resolves initial pre-play subtitle track id from persisted [TrackMemory] or [defaultSubtitleId]. */
internal fun resolvePrePlaySubtitleId(tracks: List<SubtitleTrack>?, kept: KeptTracks, defaultSubtitleId: String?): String? = when {
    kept.subtitlesOff -> null
    tracks?.any { it.id == kept.subtitle } == true -> kept.subtitle
    else -> defaultSubtitleId
}

/** Prefers a full track with default/forced (or another full track of the same language) over a `fewLines` track (B3). */
internal fun pickDefaultSubtitle(tracks: List<SubtitleTrack>?): SubtitleTrack? =
    tracks?.firstOrNull { it.default && !it.fewLines }
        ?: tracks?.firstOrNull { it.forced && !it.fewLines }
        ?: tracks?.firstOrNull { d -> !d.fewLines && tracks.any { it.default && it.fewLines && it.language?.equals(d.language, ignoreCase = true) == true } }
        ?: tracks?.firstOrNull { it.default }
        ?: tracks?.firstOrNull { it.forced }

/** Formats subtitle choices so `fewLines` tracks clearly say `(few lines)` without unnecessarily numbering a lone full track. */
internal fun subtitleDisplayNames(tracks: List<SubtitleTrack>, unnamedTemplate: String, fewLinesTemplate: String): List<String> {
    val fullOnly = tracks.filterNot { it.fewLines }
    val fullNames = trackNames(fullOnly.map { it.language to null }).iterator()
    val fullById = fullOnly.associate { it.id to fullNames.next() }
    val baseNames = trackNames(tracks.map { it.language to null })
    return tracks.mapIndexed { idx, track ->
        if (track.fewLines) {
            val langOnly = trackNames(listOf(track.language to null)).first().ifEmpty {
                unnamedTemplate.replace("%n%", (idx + 1).toString())
            }
            fewLinesTemplate.replace("%n%", langOnly)
        } else {
            fullById[track.id]?.ifEmpty { null }
                ?: baseNames[idx].ifEmpty { unnamedTemplate.replace("%n%", (idx + 1).toString()) }
        }
    }
}

/** “Audio: Hindi ▾” with how many there are; without anything to choose it takes no focus. */
@Composable
internal fun TrackButton(label: String, count: String?, enabled: Boolean = true, onClick: () -> Unit) {
    com.ks.streamflix.client.ui.TonalActionButton(onClick = onClick, enabled = enabled) {
        Text(label)
        if (count != null) {
            Surface(Modifier.padding(start = 8.dp), shape = PillShape, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)) {
                Text(count, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
