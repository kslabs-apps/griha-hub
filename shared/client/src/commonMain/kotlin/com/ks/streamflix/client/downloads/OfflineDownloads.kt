package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.Item
import com.ks.streamflix.api.OfflineCaps
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.client.net.StreamflixClient
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/**
 * Offline downloads (D73, specs/offline-downloads.md) as the screens see them: the one seam between
 * the app and the download manager, its encryption and the player's encrypted source.
 */
interface OfflineDownloads {
    /** What the current server's current profile has; changes as downloads move. */
    val view: StateFlow<DownloadsView>

    /** Reads the records again for the server and profile in use now, and checks the expiry. */
    suspend fun refresh()

    /**
     * The check-in: the device's rules are asked for, which renews the downloads. A refused (unpaired)
     * device loses its downloads here; an unreachable server changes nothing.
     * Throws [com.ks.streamflix.client.net.ApiException] when the server did not give its rules.
     */
    suspend fun checkIn(client: StreamflixClient)

    /** The mandatory check before a download: exact sizes, real free space and the cap. */
    suspend fun plan(client: StreamflixClient, request: DownloadRequest): DownloadPlan

    suspend fun start(client: StreamflixClient, plan: DownloadPlan.Ready)

    suspend fun pause(id: String)
    suspend fun resume(client: StreamflixClient, id: String)
    suspend fun delete(id: String)
    suspend fun deleteAll(kind: DownloadKind)

    /** This device is no longer [server]'s (unpaired, signed out, removed): everything of it goes. */
    suspend fun wipe(server: String)

    /** The profiles with downloads on the server in use. */
    suspend fun profiles(): List<DownloadProfile>

    /** Looks at another profile's downloads; false when its PIN is needed or wrong. */
    suspend fun unlock(profile: Long, pin: String?): Boolean

    /** A profile was chosen on the server: [pin] is what it asked for, kept (hashed) for use offline. */
    suspend fun profileChosen(profile: Long, name: String, pin: String?)

    /** What the player is asked to play from the download [id], starting at [itemId]; null when it cannot. */
    suspend fun play(id: String, itemId: Long, startMs: Long? = null): PlayRequest?

    /** The request for [itemId] among the downloads, for Next and Previous; null when not downloaded. */
    suspend fun playNext(itemId: Long, startMs: Long): PlayRequest?

    /** A downloaded document's bytes, decrypted in memory. */
    suspend fun document(id: String): ByteArray?

    suspend fun poster(id: String): ByteArray?

    suspend fun progress(itemId: Long, positionMs: Long, durationMs: Long)
}

/** An encrypted download as the platform's player takes it; decrypted only while being read. */
interface OfflineMedia {
    /** Names the download; no address a network or a file system knows. */
    val uri: String
}

@Serializable
enum class DownloadKind { MOVIES, SEASONS, ALBUMS, DOCUMENTS }

fun OfflineCaps.of(kind: DownloadKind): Int = when (kind) {
    DownloadKind.MOVIES -> movies
    DownloadKind.SEASONS -> seasons
    DownloadKind.ALBUMS -> albums
    DownloadKind.DOCUMENTS -> documents
}

@Serializable
enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, FAILED, DONE }

@Serializable
enum class DownloadProblem {
    /** The server could not be reached. */
    OFFLINE,
    /** The free space fell to the floor. */
    SPACE,
    /** The server refused (the profile's session ended, or it may no longer see it). */
    REFUSED,
    /** The file changed on the server, or did not arrive whole. */
    BROKEN,
}

/** One thing to download: a movie, a season, an album or a document. [key] is the same for the same thing. */
class DownloadRequest(
    val kind: DownloadKind,
    val key: String,
    val title: String,
    val subtitle: String = "",
    val items: List<WantedItem>,
)

class WantedItem(val item: Item, val title: String = item.title, val artist: String? = null, val album: String? = null)

sealed interface DownloadPlan {
    /** [bytes]: what will be kept on this device (encrypted); [free] and [floor]: the space there is and what stays free. */
    class Ready(val request: DownloadRequest, val files: List<PlannedFile>, val bytes: Long, val free: Long, val floor: Long) : DownloadPlan

    /** [queued]: what downloads already waiting will still take. */
    data class NoSpace(val bytes: Long, val free: Long, val floor: Long, val queued: Long) : DownloadPlan

    data class CapReached(val cap: Int, val used: Int) : DownloadPlan

    data object AlreadyThere : DownloadPlan

    /** [code]: a language-file key (a server's error code or `client.*`). */
    data class Unavailable(val code: String) : DownloadPlan
}

class PlannedFile(val wanted: WantedItem, val size: Long, val version: Long, val container: String)

/** One download as listed. [size] is its files' size, [done] what has arrived. */
data class DownloadRow(
    val id: String,
    val kind: DownloadKind,
    val key: String,
    val title: String,
    val subtitle: String,
    val status: DownloadStatus,
    val problem: DownloadProblem?,
    val size: Long,
    val done: Long,
    val files: List<DownloadedItem>,
)

data class DownloadedItem(val item: Item, val title: String, val done: Boolean, val positionMs: Long)

data class DownloadProfile(val id: Long, val name: String, val pin: Boolean)

data class DownloadsView(
    val rows: List<DownloadRow> = emptyList(),
    val caps: OfflineCaps = OfflineCaps(),
    /** Whole days the downloads stay usable without another check-in; null: they never expire. */
    val daysLeft: Long? = null,
    /** The time is over: kept, but not opened until the server is reached. */
    val locked: Boolean = false,
    /** The profile's PIN is needed before its downloads are shown. */
    val pinNeeded: Boolean = false,
    val profile: Long = 0,
    val serverName: String = "",
    val free: Long = 0,
    val used: Long = 0,
    /** The records cannot be read (the device's key is gone): only deleting everything is left. */
    val broken: Boolean = false,
)
