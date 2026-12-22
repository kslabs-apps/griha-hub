package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.Item
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.UrlConnectionTransport
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.plugins.offline.OfflinePlugin
import com.ks.streamflix.server.TestServer
import com.ks.utility.file.crypto.ChunkedAesGcm
import com.ks.utility.file.crypto.MasterKeyWrapper
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The download manager against a real server, over a paired device's credential. */
class DownloadManagerTest {
    private val gib = 1L shl 30
    private var now = System.currentTimeMillis()
    private var free = 100 * gib
    private val folder: Path = Files.createTempDirectory("sf-downloads")
    private val wrapper = MasterKeyWrapper(ChunkedAesGcm.generateKey())
    private var viewer: DownloadViewer? = null

    /** Fails after this many bytes of a body, once; and remembers where each request started. */
    private var cutAfter: Int? = null
    private val starts = mutableListOf<Long>()
    private val http = HttpDownloadSource()
    private val source = DownloadSource { url, headers, from ->
        starts += from
        val answer = http.open(url, headers, from)
        val cut = cutAfter ?: return@DownloadSource answer
        cutAfter = null
        var left = cut
        val body = object : InputStream() {
            override fun read(): Int = error("not used")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) throw IOException("cut")
                return answer.body.read(b, off, minOf(len, left)).also { left -= it }
            }
        }
        DownloadStream(answer.status, answer.contentRange, body) { answer.close() }
    }

    private fun manager() = DownloadManager(folder, { wrapper }, source, { viewer }, { now }, { free to 100 * gib })

    private lateinit var server: TestServer
    private lateinit var client: StreamflixClient
    private var deviceId = 0L

    private fun content(i: Int) = ByteArray(300_000) { ((it * 31 + i) % 251).toByte() }.also { "PLAINTEXT-MARKER-$i".encodeToByteArray().copyInto(it) }

    /** A server with [films] movies, and a paired device of its owner. */
    private fun start(films: Int = 2): List<Item> {
        server = TestServer(plugins = listOf(OfflinePlugin()))
        server.setupOwner()
        val media = Files.createTempDirectory("films")
        repeat(films) { Files.write(media.resolve("Secret Title $it (2001).mp4"), content(it)) }
        val library = runBlocking { server.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { server.server.libraries.scan(it.id) } }
        val (id, credential) = runBlocking { server.server.auth.addDevice(server.server.auth.users().first().id, "Phone") }
        deviceId = id
        client = StreamflixClient(UrlConnectionTransport(), server.base, credential)
        viewer = DownloadViewer("server-a", "Home server", 0)
        return runBlocking { client.items(library.id) }.sortedBy { it.title }
    }

    private var stopped = false

    private fun stopServer() {
        if (!::server.isInitialized || stopped) return
        stopped = true
        server.close()
    }

    @AfterTest fun close() = stopServer()

    private fun movie(item: Item) = DownloadRequest(DownloadKind.MOVIES, "item:${item.id}", item.title, items = listOf(WantedItem(item)))

    private suspend fun DownloadManager.download(item: Item): String {
        val plan = assertIs<DownloadPlan.Ready>(plan(client, movie(item)))
        start(client, plan)
        idle()
        refresh()
        return view.value.rows.first { it.key == "item:${item.id}" }.id
    }

    private fun bytesOf(media: OfflineMedia, from: Long = 0): ByteArray = (media as EncryptedMedia).open().use { channel ->
        channel.position(from)
        val buffer = ByteBuffer.allocate((channel.size() - from).toInt())
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) break
        buffer.array()
    }

    private fun onDisk() = Files.walk(folder).use { paths -> paths.filter(Files::isRegularFile).map { Files.readAllBytes(it) }.toList() }

    private fun ByteArray.holds(text: String) = String(this, Charsets.ISO_8859_1).contains(text)

    @Test fun aDownloadIsEncryptedAndReadsBackWholeAndNothingOnDiskIsPlain() = runBlocking {
        val items = start(1)
        val downloads = manager()
        val id = downloads.download(items[0])
        val row = downloads.view.value.rows.single()
        assertEquals(DownloadStatus.DONE, row.status)
        assertEquals(300_000, row.size)
        val request = assertNotNull(downloads.play(id, items[0].id))
        assertTrue(request.headers.isEmpty() && request.serverPins.isEmpty())
        assertContentEquals(content(0), bytesOf(request.offline!!))
        assertContentEquals(content(0).copyOfRange(123_456, 300_000), bytesOf(request.offline!!, 123_456))
        val files = onDisk()
        assertTrue(files.size >= 3)
        assertTrue(files.none { it.holds("PLAINTEXT-MARKER") || it.holds("Secret Title") })
        // Another process of the same device opens them without the server.
        stopServer()
        val later = manager()
        later.refresh()
        assertContentEquals(content(0), bytesOf(later.play(id, items[0].id)!!.offline!!))
    }

    @Test fun aCutDownloadGoesOnFromTheBytesItHas() = runBlocking {
        val items = start(1)
        val downloads = manager()
        cutAfter = 200_000
        val id = downloads.download(items[0])
        val paused = downloads.view.value.rows.single()
        assertEquals(DownloadStatus.PAUSED, paused.status)
        assertEquals(DownloadProblem.OFFLINE, paused.problem)
        assertNull(downloads.play(id, items[0].id))
        downloads.resume(client, id)
        downloads.idle()
        assertEquals(DownloadStatus.DONE, downloads.view.value.rows.single().status)
        assertEquals(listOf(0L, 3L * ChunkedAesGcm.DEFAULT_CHUNK_SIZE), starts)
        assertContentEquals(content(0), bytesOf(downloads.play(id, items[0].id)!!.offline!!))
    }

    @Test fun theCapCountsDownloadsOfAKindAndDeletingFreesOne() = runBlocking {
        val items = start(6)
        val downloads = manager()
        val ids = items.take(5).map { downloads.download(it) }
        assertEquals(DownloadPlan.CapReached(5, 5), downloads.plan(client, movie(items[5])))
        assertEquals(DownloadPlan.AlreadyThere, downloads.plan(client, movie(items[0])))
        downloads.delete(ids[0])
        assertIs<DownloadPlan.Ready>(downloads.plan(client, movie(items[5])))
        assertEquals(4, downloads.view.value.rows.size)
        // Four films' files are left (and nothing else in the folder of files).
        assertEquals(4, Files.list(folder.resolve("files")).use { it.count() })
        downloads.deleteAll(DownloadKind.MOVIES)
        assertTrue(downloads.view.value.rows.isEmpty())
        assertEquals(0, Files.list(folder.resolve("files")).use { it.count() })
    }

    @Test fun aDownloadThatWouldPassTheFreeSpaceFloorIsRefusedWithExactNumbers() = runBlocking {
        val items = start(1)
        // 100 GiB of storage: 10 GiB stays free.
        free = 10 * gib + 100_000
        val plan = assertIs<DownloadPlan.NoSpace>(manager().plan(client, movie(items[0])))
        assertEquals(DownloadRules.encryptedSize(300_000), plan.bytes)
        assertEquals(free, plan.free)
        assertEquals(10 * gib, plan.floor)
        free = 10 * gib + plan.bytes
        assertIs<DownloadPlan.Ready>(manager().plan(client, movie(items[0])))
        Unit
    }

    @Test fun pastTheExpiryTheyAreLockedAndACheckInStartsTheTimeAgain() = runBlocking {
        val items = start(1)
        val downloads = manager()
        val id = downloads.download(items[0])
        assertEquals(30, downloads.view.value.daysLeft)
        now += 31L * 24 * 60 * 60 * 1000
        downloads.refresh()
        assertTrue(downloads.view.value.locked)
        assertNull(downloads.play(id, items[0].id))
        // Setting the clock back gains nothing.
        now -= 31L * 24 * 60 * 60 * 1000
        downloads.refresh()
        assertTrue(downloads.view.value.locked)
        downloads.checkIn(client)
        downloads.refresh()
        assertFalse(downloads.view.value.locked)
        assertNotNull(downloads.play(id, items[0].id))
        Unit
    }

    @Test fun anUnpairedDeviceLosesEverythingAtItsNextCheckIn() = runBlocking {
        val items = start(1)
        val downloads = manager()
        downloads.download(items[0])
        assertTrue(DownloadManager.exists(folder))
        server.server.auth.revokeDevice(deviceId)
        val refused = runCatching { downloads.checkIn(client) }.exceptionOrNull()
        assertEquals(401, assertIs<ApiException>(refused).status)
        downloads.refresh()
        assertTrue(downloads.view.value.rows.isEmpty())
        assertFalse(DownloadManager.exists(folder))
        assertTrue(onDisk().none { it.size > 1000 })
    }

    @Test fun anUnreachableServerTakesNothingAway() = runBlocking {
        val items = start(1)
        val downloads = manager()
        val id = downloads.download(items[0])
        stopServer()
        assertTrue(runCatching { downloads.checkIn(client) }.isFailure)
        downloads.refresh()
        assertNotNull(downloads.play(id, items[0].id))
        Unit
    }

    @Test fun aProfilesPinIsAskedForWithoutTheServer() = runBlocking {
        val items = start(1)
        val first = manager()
        viewer = DownloadViewer("server-a", "Home server", 7)
        first.profileChosen(7, "Asha", "2468")
        val id = first.download(items[0])
        assertTrue(onDisk().none { it.holds("2468") || it.holds("Asha") })
        val later = manager()
        later.refresh()
        assertTrue(later.view.value.pinNeeded)
        assertTrue(later.view.value.rows.isEmpty())
        assertNull(later.play(id, items[0].id))
        assertFalse(later.unlock(7, "1111"))
        assertTrue(later.unlock(7, "2468"))
        assertEquals(1, later.view.value.rows.size)
        // Another profile sees none of them.
        viewer = DownloadViewer("server-a", "Home server", 8)
        later.refresh()
        assertTrue(later.view.value.rows.isEmpty())
        assertNull(later.play(id, items[0].id))
        Unit
    }

    @Test fun removingAServerWipesOnlyItsDownloads() = runBlocking {
        val items = start(2)
        val downloads = manager()
        downloads.download(items[0])
        viewer = DownloadViewer("server-b", "Other", 0)
        downloads.download(items[1])
        downloads.wipe("server-a")
        downloads.refresh()
        assertEquals(1, downloads.view.value.rows.size)
        viewer = DownloadViewer("server-a", "Home server", 0)
        downloads.refresh()
        assertTrue(downloads.view.value.rows.isEmpty())
    }
}
