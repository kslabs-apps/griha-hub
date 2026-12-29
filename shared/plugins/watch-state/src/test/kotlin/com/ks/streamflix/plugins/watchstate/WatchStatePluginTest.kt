package com.ks.streamflix.plugins.watchstate

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ContinueList
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.ProgressList
import com.ks.streamflix.api.ProgressUpdate
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.api.WatchStateApi
import com.ks.streamflix.api.WatchedUpdate
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchStatePluginTest {
    private inline fun <reified T> String.decode(): T = ApiV1.json.decodeFromString(this)

    // issue: SF-001
    @Test fun aRemovedUsersHistoryDoesNotPassToTheNextOne() {
        val data = Files.createTempDirectory("sf-data")
        val media = mediaFolder("A (2001).mp4" to 10)
        TestServer(data, listOf(WatchStatePlugin())).use { s ->
            s.setupOwner()
            val library = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()) }.id
            s.send(ApiV1.libraryScan(library), "POST")
            val item = s.send("${ApiV1.ITEMS}?library=$library").body().decode<ItemList>().items.single()
            val owner = s.token
            fun signIn(name: String) = runBlocking { s.server.auth.signIn(name, "secret-pass", "t").first }
            val first = runBlocking { s.server.auth.addUser("first", "secret-pass") }
            s.token = signIn("first")
            assertEquals(200, s.send(WatchStateApi.item(item.id), "PUT", ApiV1.json.encodeToString(ProgressUpdate(30_000, 100_000))).statusCode())
            runBlocking { s.server.auth.removeUser(first.id) }
            val second = runBlocking { s.server.auth.addUser("second", "secret-pass") }
            assertEquals(first.id, second.id, "the ID is used again")
            s.token = signIn("second")
            assertEquals(emptyList(), s.send(WatchStateApi.CONTINUE).body().decode<ContinueList>().items)
            s.token = owner
        }
    }

    @Test fun progressContinueWatchedAndRestart() {
        val data = Files.createTempDirectory("sf-data")
        val media = mediaFolder("A (2001).mp4" to 10, "B (2002).mp4" to 10)
        var library = 0L
        TestServer(data, listOf(WatchStatePlugin())).use { s ->
            s.setupOwner()
            library = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()) }.id
            s.send(ApiV1.libraryScan(library), "POST")
            val (a, b) = s.send("${ApiV1.ITEMS}?library=$library").body().decode<ItemList>().items

            val p = s.send(WatchStateApi.item(a.id), "PUT", ApiV1.json.encodeToString(ProgressUpdate(30_000, 100_000)))
            assertEquals(200, p.statusCode(), p.body())
            assertEquals(30_000, p.body().decode<WatchProgress>().positionMs)
            val done = s.send(WatchStateApi.item(b.id), "PUT", ApiV1.json.encodeToString(ProgressUpdate(95_000, 100_000))).body().decode<WatchProgress>()
            assertTrue(done.watched, "90% counts as watched")
            assertEquals(0, done.positionMs)

            assertEquals(listOf(a.id), s.send(WatchStateApi.CONTINUE).body().decode<ContinueList>().items.map { it.item.id })
            assertEquals(2, s.send(WatchStateApi.progress(library)).body().decode<ProgressList>().progress.size)
            assertEquals(404, s.send(WatchStateApi.item(9_999), "PUT", ApiV1.json.encodeToString(ProgressUpdate(1, 2))).statusCode())
            assertEquals(false, s.send(WatchStateApi.watched(b.id), "POST", ApiV1.json.encodeToString(WatchedUpdate(false))).body().decode<WatchProgress>().watched)
        }
        TestServer(data, listOf(WatchStatePlugin())).use { s ->
            s.token = runBlocking { s.server.auth.signIn("owner", "secret-pass", "t").first }
            assertEquals(1, s.send(WatchStateApi.CONTINUE).body().decode<ContinueList>().items.size, "progress survives a restart")
            s.token = null
            assertEquals(401, s.send(WatchStateApi.CONTINUE).statusCode())
        }
    }

    @Test fun nextEpisodeAppearsInContinueWatchingWithSeasonZeroAndInProgressGuards() {
        var now = 1_000L
        val data = Files.createTempDirectory("sf-nextup")
        val media = mediaFolder(
            "Harbor Show/Season 00/Harbor Show S00E01.mp4" to 10,
            "Harbor Show/Season 01/Harbor Show S01E01.mp4" to 10,
            "Harbor Show/Season 01/Harbor Show S01E02.mp4" to 10,
            "Harbor Show/Season 01/Harbor Show S01E03.mp4" to 10,
            "Solo Show/Season 01/Solo Show S01E01.mp4" to 10,
            "Twin Show/Season 01/Twin Show S01E01.mp4" to 10,
            "Twin Show/Season 01/Twin Show S01E02.mp4" to 10,
        )
        TestServer(data, listOf(WatchStatePlugin(clock = { now }))).use { s ->
            s.setupOwner()
            val lib = runBlocking { s.server.ensureLibrary("Series", LibraryKind.SHOWS, media.toString()) }.id
            s.send(ApiV1.libraryScan(lib), "POST")
            val items = s.send("${ApiV1.ITEMS}?library=$lib").body().decode<ItemList>().items
            fun ep(series: String, season: Int, episode: Int) =
                items.single { it.series == series && it.season == season && it.episode == episode }
            fun markWatched(id: Long) =
                assertEquals(200, s.send(WatchStateApi.watched(id), "POST", ApiV1.json.encodeToString(WatchedUpdate(true))).statusCode())
            fun setProgress(id: Long, pos: Long, dur: Long) =
                assertEquals(200, s.send(WatchStateApi.item(id), "PUT", ApiV1.json.encodeToString(ProgressUpdate(pos, dur))).statusCode())
            fun cont() = s.send(WatchStateApi.CONTINUE).body().decode<ContinueList>().items

            val h0 = ep("Harbor Show", 0, 1)
            val h1 = ep("Harbor Show", 1, 1)
            val h2 = ep("Harbor Show", 1, 2)
            val h3 = ep("Harbor Show", 1, 3)
            val solo1 = ep("Solo Show", 1, 1)
            val twin1 = ep("Twin Show", 1, 1)
            val twin2 = ep("Twin Show", 1, 2)

            // 1. Watching S00E01 alone never promotes or follows into Continue watching.
            now = 1_100L
            markWatched(h0.id)
            assertEquals(emptyList(), cont())

            // 2. Finishing Harbor S01E01 promotes S01E02 (positionMs = 0, watched = false) sorted by watch time.
            now = 2_000L
            markWatched(h1.id)
            val afterH1 = cont()
            assertEquals(listOf(h2.id), afterH1.map { it.item.id })
            assertEquals(0L, afterH1.single().progress.positionMs)
            assertEquals(false, afterH1.single().progress.watched)
            assertEquals(2_000L, afterH1.single().progress.updatedAt)

            // 3. Finishing the last episode of Solo Show emits nothing for Solo Show;
            //    watching Twin S01E01 puts Twin S01E02 ahead of Harbor S01E02 by watch time.
            now = 2_500L
            markWatched(solo1.id)
            now = 3_000L
            markWatched(twin1.id)
            assertEquals(listOf(twin2.id, h2.id), cont().map { it.item.id })

            // 4. If another episode of the same series is already in progress, that in-progress episode stays (no duplicate Next Up card).
            now = 4_000L
            setProgress(h3.id, 30_000, 100_000)
            val withActive = cont()
            assertEquals(listOf(h3.id, twin2.id), withActive.map { it.item.id })
            assertEquals(30_000L, withActive.first().progress.positionMs)
        }
    }
}
