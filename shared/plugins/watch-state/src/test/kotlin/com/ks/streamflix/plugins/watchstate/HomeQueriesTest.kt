package com.ks.streamflix.plugins.watchstate

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Credentials
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.Session
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.plugins.mediainfo.MediaInfoPlugin
import com.ks.streamflix.plugins.photos.PhotosPlugin
import com.ks.streamflix.plugins.songs.SongsPlugin
import com.ks.streamflix.server.Measurement
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.data.QueryTrace
import com.ks.streamflix.server.data.Store
import com.ks.streamflix.server.domain.ParsedName
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every Home and Library endpoint over an invented library (seeded, so the same each time):
 * films, series with seasons, photos and music, with duplicate titles and unavailable items.
 *
 * Always: a golden test at 500 items, each answer's bytes against `home-golden.txt`, which was made
 * with the queries of 1.14 (released clients read these answers). With `GRIHA_BENCH=1`: the same at
 * 5,000 items, with time, bytes, core-database queries and rows, and allocations.
 */
class HomeQueriesTest {
    @Test fun answersAreThoseOf114() {
        val prevTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val answers = Library(scale = 1).use { it.answers(repeats = 0) }
            val text = answers.joinToString("") { "${it.name} ${it.sha} ${it.bytes}\n" }
            val golden = javaClass.getResource("/home-golden.txt")
            if (golden == null || System.getenv("GRIHA_GOLDEN") == "write") {
                Files.createDirectories(Path.of("src/test/resources"))
                Files.writeString(Path.of("src/test/resources/home-golden.txt"), text)
            } else {
                assertEquals(golden.readText().replace("\r\n", "\n"), text)
            }
        } finally {
            TimeZone.setDefault(prevTz)
        }
    }

    @Test fun benchmark() {
        if (System.getenv("GRIHA_BENCH") != "1") return
        val answers = Library(scale = 10).use { it.answers(repeats = 40) }
        val table = StringBuilder("endpoint | median ms | p95 ms | bytes | queries | rows | alloc KB | sha\n")
        for (a in answers) {
            table.append("${a.name} | ${"%.2f".format(a.median)} | ${"%.2f".format(a.p95)} | ${a.bytes} | ${a.queries} | ${a.rows} | ${a.allocated / 1024} | ${a.sha.take(12)}\n")
        }
        Measurement.record("home-queries", table.toString())
    }

    private class Answer(val name: String, val sha: String, val bytes: Int, val queries: Long, val rows: Long, val median: Double, val p95: Double, val allocated: Long)

    private class Counter : QueryTrace {
        val queries = AtomicLong()
        val rows = AtomicLong()
        override fun query(sql: String) { queries.incrementAndGet() }
        override fun row() { rows.incrementAndGet() }
    }

    /** 500 items times [scale]: 24 % films, 40 % episodes, 24 % photos, 12 % songs. */
    private class Library(private val scale: Int) : AutoCloseable {
        private val counter = Counter()
        private val data = Files.createTempDirectory("sf-home-data")
        private val media = Files.createTempDirectory("sf-home-media").toRealPath()
        private val random = Random(1140)
        private var now = 1_700_000_000_000L
        private val server: TestServer
        private var viewer = ""
        private var movies = 0L
        private var shows = 0L
        private var photos = 0L
        private var songs = 0L
        private val words = listOf("River", "amber", "Night", "lantern", "Harbour", "quiet", "Monsoon", "letter", "Garden", "seventh", "Orbit", "paper", "Cedar", "winter")

        init {
            Store.open(data.resolve("streamflix.db")).use { store -> runBlocking { store.run { seed(this) } } }
            Store.trace = counter
            val none = Ffmpeg(null, null)
            server = TestServer(data, listOf(MediaInfoPlugin(none), SongsPlugin(none), PhotosPlugin(none), WatchStatePlugin { now++ }))
            Store.trace = null
            server.setupOwner()
            runBlocking { server.server.auth.addUser("viewer", "viewer-pass") }
            val signIn = server.send(ApiV1.LOGIN, "POST", ApiV1.json.encodeToString(Credentials("viewer", "viewer-pass")))
            viewer = ApiV1.json.decodeFromString<Session>(signIn.body()).token
            waitForIndexes()
            progress()
        }

        private fun words(count: Int) = (1..count).joinToString(" ") { words[random.nextInt(words.size)] }

        private fun file(folder: Path, name: String, stamp: Long): Path {
            val file = folder.resolve(name)
            Files.createDirectories(file.parent)
            Files.write(file, ByteArray(16))
            Files.setLastModifiedTime(file, FileTime.fromMillis(stamp))
            return file
        }

        private fun seed(store: Store) {
            fun library(name: String, kind: LibraryKind) = store.addLibrary(name, kind, listOf(media.resolve(name).also(Files::createDirectories).toString())).id
            movies = library("Films", LibraryKind.MOVIES)
            shows = library("Shows", LibraryKind.SHOWS)
            photos = library("Pictures", LibraryKind.PHOTOS)
            songs = library("Music", LibraryKind.SONGS)
            val cache = Files.createDirectories(data.resolve("plugins/media-info/items"))
            var id = 0L
            fun add(libraryId: Long, folder: String, path: String, name: ParsedName, streams: Boolean) {
                val stamp = 1_600_000_000_000L + id * 3_600_000L
                val file = file(media.resolve(folder), path, stamp)
                store.insertItem(libraryId, file.toString(), 16, stamp, name)
                id++
                if (id % 97 == 0L) store.setAvailable(id, false)
                store.setFingerprint(id, "%064x".format(id))
                if (streams) Files.writeString(cache.resolve("$id.json"), mediaInfo(id, stamp))
            }
            store.transaction {
                repeat(120 * scale) { i ->
                    // Every tenth film has a twin: the same name and year, so the order of equals shows.
                    val title = if (i % 10 == 1) "Twin ${words[(i / 10) % words.size]}" else "${words(2)} $i"
                    val shown = if (i % 20 == 11) title.lowercase() else title
                    add(movies, "Films", "f$i/$shown.mkv", ParsedName(ItemKind.MOVIE, shown, year = 1960 + i % 7), true)
                }
                repeat(200 * scale) { i ->
                    val series = "Series ${words[(i / 50) % words.size]} ${i / 50}"
                    val season = 1 + (i % 50) / 10
                    val episode = 1 + i % 10
                    add(shows, "Shows", "$series/S$season/e$i.mkv", ParsedName(ItemKind.EPISODE, words(3), series = series, season = season, episode = episode), true)
                }
                repeat(120 * scale) { i ->
                    add(photos, "Pictures", "trip ${i / 80}/IMG_$i.jpg", ParsedName(ItemKind.PHOTO, "IMG_$i"), false)
                }
                repeat(60 * scale) { i ->
                    val title = "${words(2)} $i"
                    add(songs, "Music", "Artist ${i / 60}/Album ${i / 12}/${1 + i % 12} $title.mp3", ParsedName(ItemKind.SONG, title), false)
                }
            }
        }

        /** What media-info keeps for a film with three sound tracks and six subtitle tracks. */
        private fun mediaInfo(id: Long, stamp: Long): String {
            val audio = (1..3).joinToString(",") { """{"index":$it,"codec":"eac3","channels":6,"language":"und","title":"Track $it, surround sound"}""" }
            val subtitles = (4..9).joinToString(",") { """{"index":$it,"codec":"subrip","language":"und","title":"Subtitles $it for the hard of hearing"}""" }
            return """{"size":16,"modified":$stamp,"info":{"itemId":$id,"durationMs":${3_000_000 + id},"container":"matroska","bitrate":8000000,"video":{"codec":"hevc","width":3840,"height":2160,"frameRate":23.976,"hdr":true},"audio":[$audio],"subtitles":[$subtitles]},"format":2}"""
        }

        private fun get(path: String, token: String? = server.token) =
            server.bytes(path, if (token == server.token) emptyMap() else mapOf("Authorization" to "Bearer $token"))

        private fun waitForIndexes() {
            val end = System.currentTimeMillis() + 300_000
            val expected = listOf(
                "/api/v1/plugins/photos/months?library=$photos" to Regex("\"count\":(\\d+)") to 120 * scale - available(photos),
                "/api/v1/plugins/songs/folders?library=$songs" to Regex("\"count\":(\\d+)") to 60 * scale - available(songs),
            )
            for ((ask, count) in expected) {
                val (path, field) = ask
                while (true) {
                    val body = String(get(path).body())
                    if (field.findAll(body).sumOf { it.groupValues[1].toInt() } == count) break
                    check(System.currentTimeMillis() < end) { "not indexed: $path ${body.take(300)}" }
                    Thread.sleep(200)
                }
            }
        }

        /** How many of the library's items were made unavailable (every 97th of all). */
        private fun available(library: Long): Int {
            val first = when (library) { photos -> 320 * scale; else -> 440 * scale }
            val size = when (library) { photos -> 120 * scale; else -> 60 * scale }
            return (first + 1..first + size).count { it % 97 == 0 }
        }

        private fun progress() {
            fun put(token: String?, id: Int, position: Long) {
                val r = server.send(
                    "/api/v1/plugins/watch-state/items/$id", "PUT", """{"positionMs":$position,"durationMs":1000000}""",
                    if (token == server.token) emptyMap() else mapOf("Authorization" to "Bearer $token"),
                )
                check(r.statusCode() == 200) { "progress $id: ${r.statusCode()}" }
            }
            for (token in listOf(server.token, viewer)) {
                // Films half seen, then episodes finished (so "next episode" has work) and half seen.
                for (i in 1..(10 * scale)) put(token, i * 3, 400_000)
                for (i in 1..(20 * scale)) put(token, 120 * scale + i * 7, 990_000)
                for (i in 1..(5 * scale)) put(token, 120 * scale + i * 31, 300_000)
            }
        }

        fun answers(repeats: Int): List<Answer> {
            val base = "/api/v1"
            val all = "include=photos&include=songs&include=musicVideos&include=documents"
            val endpoints = listOf(
                "libraries" to "$base/libraries?$all",
                "items films" to "$base/items?library=$movies",
                "items shows" to "$base/items?library=$shows",
                "items photos" to "$base/items?library=$photos",
                "items songs" to "$base/items?library=$songs",
                "item" to "$base/items/5",
                "continue" to "$base/plugins/watch-state/continue",
                "progress shows" to "$base/plugins/watch-state/progress?library=$shows",
                "photo timeline" to "$base/plugins/photos/timeline?library=$photos",
                "photo months" to "$base/plugins/photos/months?library=$photos",
                "photo folders" to "$base/plugins/photos/folders?library=$photos",
                "song albums" to "$base/plugins/songs/albums?library=$songs",
                "song artists" to "$base/plugins/songs/artists?library=$songs",
                "song list" to "$base/plugins/songs/songs?library=$songs",
                "song folders" to "$base/plugins/songs/folders?library=$songs",
            )
            return listOf("owner" to server.token, "viewer" to viewer).flatMap { (who, token) ->
                endpoints.map { (name, path) -> measure("$who: $name", path, token, repeats) }
            }
        }

        private fun measure(name: String, path: String, token: String?, repeats: Int): Answer {
            repeat(if (repeats == 0) 0 else 5) { get(path, token) }
            val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
            fun allocated() = threads.getThreadAllocatedBytes(threads.allThreadIds).filter { it > 0 }.sum()
            counter.queries.set(0)
            counter.rows.set(0)
            val before = allocated()
            val response = get(path, token)
            val used = allocated() - before
            val queries = counter.queries.get()
            val rows = counter.rows.get()
            check(response.statusCode() == 200) { "$name: ${response.statusCode()}" }
            val times = (0 until repeats).map {
                val start = System.nanoTime()
                get(path, token)
                (System.nanoTime() - start) / 1e6
            }.sorted()
            // The temporary folder's name differs from run to run (and Windows JSON escapes backslashes).
            val mediaRaw = media.toString()
            val mediaJson = mediaRaw.replace("\\", "\\\\")
            var rawBody = String(response.body())
                .replace(mediaJson + "\\\\", "<media>/")
                .replace(mediaJson, "<media>")
                .replace(mediaRaw, "<media>")
            if (name.endsWith("libraries")) {
                rawBody = rawBody.replace(Regex(""""<media>[^"]*"""")) { m -> m.value.replace("\\\\", "/") }
            }
            // Folder-based song album IDs hash the absolute temp media path, so mask only the album ID hash.
            val body = if (name.endsWith("song albums")) {
                rawBody.replace(Regex(""""id":"[0-9a-f]{24}""""), """"id":"<album-id>"""")
            } else {
                rawBody
            }
            val sha = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") { "%02x".format(it) }
            fun at(share: Double) = if (times.isEmpty()) 0.0 else times[((times.size - 1) * share).toInt()]
            return Answer(name, sha, body.toByteArray().size, queries, rows, at(0.5), at(0.95), used)
        }

        override fun close() {
            server.close()
            media.toFile().deleteRecursively()
            data.toFile().deleteRecursively()
        }
    }
}
