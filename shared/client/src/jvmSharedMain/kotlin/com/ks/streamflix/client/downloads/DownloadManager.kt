package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.client.SongInfo
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.utility.file.FileResult
import com.ks.utility.file.crypto.ChunkedAesGcm
import com.ks.utility.file.crypto.EncryptedFileWriter
import com.ks.utility.file.crypto.KeyWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.coroutines.coroutineContext

/** Which server and profile the app is on now. */
data class DownloadViewer(val server: String, val serverName: String, val profile: Long)

/** An encrypted download for the player: [open] gives its bytes decrypted as they are read, never on disk. */
class EncryptedMedia(override val uri: String, val open: () -> SeekableByteChannel) : OfflineMedia

/**
 * The download manager (D73, specs/offline-downloads.md). One per downloads folder and process.
 * One download runs at a time, while the app's process lives; a stopped one goes on from the bytes it
 * has. Nothing is read or made until the first call.
 */
class DownloadManager(
    folder: Path,
    wrapper: () -> KeyWrapper,
    private val source: DownloadSource = HttpDownloadSource(),
    private val viewer: () -> DownloadViewer?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Free and total bytes of the storage [folder] is on. */
    private val space: () -> Pair<Long, Long> = { defaultSpace(folder) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : OfflineDownloads {
    private val store = DownloadStore(folder, wrapper)
    private val lock = Mutex()
    private var data = StoredDownloads()
    private var loaded = false
    private var broken = false

    private val shown = MutableStateFlow(DownloadsView())
    override val view: StateFlow<DownloadsView> = shown.asStateFlow()

    /** Profiles whose PIN was accepted while the app runs, as `server|profile`. */
    private val unlocked = mutableSetOf<String>()

    /** Another profile looked at on the Downloads screen; null: the one in use. */
    private var looking: Long? = null

    private var client: StreamflixClient? = null
    private var worker: Job? = null
    private var active: String? = null

    // ---- Records ---------------------------------------------------------------------------------

    private suspend fun <T> locked(block: () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            load()
            block()
        }
    }

    private fun load() {
        if (loaded) return
        loaded = true
        val read = store.load()
        if (read == null) {
            broken = true
            return
        }
        // What was arriving when the app ended waits its turn again.
        data = read.copy(records = read.records.map { if (it.status == DownloadStatus.DOWNLOADING) it.copy(status = DownloadStatus.QUEUED) else it })
        store.sweep(names(data.records))
    }

    private fun names(records: List<StoredRecord>): Set<String> =
        records.flatMap { record -> record.files.map { it.name } + listOfNotNull(record.poster?.name) }.toSet()

    private fun change(next: StoredDownloads) {
        data = next
        if (!broken) store.save(next)
        publish()
    }

    private fun update(id: String, save: Boolean = true, block: (StoredRecord) -> StoredRecord) {
        val next = data.copy(records = data.records.map { if (it.id == id) block(it) else it })
        if (save) change(next) else {
            data = next
            publish()
        }
    }

    private fun key(server: String, profile: Long) = "$server|$profile"

    /** The server's and profile's records shown now. */
    private fun publish() {
        val here = viewer()
        if (here == null) {
            shown.value = DownloadsView()
            return
        }
        val profile = looking ?: here.profile
        val server = data.servers[here.server] ?: StoredServer()
        val now = maxOf(clock(), server.seen)
        val expiresAt = if (server.lastCheckIn > 0) DownloadRules.expiresAt(server.lastCheckIn, server.expiry) else null
        val entry = data.profiles[key(here.server, profile)]
        val pinNeeded = entry?.verifier != null && key(here.server, profile) !in unlocked
        val rows = if (pinNeeded) emptyList() else data.records
            .filter { it.server == here.server && it.profile == profile }
            .sortedWith(compareBy<StoredRecord> { it.kind }.thenBy { it.addedAt })
            .map(::row)
        val (free, _) = space()
        shown.value = DownloadsView(
            rows = rows, caps = server.caps,
            daysLeft = expiresAt?.let { DownloadRules.daysLeft(it, now) },
            locked = DownloadRules.locked(expiresAt, now),
            pinNeeded = pinNeeded, profile = profile, serverName = server.name.ifEmpty { here.serverName },
            free = free, used = rows.sumOf { it.done }, broken = broken,
        )
    }

    private fun row(record: StoredRecord) = DownloadRow(
        record.id, record.kind, record.key, record.title, record.subtitle, record.status, record.problem,
        size = record.files.sumOf { it.size },
        done = record.files.sumOf { it.done },
        files = record.files.map { DownloadedItem(it.item, it.title, it.complete, it.positionMs) },
    )

    override suspend fun refresh() = locked {
        looking = null
        val here = viewer()
        val server = here?.let { data.servers[it.server] }
        // The latest time seen is kept, so that setting the clock back gains nothing.
        if (server != null && clock() - server.seen > SEEN_STEP) {
            change(data.copy(servers = data.servers + (here.server to server.copy(seen = clock()))))
        } else publish()
    }

    // ---- Check-in --------------------------------------------------------------------------------

    override suspend fun checkIn(client: StreamflixClient) {
        val here = viewer() ?: return
        this.client = client
        val policy = try {
            client.offlinePolicy()
        } catch (e: ApiException) {
            // Refused: this device is not paired any more. Unreachable and anything else: nothing changes.
            if (e.status == 401 && client.isDevice) forget(here.server)
            throw e
        }
        locked {
            val gone = data.records.filter { record ->
                record.server == here.server && record.profile != 0L && policy.profiles.isNotEmpty() &&
                    (policy.profiles[record.profile] == null || (record.profileCreated != 0L && policy.profiles[record.profile] != record.profileCreated))
            }
            remove(gone.map { it.id }.toSet())
            val now = clock()
            change(
                data.copy(
                    records = data.records.map { if (it.server == here.server && it.profileCreated == 0L) it.copy(profileCreated = policy.profiles[it.profile] ?: 0) else it },
                    // A check-in starts the time again, and sets right a clock that had been ahead.
                    servers = data.servers + (here.server to StoredServer(policy.caps, policy.expiry, now, now, here.serverName)),
                ),
            )
        }
        kick()
    }

    // ---- The check before a download -------------------------------------------------------------

    override suspend fun plan(client: StreamflixClient, request: DownloadRequest): DownloadPlan {
        val here = viewer() ?: return DownloadPlan.Unavailable("client.error.unreachable")
        if (request.items.isEmpty()) return DownloadPlan.Unavailable("item.error.notFound")
        return try {
            checkIn(client)
            val sizes = client.offlineFiles(request.items.map { it.item.id }).associateBy { it.id }
            locked {
                if (broken) return@locked DownloadPlan.Unavailable("client.error.unreachable")
                val mine = data.records.filter { it.server == here.server && it.profile == here.profile }
                val existing = mine.firstOrNull { it.key == request.key && it.kind == request.kind }
                val have = existing?.files.orEmpty().map { it.item.id }.toSet()
                val wanted = request.items.filter { it.item.id !in have }
                if (wanted.isEmpty()) return@locked DownloadPlan.AlreadyThere
                val caps = data.servers[here.server]?.caps ?: return@locked DownloadPlan.Unavailable("client.error.unreachable")
                val used = mine.count { it.kind == request.kind }
                // More episodes of a season already there are not another season.
                if (existing == null && used >= caps.of(request.kind)) return@locked DownloadPlan.CapReached(caps.of(request.kind), used)
                val planned = wanted.map { want ->
                    val size = sizes[want.item.id] ?: return@locked DownloadPlan.Unavailable("item.error.notFound")
                    PlannedFile(want, size.size, size.version, size.container)
                }
                val bytes = planned.sumOf { DownloadRules.encryptedSize(it.size) }
                val queued = remaining()
                val (free, total) = space()
                if (!DownloadRules.fits(bytes + queued, free, total)) DownloadPlan.NoSpace(bytes, free, DownloadRules.floor(total), queued)
                else DownloadPlan.Ready(request, planned, bytes, free, DownloadRules.floor(total))
            }
        } catch (e: ApiException) {
            DownloadPlan.Unavailable(e.code)
        }
    }

    /** What the downloads not yet finished will still take. */
    private fun remaining(): Long = data.records.sumOf { record ->
        record.files.filterNot { it.complete }.sumOf { DownloadRules.encryptedSize(it.size) - it.done }
    }

    override suspend fun start(client: StreamflixClient, plan: DownloadPlan.Ready) {
        val here = viewer() ?: return
        this.client = client
        val id = locked {
            if (broken) return@locked null
            val request = plan.request
            val files = plan.files.map { planned ->
                val (_, wrapped) = store.newKey()
                StoredFile(
                    planned.wanted.item, planned.wanted.title, planned.size, planned.version, planned.container,
                    name = "${UUID.randomUUID()}.ksenc", key = Base64.getEncoder().encodeToString(wrapped),
                    artist = planned.wanted.artist, album = planned.wanted.album,
                )
            }
            val existing = data.records.firstOrNull { it.server == here.server && it.profile == here.profile && it.kind == request.kind && it.key == request.key }
            if (existing != null) {
                val added = files.filter { file -> existing.files.none { it.item.id == file.item.id } }
                update(existing.id) { it.copy(files = it.files + added, status = DownloadStatus.QUEUED, problem = null) }
                existing.id
            } else {
                val record = StoredRecord(
                    UUID.randomUUID().toString(), here.server, here.profile, kind = request.kind, key = request.key,
                    title = request.title, subtitle = request.subtitle, files = files, addedAt = clock(),
                )
                change(data.copy(records = data.records + record))
                record.id
            }
        } ?: return
        savePoster(client, id)
        kick()
    }

    /** A small encrypted picture, so that the list looks right without the server. */
    private suspend fun savePoster(client: StreamflixClient, id: String) {
        val record = locked { data.records.firstOrNull { it.id == id } } ?: return
        if (record.poster != null || record.kind == DownloadKind.DOCUMENTS) return
        val bytes = runCatching { client.image(record.files.first().item.id, ImageKind.POSTER, POSTER_WIDTH) }.getOrNull() ?: return
        locked {
            if (data.records.none { it.id == id }) return@locked
            val (key, wrapped) = store.newKey()
            val name = "${UUID.randomUUID()}.ksenc"
            Files.createDirectories(store.files)
            if (ChunkedAesGcm.encrypt(bytes.inputStream(), store.path(name), key) is FileResult.Success) {
                update(id) { it.copy(poster = StoredPoster(name, Base64.getEncoder().encodeToString(wrapped))) }
            }
        }
    }

    // ---- Downloading -----------------------------------------------------------------------------

    /** Starts the worker when something waits and none runs. */
    private suspend fun kick() = locked {
        if (worker?.isActive == true || client == null) return@locked
        worker = scope.launch {
            while (true) {
                val next = locked {
                    val here = viewer()
                    // Only the server and profile in use: their session is the one the requests carry.
                    data.records.firstOrNull { it.status == DownloadStatus.QUEUED && it.server == here?.server && it.profile == here.profile }
                        ?.also { record -> update(record.id) { it.copy(status = DownloadStatus.DOWNLOADING, problem = null) } }
                        ?.also { active = it.id }
                        .also { if (it == null) worker = null }
                } ?: return@launch
                try {
                    val problem = download(next.id)
                    locked {
                        update(next.id) {
                            when (problem) {
                                null -> if (it.files.all(StoredFile::complete)) it.copy(status = DownloadStatus.DONE) else it.copy(status = DownloadStatus.QUEUED)
                                DownloadProblem.OFFLINE, DownloadProblem.SPACE -> it.copy(status = DownloadStatus.PAUSED, problem = problem)
                                else -> it.copy(status = DownloadStatus.FAILED, problem = problem)
                            }
                        }
                    }
                } finally {
                    active = null
                }
            }
        }
    }

    /** Fetches the record's files that are not whole yet; null when all of them are. */
    private suspend fun download(id: String): DownloadProblem? {
        while (true) {
            val record = locked { data.records.firstOrNull { it.id == id } } ?: return null
            val file = record.files.firstOrNull { !it.complete } ?: return null
            val problem = try {
                fetch(id, file)
            } catch (e: IOException) {
                DownloadProblem.OFFLINE
            }
            if (problem != null) return problem
        }
    }

    private suspend fun fetch(id: String, file: StoredFile): DownloadProblem? {
        val client = client ?: return DownloadProblem.OFFLINE
        val (free, total) = space()
        if (!DownloadRules.fits(DownloadRules.encryptedSize(file.size) - file.done, free, total)) return DownloadProblem.SPACE
        val key = store.unwrap(file.key) ?: return DownloadProblem.BROKEN
        Files.createDirectories(store.files)
        val target = store.path(file.name)
        // Finished just before the app ended.
        if ((ChunkedAesGcm.inspectHeader(target) as? FileResult.Success)?.value?.plaintextSize == file.size && Files.exists(target)) {
            complete(id, file)
            return null
        }
        var writer = (EncryptedFileWriter.resume(target, key) as? FileResult.Success)?.value
        // Nothing to go on from, or a part as long as the file: start afresh.
        if (writer != null && writer.resumeOffset > 0 && writer.resumeOffset >= file.size) {
            writer.close()
            writer = null
        }
        fun fresh(): EncryptedFileWriter {
            EncryptedFileWriter.discard(target)
            return (EncryptedFileWriter.create(target, key) as? FileResult.Success)?.value ?: throw IOException("The file cannot be made")
        }
        var out = writer ?: fresh()
        try {
            val from = out.resumeOffset
            source.open(client.streamUrl(file.item.id), client.authHeaders, from).use { answer ->
                when (answer.status) {
                    200 -> if (from > 0) {
                        out.close()
                        out = fresh()
                    }
                    206 -> if (answer.contentRange?.startsWith("bytes $from-") != true || answer.contentRange.substringAfterLast('/') != file.size.toString()) {
                        out.close()
                        EncryptedFileWriter.discard(target)
                        return DownloadProblem.BROKEN
                    }
                    401, 403, 404 -> return DownloadProblem.REFUSED
                    else -> return DownloadProblem.OFFLINE
                }
                val buffer = ByteArray(ChunkedAesGcm.DEFAULT_CHUNK_SIZE)
                var since = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val read = answer.body.read(buffer)
                    if (read < 0) break
                    if (out.bytesWritten + read > file.size) {
                        out.close()
                        EncryptedFileWriter.discard(target)
                        return DownloadProblem.BROKEN
                    }
                    out.write(buffer, 0, read)
                    since += read
                    if (since >= FLUSH_EVERY) {
                        since = 0
                        out.flush()
                        val arrived = out.bytesWritten
                        val (left, all) = space()
                        locked { update(id, save = true) { r -> r.copy(files = r.files.map { if (it.name == file.name) it.copy(done = arrived) else it }) } }
                        if (left < DownloadRules.floor(all)) return DownloadProblem.SPACE
                    }
                }
            }
            // Cut short: what arrived stays and the next try goes on from it.
            if (out.bytesWritten < file.size) return DownloadProblem.OFFLINE
            val info = (out.finish() as? FileResult.Success)?.value
            if (info == null || info.plaintextSize != file.size) {
                store.delete(file.name)
                return DownloadProblem.BROKEN
            }
            complete(id, file)
            return null
        } catch (e: com.ks.utility.file.crypto.ChunkCryptoException) {
            EncryptedFileWriter.discard(target)
            return DownloadProblem.BROKEN
        } finally {
            runCatching { out.close() }
        }
    }

    private suspend fun complete(id: String, file: StoredFile) = locked {
        update(id) { r -> r.copy(files = r.files.map { if (it.name == file.name) it.copy(done = it.size, complete = true) else it }) }
    }

    /** Stops the running download and waits until it has let go of its file. */
    private suspend fun stopWorker() {
        val running = worker ?: return
        worker = null
        running.cancelAndJoin()
        // What it was fetching waits again (a pause or a delete says otherwise next).
        locked {
            if (data.records.any { it.status == DownloadStatus.DOWNLOADING }) {
                change(data.copy(records = data.records.map { if (it.status == DownloadStatus.DOWNLOADING) it.copy(status = DownloadStatus.QUEUED) else it }))
            }
        }
    }

    override suspend fun pause(id: String) {
        val wasActive = active == id
        if (wasActive) stopWorker()
        locked { update(id) { if (it.status == DownloadStatus.DONE) it else it.copy(status = DownloadStatus.PAUSED, problem = null) } }
        if (wasActive) kick()
    }

    override suspend fun resume(client: StreamflixClient, id: String) {
        this.client = client
        val record = locked { data.records.firstOrNull { it.id == id } } ?: return
        // A file changed on the server starts again; without an answer the parts are kept as they are.
        val now = runCatching { client.offlineFiles(record.files.filterNot { it.complete }.map { it.item.id }) }.getOrNull()?.associateBy { it.id }
        locked {
            update(id) { r ->
                r.copy(
                    status = DownloadStatus.QUEUED, problem = null,
                    files = r.files.map { file ->
                        val there = now?.get(file.item.id)
                        if (file.complete || there == null || (there.size == file.size && there.version == file.version)) file
                        else file.copy(size = there.size, version = there.version, done = 0).also { store.delete(file.name) }
                    },
                )
            }
        }
        kick()
    }

    // ---- Deleting --------------------------------------------------------------------------------

    private fun remove(ids: Set<String>) {
        if (ids.isEmpty()) return
        val going = data.records.filter { it.id in ids }
        change(data.copy(records = data.records - going.toSet()))
        names(going).forEach(store::delete)
    }

    private suspend fun removeWhere(match: (StoredRecord) -> Boolean) {
        val running = active?.let { id -> locked { data.records.firstOrNull { it.id == id }?.let(match) } } == true
        if (running) stopWorker()
        locked { remove(data.records.filter(match).map { it.id }.toSet()) }
        if (running) kick()
    }

    override suspend fun delete(id: String) = removeWhere { it.id == id }

    override suspend fun deleteAll(kind: DownloadKind) {
        if (locked { broken }) {
            locked {
                store.clear()
                broken = false
                change(StoredDownloads())
            }
            return
        }
        val here = viewer() ?: return
        val profile = looking ?: here.profile
        removeWhere { it.server == here.server && it.profile == profile && it.kind == kind }
    }

    /** [wipe] without waiting for it. */
    fun wipeSoon(server: String) {
        scope.launch { wipe(server) }
    }

    override suspend fun wipe(server: String) = forget(server)

    private suspend fun forget(server: String) {
        stopWorker()
        locked {
            if (broken) {
                store.clear()
                broken = false
                data = StoredDownloads()
            }
            remove(data.records.filter { it.server == server }.map { it.id }.toSet())
            val left = data.copy(servers = data.servers - server, profiles = data.profiles.filterKeys { !it.startsWith("$server|") })
            unlocked.removeAll { it.startsWith("$server|") }
            looking = null
            // Nothing left: no records file stays, and the app does not start this again.
            if (left.records.isEmpty() && left.servers.isEmpty()) {
                data = StoredDownloads()
                store.clear()
                publish()
            } else change(left)
        }
        kick()
    }

    // ---- Profiles --------------------------------------------------------------------------------

    override suspend fun profiles(): List<DownloadProfile> = locked {
        val here = viewer() ?: return@locked emptyList()
        data.records.filter { it.server == here.server }.map { it.profile }.plus(here.profile).distinct().map { id ->
            val entry = data.profiles[key(here.server, id)]
            DownloadProfile(id, entry?.name?.ifEmpty { null } ?: "#$id", entry?.verifier != null)
        }.sortedBy { it.name.lowercase() }
    }

    override suspend fun unlock(profile: Long, pin: String?): Boolean = locked {
        val here = viewer() ?: return@locked false
        looking = profile
        val at = key(here.server, profile)
        val entry = data.profiles[at]
        val ok = when {
            entry?.verifier == null || at in unlocked -> true
            pin == null || clock() < entry.notBefore -> false
            MessageDigest.isEqual(Base64.getDecoder().decode(entry.verifier), derive(pin, Base64.getDecoder().decode(entry.salt))) -> {
                unlocked += at
                change(data.copy(profiles = data.profiles + (at to entry.copy(failures = 0, notBefore = 0))))
                true
            }
            else -> {
                // A few tries at once, then a wait that keeps growing.
                val failures = entry.failures + 1
                val wait = if (failures < FREE_TRIES) 0L else 30_000L * (1L shl minOf(failures - FREE_TRIES, 10))
                change(data.copy(profiles = data.profiles + (at to entry.copy(failures = failures, notBefore = clock() + wait))))
                false
            }
        }
        publish()
        ok
    }

    override suspend fun profileChosen(profile: Long, name: String, pin: String?) = locked {
        val here = viewer() ?: return@locked
        val at = key(here.server, profile)
        looking = null
        unlocked += at
        val salt = pin?.let { ByteArray(16).also(SecureRandom()::nextBytes) }
        val entry = StoredProfile(name, salt?.let(Base64.getEncoder()::encodeToString), salt?.let { Base64.getEncoder().encodeToString(derive(pin, it)) })
        // Nothing is written before there is something to keep.
        if (data.records.isEmpty() && data.servers.isEmpty()) data = data.copy(profiles = data.profiles + (at to entry))
        else change(data.copy(profiles = data.profiles + (at to entry)))
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, PIN_ITERATIONS, 256)).encoded

    // ---- Playing and reading ---------------------------------------------------------------------

    /** The record shown now, if it may be used: its profile unlocked and the time not over. */
    private fun usable(id: String): StoredRecord? {
        publish()
        val view = shown.value
        if (view.locked || view.pinNeeded || view.rows.none { it.id == id }) return null
        return data.records.firstOrNull { it.id == id }
    }

    private fun media(record: StoredRecord, file: StoredFile): EncryptedMedia? {
        val key = store.unwrap(file.key) ?: return null
        val path = store.path(file.name)
        if (!Files.isRegularFile(path)) return null
        return EncryptedMedia("ksoffline://${record.id}/${file.item.id}") {
            (ChunkedAesGcm.openDecryptedChannel(path, key) as? FileResult.Success)?.value ?: throw IOException("The download cannot be read")
        }
    }

    private fun request(record: StoredRecord, file: StoredFile, startMs: Long): PlayRequest? {
        val media = media(record, file) ?: return null
        val queued = record.files.filter { it.complete }
        val songs = record.kind == DownloadKind.ALBUMS
        return PlayRequest(
            url = media.uri, headers = emptyMap(), title = file.title, startMs = startMs, item = file.item,
            episodes = if (songs || file.item.kind == ItemKind.EPISODE) queued.map { it.item } else emptyList(),
            songs = if (songs) queued.associate { it.item.id to SongInfo(it.artist, it.album) } else emptyMap(),
            offline = media,
        )
    }

    override suspend fun play(id: String, itemId: Long, startMs: Long?): PlayRequest? = locked {
        val record = usable(id) ?: return@locked null
        val file = record.files.firstOrNull { it.item.id == itemId && it.complete } ?: return@locked null
        request(record, file, startMs ?: file.positionMs)
    }

    override suspend fun playNext(itemId: Long, startMs: Long): PlayRequest? = locked {
        publish()
        val record = shown.value.rows.firstOrNull { row -> row.files.any { it.item.id == itemId && it.done } }?.let { usable(it.id) } ?: return@locked null
        request(record, record.files.first { it.item.id == itemId }, startMs)
    }

    override suspend fun document(id: String): ByteArray? = locked {
        val file = usable(id)?.files?.singleOrNull()?.takeIf { it.complete } ?: return@locked null
        val key = store.unwrap(file.key) ?: return@locked null
        (ChunkedAesGcm.decryptToBytes(store.path(file.name), key) as? FileResult.Success)?.value
    }

    override suspend fun poster(id: String): ByteArray? = locked {
        val poster = data.records.firstOrNull { it.id == id }?.poster ?: return@locked null
        val key = store.unwrap(poster.key) ?: return@locked null
        (ChunkedAesGcm.decryptToBytes(store.path(poster.name), key) as? FileResult.Success)?.value
    }

    override suspend fun progress(itemId: Long, positionMs: Long, durationMs: Long) = locked {
        val here = viewer() ?: return@locked
        val record = data.records.firstOrNull { r -> r.server == here.server && r.profile == (looking ?: here.profile) && r.files.any { it.item.id == itemId } }
            ?: return@locked
        // Watched to the end: it starts from the beginning next time.
        val position = if (durationMs > 0 && positionMs > durationMs - durationMs / 20) 0 else positionMs
        update(record.id) { r -> r.copy(files = r.files.map { if (it.item.id == itemId) it.copy(positionMs = position) else it }) }
    }

    /** For tests: waits until no download runs. */
    internal suspend fun idle() {
        while (worker?.isActive == true) kotlinx.coroutines.delay(10)
    }

    companion object {
        private const val FLUSH_EVERY = 4L shl 20
        private const val SEEN_STEP = 60_000L
        private const val POSTER_WIDTH = 240
        private const val PIN_ITERATIONS = 120_000
        private const val FREE_TRIES = 5

        fun defaultSpace(folder: Path): Pair<Long, Long> {
            var at: java.io.File? = folder.toFile()
            while (at != null && !at.exists()) at = at.parentFile
            return (at?.usableSpace ?: 0L) to (at?.totalSpace ?: 0L)
        }

        /** Whether this device has a records file: asked at start, without making anything. */
        fun exists(folder: Path): Boolean = Files.exists(folder.resolve("index.ksenc"))
    }
}
