package com.ks.streamflix.plugins.tmdb

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DetailsApi
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.TmdbApi
import com.ks.streamflix.api.TmdbSettings
import com.ks.streamflix.api.TmdbSettingsUpdate
import com.ks.streamflix.secrets.FakeStore
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.io.path.readText

class TmdbPluginTest {
    private inline fun <reified T> String.decode(): T = ApiV1.json.decodeFromString(this)

    @Test fun theApiKeyIsAlsoKeptInTheSecureStore() {
        val data = Files.createTempDirectory("sf-tmdb")
        val file = data.resolve("plugins/tmdb/settings.json")
        val store = FakeStore()
        fun <T> server(secure: Boolean, block: (TestServer) -> T) =
            TestServer(data, listOf(TmdbPlugin()), secureStore = store.takeIf { secure }).use(block)
        fun TestServer.settings(update: TmdbSettingsUpdate? = null) = if (update == null) send(TmdbApi.SETTINGS).body().decode<TmdbSettings>()
        else send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(update)).body().decode<TmdbSettings>()
        val session = server(false) { it.setupOwner(); it.settings(TmdbSettingsUpdate(true, "test-key-123")); it.token }
        fun <T> signedIn(secure: Boolean, block: TestServer.() -> T) = server(secure) { it.token = session; it.block() }

        // The first start with the store moves the key: it leaves the settings file.
        assertTrue(signedIn(true) { settings().hasKey })
        assertFalse("test-key-123" in file.readText())
        assertTrue(store.entries.values.any { it.decodeToString() == "test-key-123" })
        // A change without a new key keeps the stored one.
        assertTrue(signedIn(true) { settings(TmdbSettingsUpdate(false)).hasKey })
        assertTrue(signedIn(true) { settings().hasKey })
        assertFalse("test-key-123" in file.readText())
    }

    private fun show(id: Int, language: String, name: String = "Love") =
        ApiV1.json.parseToJsonElement("""{"id":$id,"name":"$name","original_language":"$language","overview":"$language"}""").jsonObject

    private fun picked(vararg results: JsonObject, spoken: List<String>) = pickShow(results.toList(), "Love", spoken)?.get("overview").toString().trim('"')

    // issue: SF-011
    @Test fun aSeriesOfTheSameNameIsChosenByTheFilesLanguage() {
        val turkish = show(1, "tr"); val english = show(2, "en"); val hindi = show(3, "hi"); val tamil = show(4, "ta")
        // The language that is no usual dub wins over the dub on the same file.
        assertEquals("ta", picked(turkish, english, hindi, tamil, spoken = listOf("hi", "ta")))
        assertEquals("en", picked(turkish, english, spoken = listOf("en")))
        // Not sure: nothing rather than another series' pictures.
        assertEquals("null", picked(turkish, spoken = listOf("hi", "ta")))
        assertEquals("null", picked(turkish, english, spoken = listOf("hi")))
        // The only series of that name, dubbed.
        assertEquals("ko", picked(show(5, "ko"), spoken = listOf("hi")))
        // Nothing to judge with: TMDB's first, as before.
        assertEquals("tr", picked(turkish, tamil, spoken = emptyList()))
        // An exact name before a longer one.
        assertEquals("en", picked(show(6, "tr", "Love Is in the Air"), english, spoken = emptyList()))
    }

    @Test fun theFoldersYearChoosesBetweenSeriesOfOneName() {
        fun dated(id: Int, language: String, date: String) =
            ApiV1.json.parseToJsonElement("""{"id":$id,"name":"Love","original_language":"$language","first_air_date":"$date"}""").jsonObject
        val old = dated(1, "tr", "2011-01-01"); val new = dated(2, "ko", "2020-05-01")
        fun id(show: JsonObject?) = show?.get("id").toString()
        // The year decides, even for a dubbed file.
        assertEquals("2", id(pickShow(listOf(old, new), "Love", listOf("hi"), 2020)))
        assertEquals("1", id(pickShow(listOf(old, new), "Love", emptyList(), 2011)))
        // A year no answer has changes nothing.
        assertEquals("null", id(pickShow(listOf(old, new), "Love", listOf("hi"), 1999)))
        assertTrue(sureShow(new, "Love", listOf("hi", "ko"), 2020))
        assertFalse(sureShow(old, "Love", listOf("ta"), null))
    }

    @Test fun laterPagesFolderIdsAndTheOwnersChoiceFindTheSeries() {
        fun show(id: Int, language: String, plot: String) = """{"id":$id,"name":"Love","original_language":"$language","overview":"$plot"}"""
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                val body = when {
                    path == "/3/search/tv" && "page=2" in ex.requestURI.query -> """{"total_pages":2,"results":[${show(2, "ta", "The Tamil one.")}]}"""
                    path == "/3/search/tv" -> """{"total_pages":2,"results":[${show(1, "tr", "The Turkish one.")}]}"""
                    path == "/3/tv/7" -> show(7, "ko", "The folder's one.")
                    path == "/3/tv/9" -> show(9, "en", "The chosen one.")
                    else -> null
                }?.toByteArray()
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("ta") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Love/Love S01E01.mp4" to 100, "Other [tmdbid-7]/Other S01E01.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key-123")))
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items
                fun plot(series: String) = s.send(DetailsApi.details(items.single { it.series == series }.id)).body().decode<ItemDetails>().plot

                // The file speaks Tamil: the series on the second page of answers.
                assertEquals("The Tamil one.", plot("Love"))
                // The id in the folder name, which is no part of the title.
                assertEquals("The folder's one.", plot("Other"))

                // The owner chooses another title on the "Fix match" page.
                val list = s.send("/plugins/tmdb/matches")
                assertEquals(200, list.statusCode())
                assertTrue("title=Love" in list.body() && "title=Other" in list.body())
                val page = s.send("/plugins/tmdb/match?kind=tv&title=Love&year=")
                assertTrue("The Turkish one." in page.body())
                val csrf = Regex("name=csrf value=\"([^\"]+)\"").find(page.body())!!.groupValues[1]
                val cookie = page.headers().allValues("set-cookie").first { it.startsWith("sf_csrf") }.substringBefore(';')
                fun choose(form: String, token: String = "csrf=$csrf&") = s.http.send(
                    HttpRequest.newBuilder(URI("${s.base}/plugins/tmdb/match"))
                        .header("Authorization", "Bearer ${s.token}").header("Cookie", cookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("${token}$form")).build(),
                    HttpResponse.BodyHandlers.ofString(),
                ).statusCode()
                assertEquals(403, choose("kind=tv&title=Love&year=&id=9", token = ""), "no CSRF token")
                assertEquals(302, choose("kind=tv&title=Love&year=&id=9"))
                assertEquals("The chosen one.", plot("Love"))
                // And back to automatic.
                assertEquals(302, choose("kind=tv&title=Love&year="))
                assertEquals("The Tamil one.", plot("Love"))

                s.token = null
                assertEquals(302, s.send("/plugins/tmdb/matches").statusCode())
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun fileLanguageCodesBecomeTmdbCodes() {
        assertEquals(listOf("ta", "hi", "de", "de", "fr", "en"), listOf("tam", "hin", "ger", "deu", "fre", "en").map(::twoLetters))
        assertEquals(null, twoLetters("und"))
    }

    @Test fun offUntilTurnedOnThenFillsDetailsAndPosters() {
        val asked = CopyOnWriteArrayList<String>()
        val poster = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(500, 750, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked += ex.requestURI.toString()
                val (status, body, type) = when {
                    ex.requestURI.path == "/3/search/movie" -> Triple(200, """{"results":[{"id":1,"title":"The Long Road","overview":"From TMDB.","vote_average":8.1,"poster_path":"/p.jpg"}]}""".toByteArray(), "application/json")
                    ex.requestURI.path == "/t/p/w780/p.jpg" -> Triple(200, poster, "image/jpeg")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p"))).use { s ->
                s.setupOwner()
                val media = mediaFolder("The Long Road (2019).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                assertEquals(null, s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>().plot)
                assertTrue(asked.isEmpty(), "nothing is sent to TMDB while the plugin is off")

                val saved = s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key-123"))).body().decode<TmdbSettings>()
                assertEquals(TmdbSettings(true, true, "en-US"), saved)
                assertFalse("test-key-123" in s.send(TmdbApi.SETTINGS).body(), "the key is never sent back")

                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("From TMDB.", details.plot)
                assertEquals(8.1, details.rating)
                assertEquals(listOf(ImageKind.POSTER), details.images)
                assertEquals(listOf("tmdb"), details.sources)
                assertTrue(asked.first().contains("query=The+Long+Road") && asked.first().contains("year=2019") && asked.first().contains("api_key=test-key-123"))
                assertEquals(200, s.bytes(DetailsApi.image(item.id, ImageKind.POSTER, 240)).statusCode())

                val before = asked.size
                s.send(DetailsApi.details(item.id))
                assertEquals(before, asked.size, "answers are cached")

                // The settings page is for the owner; others are sent to sign in.
                s.token = null
                assertEquals(302, s.send("/plugins/tmdb").statusCode())
            }
        } finally {
            fake.stop(0)
        }
    }

    // issue: SF-070
    @Test fun apiErrorsAreNotCachedAndUnreachablePrimaryFallsBack() {
        var rejectAuth = true
        val poster = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(400, 600, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val still = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                val (status, body, type) = when {
                    path.startsWith("/3/") && rejectAuth -> Triple(401, """{"status_code":7,"status_message":"Invalid API key"}""".toByteArray(), "application/json")
                    path == "/3/search/tv" -> Triple(200, """{"total_pages":1,"results":[{"id":95480,"name":"Slow Horses","original_language":"en","overview":"MI5 rejects.","vote_average":8.2,"poster_path":"/sh.jpg"}]}""".toByteArray(), "application/json")
                    path == "/3/tv/95480/season/2" -> Triple(200, """{"episodes":[{"episode_number":1,"name":"Last Stop","overview":"River investigates.","still_path":"/ep.jpg","vote_average":7.9}]}""".toByteArray(), "application/json")
                    path == "/t/p/w780/sh.jpg" -> Triple(200, poster, "image/jpeg")
                    path == "/t/p/w1280/ep.jpg" -> Triple(200, still, "image/jpeg")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            // Primary host unreachable (simulates ISP blocking api.themoviedb.org); fallback host answers.
            TestServer(plugins = listOf(TmdbPlugin("http://127.0.0.1:1/3", "$base/t/p", fallbackApiBase = "$base/3") { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Slow Horses/Season 2/Slow Horses S02E01 - Last Stop.mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("TV Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "bad-key")))

                // A 401 failure returns no details, and must NOT be cached as an empty result.
                assertEquals(null, s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>().plot)
                assertEquals(404, s.bytes(DetailsApi.image(item.id, ImageKind.POSTER, 320)).statusCode())

                // Once the key works, the next lookup succeeds immediately via the fallback host.
                rejectAuth = false
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "good-key")))
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("River investigates.", details.plot)
                assertEquals(7.9, details.rating)
                assertEquals(listOf("tmdb"), details.sources)
                assertEquals(200, s.bytes(DetailsApi.image(item.id, ImageKind.POSTER, 320)).statusCode())
                assertEquals(200, s.bytes(DetailsApi.image(item.id, ImageKind.BACKDROP, 320)).statusCode())
            }
        } finally {
            fake.stop(0)
        }
    }

    // Spec 57 B4: two loose unnumbered files directly inside a Series folder get distinct lookups, posters, and descriptions.
    @Test fun twoLooseFilesInSeriesFolderGetDistinctTmdbAnswers() {
        fun jpg(r: Int, g: Int, b: Int): ByteArray {
            val img = BufferedImage(300, 450, BufferedImage.TYPE_INT_RGB)
            val gfx = img.createGraphics()
            gfx.color = java.awt.Color(r, g, b)
            gfx.fillRect(0, 0, 300, 450)
            gfx.dispose()
            return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        }
        val posterAlpha = jpg(30, 80, 220)
        val posterBeta = jpg(220, 60, 40)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val (status, body, type) = when {
                    uri.startsWith("/3/search/tv") && "Alpha+Story" in uri -> Triple(200, """{"total_pages":1,"results":[{"id":101,"name":"Alpha Story","original_language":"en","overview":"About Alpha.","poster_path":"/alpha.jpg"}]}""".toByteArray(), "application/json")
                    uri.startsWith("/3/search/tv") && "Beta+Chronicle" in uri -> Triple(200, """{"total_pages":1,"results":[{"id":202,"name":"Beta Chronicle","original_language":"en","overview":"About Beta.","poster_path":"/beta.jpg"}]}""".toByteArray(), "application/json")
                    ex.requestURI.path == "/t/p/w780/alpha.jpg" -> Triple(200, posterAlpha, "image/jpeg")
                    ex.requestURI.path == "/t/p/w780/beta.jpg" -> Triple(200, posterBeta, "image/jpeg")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p") { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Alpha Story.mkv" to 100, "Beta Chronicle.mkv" to 101)
                val lib = runBlocking { s.server.ensureLibrary("Series", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.sortedBy { it.title }
                assertEquals(2, items.size)
                assertEquals(null, items[0].series)
                assertEquals(null, items[1].series)
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val dAlpha = s.send(DetailsApi.details(items[0].id)).body().decode<ItemDetails>()
                val dBeta = s.send(DetailsApi.details(items[1].id)).body().decode<ItemDetails>()
                assertEquals("About Alpha.", dAlpha.plot)
                assertEquals("About Beta.", dBeta.plot)
                val imgAlpha = s.bytes(DetailsApi.image(items[0].id, ImageKind.POSTER, 240)).body()
                val imgBeta = s.bytes(DetailsApi.image(items[1].id, ImageKind.POSTER, 240)).body()
                assertTrue(!imgAlpha.contentEquals(imgBeta), "loose series files must not share cached poster")
            }
        } finally {
            fake.stop(0)
        }
    }

    // Spec 57 I: genres populate from both genre_ids (search) and genres (detail endpoints) for movies and series.
    @Test fun genresPopulateFromSearchAndDetailResponses() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val path = ex.requestURI.path
                val body = when {
                    path == "/3/search/movie" -> """{"results":[{"id":1,"title":"Search Film","genre_ids":[28,878],"overview":"From search."}]}"""
                    path == "/3/movie/55" -> """{"id":55,"title":"Detail Film","genres":[{"id":18,"name":"Drama"},{"id":53,"name":"Thriller"}],"overview":"From detail."}"""
                    path == "/3/search/tv" && "Search+Show" in uri -> """{"total_pages":1,"results":[{"id":10,"name":"Search Show","original_language":"en","genre_ids":[35,10765],"overview":"TV search."}]}"""
                    path == "/3/tv/77" -> """{"id":77,"name":"Detail Show","original_language":"en","genres":[{"id":80,"name":"Crime"},{"id":9648,"name":"Mystery"}],"overview":"TV detail."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p") { listOf("en") })).use { s ->
                s.setupOwner()
                val moviesDir = mediaFolder(
                    "Search Film (2020).mp4" to 100,
                    "Detail Film (2021) [tmdbid-55]/Detail Film (2021).mp4" to 101,
                )
                val showsDir = mediaFolder(
                    "Search Show/Search Show S01E01.mp4" to 102,
                    "Detail Show [tmdbid-77]/Detail Show S01E01.mp4" to 103,
                )
                val mLib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, moviesDir.toString()).also { s.server.libraries.scan(it.id) } }
                val tLib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, showsDir.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val movies = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items
                val shows = s.send("${ApiV1.ITEMS}?library=${tLib.id}").body().decode<ItemList>().items

                assertEquals(listOf("Action", "Science Fiction"), s.send(DetailsApi.details(movies.single { it.title == "Search Film" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("Drama", "Thriller"), s.send(DetailsApi.details(movies.single { it.title == "Detail Film" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("Comedy", "Sci-Fi & Fantasy"), s.send(DetailsApi.details(shows.single { it.series == "Search Show" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("Crime", "Mystery"), s.send(DetailsApi.details(shows.single { it.series == "Detail Show" }.id)).body().decode<ItemDetails>().genres)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun localizedHindiGenresAreFetchedCachedAndUsedForSearchResults() {
        val asked = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val path = ex.requestURI.path
                asked += uri
                val body = when {
                    path == "/3/genre/movie/list" && "language=hi-IN" in uri ->
                        """{"genres":[{"id":28,"name":"एक्शन"},{"id":878,"name":"विज्ञान कथा"}]}"""
                    path == "/3/genre/tv/list" && "language=hi-IN" in uri ->
                        """{"genres":[{"id":35,"name":"हास्य"},{"id":10765,"name":"साइ-फ़ाई और फ़ैंटेसी"}]}"""
                    path == "/3/search/movie" && "First+Film" in uri ->
                        """{"results":[{"id":1,"title":"पहली फिल्म","genre_ids":[28,878],"overview":"First."}]}"""
                    path == "/3/search/movie" && "Second+Film" in uri ->
                        """{"results":[{"id":2,"title":"दूसरी फिल्म","genre_ids":[28],"overview":"Second."}]}"""
                    path == "/3/search/tv" && "First+Series" in uri ->
                        """{"total_pages":1,"results":[{"id":11,"name":"पहली सीरीज़","original_language":"en","genre_ids":[35,10765],"overview":"Show 1."}]}"""
                    path == "/3/search/tv" && "Second+Series" in uri ->
                        """{"total_pages":1,"results":[{"id":12,"name":"दूसरी सीरीज़","original_language":"en","genre_ids":[35],"overview":"Show 2."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p") { listOf("en") })).use { s ->
                s.setupOwner()
                val moviesDir = mediaFolder("First Film (2022).mp4" to 100, "Second Film (2023).mp4" to 101)
                val showsDir = mediaFolder("First Series/First Series S01E01.mp4" to 102, "Second Series/Second Series S01E01.mp4" to 103)
                val mLib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, moviesDir.toString()).also { s.server.libraries.scan(it.id) } }
                val tLib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, showsDir.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key", language = "hi-IN")))

                val movies = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items
                val shows = s.send("${ApiV1.ITEMS}?library=${tLib.id}").body().decode<ItemList>().items

                assertEquals(listOf("एक्शन", "विज्ञान कथा"), s.send(DetailsApi.details(movies.single { it.title == "First Film" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("एक्शन"), s.send(DetailsApi.details(movies.single { it.title == "Second Film" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("हास्य", "साइ-फ़ाई और फ़ैंटेसी"), s.send(DetailsApi.details(shows.single { it.series == "First Series" }.id)).body().decode<ItemDetails>().genres)
                assertEquals(listOf("हास्य"), s.send(DetailsApi.details(shows.single { it.series == "Second Series" }.id)).body().decode<ItemDetails>().genres)

                assertEquals(1, asked.count { it.startsWith("/3/genre/movie/list") }, "movie genre list should be fetched once per language")
                assertEquals(1, asked.count { it.startsWith("/3/genre/tv/list") }, "tv genre list should be fetched once per language")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun logosReturnedInSameRequestAsTransparentPngAndSvgSkipped() {
        val asked = CopyOnWriteArrayList<String>()
        val logoBytes = ByteArrayOutputStream().also { out ->
            val img = BufferedImage(600, 200, BufferedImage.TYPE_INT_ARGB)
            val gfx = img.createGraphics()
            gfx.color = java.awt.Color(255, 60, 40, 255)
            gfx.fillRect(100, 40, 400, 120)
            gfx.dispose()
            ImageIO.write(img, "png", out)
        }.toByteArray()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val path = ex.requestURI.path
                asked += uri
                val (status, body, type) = when {
                    path == "/3/search/movie" -> Triple(
                        200,
                        """{"results":[{"id":50,"title":"River Crossing","genre_ids":[18],"overview":"Search plot."}]}""".toByteArray(),
                        "application/json",
                    )
                    path == "/3/movie/50" -> Triple(
                        200,
                        """{
                            "id":50,
                            "title":"नदी पार",
                            "overview":"Full movie plot.",
                            "genres":[{"id":18,"name":"ड्रामा"}],
                            "images":{
                              "logos":[
                                {"iso_639_1":"hi","file_path":"/skip-me.svg","vote_average":10.0,"width":2000},
                                {"iso_639_1":"en","file_path":"/en-logo.png","vote_average":9.0,"width":800},
                                {"iso_639_1":"hi","file_path":"/hi-logo.png","vote_average":5.0,"width":600}
                              ]
                            }
                        }""".toByteArray(),
                        "application/json",
                    )
                    path == "/3/search/tv" -> Triple(
                        200,
                        """{"total_pages":1,"results":[{"id":60,"name":"Harbor Light","original_language":"en","overview":"Show search."}]}""".toByteArray(),
                        "application/json",
                    )
                    path == "/3/tv/60" -> Triple(
                        200,
                        """{
                            "id":60,
                            "name":"बंदरगाह की रोशनी",
                            "overview":"Full show plot.",
                            "genres":[{"id":9648,"name":"रहस्य"}],
                            "images":{
                              "logos":[
                                {"iso_639_1":"en","file_path":"/only-svg.svg","vote_average":9.0,"width":1000},
                                {"iso_639_1":null,"file_path":"/neutral-logo.png","vote_average":7.0,"width":500}
                              ]
                            }
                        }""".toByteArray(),
                        "application/json",
                    )
                    path == "/t/p/w500/hi-logo.png" || path == "/t/p/w500/neutral-logo.png" -> Triple(200, logoBytes, "image/png")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p") { listOf("en") })).use { s ->
                s.setupOwner()
                val moviesDir = mediaFolder("River Crossing (2024).mp4" to 100)
                val showsDir = mediaFolder("Harbor Light/Harbor Light S01E01.mp4" to 101)
                val mLib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, moviesDir.toString()).also { s.server.libraries.scan(it.id) } }
                val tLib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, showsDir.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key", language = "hi-IN")))

                val movie = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items.single()
                val movieDetails = s.send(DetailsApi.details(movie.id)).body().decode<ItemDetails>()
                assertEquals("नदी पार", movieDetails.title)
                assertEquals(listOf("ड्रामा"), movieDetails.genres)
                assertTrue(movieDetails.hasLogo, "movie details should advertise hasLogo")
                assertFalse(ImageKind.LOGO in movieDetails.images, "LOGO must stay out of images for 1.13 clients")

                val movieDetailReq = asked.first { it.startsWith("/3/movie/50") }
                assertTrue("append_to_response=images" in movieDetailReq, movieDetailReq)
                assertTrue("include_image_language=hi,en,null" in movieDetailReq, movieDetailReq)

                val logoRes = s.bytes(DetailsApi.image(movie.id, ImageKind.LOGO, 480))
                assertEquals(200, logoRes.statusCode())
                assertEquals("image/png", logoRes.headers().firstValue("Content-Type").orElse(""))
                val decoded = ImageIO.read(logoRes.body().inputStream())
                assertEquals(480, decoded.width)
                assertEquals(0, decoded.getRGB(0, 0) ushr 24, "corner pixel must stay transparent")
                assertEquals(255, decoded.getRGB(decoded.width / 2, decoded.height / 2) ushr 24, "logo body must stay opaque")

                assertTrue(asked.any { it.startsWith("/t/p/w500/hi-logo.png") }, "preferred Hindi PNG logo should be fetched at w500")
                assertFalse(asked.any { it.contains(".svg") }, "SVG logos must never be downloaded")

                val show = s.send("${ApiV1.ITEMS}?library=${tLib.id}").body().decode<ItemList>().items.single()
                val showDetails = s.send(DetailsApi.details(show.id)).body().decode<ItemDetails>()
                assertEquals(null, showDetails.title, "episode missing TMDB name must not fall back to series name")
                assertEquals(listOf("रहस्य"), showDetails.genres)
                assertTrue(showDetails.hasLogo, "show details should advertise hasLogo")
                assertFalse(ImageKind.LOGO in showDetails.images, "LOGO must stay out of images for 1.13 clients")
                assertTrue(asked.any { it.startsWith("/t/p/w500/neutral-logo.png") }, "language-neutral PNG logo should win when SVG is skipped")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun transientMovieDetailFailureIsNotCachedAndNextLookupRetriesForLogo() {
        var detailCalls = 0
        var failDetail = true
        val logoBytes = ByteArrayOutputStream().also { out ->
            val img = BufferedImage(400, 120, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(img, "png", out)
        }.toByteArray()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                val (status, body, type) = when {
                    path == "/3/search/movie" -> Triple(200, """{"results":[{"id":301,"title":"Paper Lantern","overview":"Search overview.","poster_path":"/pl.jpg"}]}""".toByteArray(), "application/json")
                    path == "/3/movie/301" -> {
                        detailCalls += 1
                        if (failDetail) Triple(500, """{"status_message":"Temporary failure"}""".toByteArray(), "application/json")
                        else Triple(200, """{"id":301,"title":"Paper Lantern","overview":"Detail overview.","poster_path":"/pl.jpg","images":{"logos":[{"iso_639_1":"en","file_path":"/pl-logo.png","vote_average":8.0,"width":500}]}}""".toByteArray(), "application/json")
                    }
                    path == "/t/p/w500/pl-logo.png" -> Triple(200, logoBytes, "image/png")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { if (body.isNotEmpty()) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Paper Lantern (2024).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val movie = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                val first = s.send(DetailsApi.details(movie.id)).body().decode<ItemDetails>()
                assertEquals("Search overview.", first.plot)
                assertFalse(first.hasLogo)
                assertTrue(detailCalls >= 1)

                failDetail = false
                val beforeRetry = detailCalls
                val second = s.send(DetailsApi.details(movie.id)).body().decode<ItemDetails>()
                assertEquals("Detail overview.", second.plot)
                assertTrue(second.hasLogo)
                assertFalse(ImageKind.LOGO in second.images)
                assertEquals(beforeRetry + 1, detailCalls, "must retry /movie/301 because transient failure was not cached")

                val third = s.send(DetailsApi.details(movie.id)).body().decode<ItemDetails>()
                assertTrue(third.hasLogo)
                assertEquals(beforeRetry + 1, detailCalls, "successful follow-up must be cached")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun multipleEpisodesOfOneSeriesHitTvDetailOnce() {
        val asked = CopyOnWriteArrayList<String>()
        val logoBytes = ByteArrayOutputStream().also { out ->
            val img = BufferedImage(400, 120, BufferedImage.TYPE_INT_ARGB)
            ImageIO.write(img, "png", out)
        }.toByteArray()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                asked += path
                val (status, body, type) = when (path) {
                    "/3/search/tv" -> Triple(200, """{"total_pages":1,"results":[{"id":401,"name":"Lantern Harbor","original_language":"en","overview":"Show overview."}]}""".toByteArray(), "application/json")
                    "/3/tv/401" -> Triple(200, """{"id":401,"name":"Lantern Harbor","overview":"Full show overview.","poster_path":"/lh.jpg","images":{"logos":[{"iso_639_1":"en","file_path":"/lh-logo.png","vote_average":8.0,"width":500}]}}""".toByteArray(), "application/json")
                    "/3/tv/401/season/1" -> Triple(200, """{"episodes":[{"episode_number":1,"name":"Dawn","overview":"Ep 1."},{"episode_number":2,"name":"Noon","overview":"Ep 2."},{"episode_number":3,"name":"Dusk","overview":"Ep 3."}]}""".toByteArray(), "application/json")
                    "/t/p/w500/lh-logo.png" -> Triple(200, logoBytes, "image/png")
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { if (body.isNotEmpty()) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(
                    "Lantern Harbor/Season 01/Lantern Harbor S01E01.mp4" to 100,
                    "Lantern Harbor/Season 01/Lantern Harbor S01E02.mp4" to 101,
                    "Lantern Harbor/Season 01/Lantern Harbor S01E03.mp4" to 102,
                )
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.sortedBy { it.episode }

                val d1 = s.send(DetailsApi.details(items[0].id)).body().decode<ItemDetails>()
                val d2 = s.send(DetailsApi.details(items[1].id)).body().decode<ItemDetails>()
                val d3 = s.send(DetailsApi.details(items[2].id)).body().decode<ItemDetails>()

                assertEquals(listOf("Dawn", "Noon", "Dusk"), listOf(d1.title, d2.title, d3.title))
                assertTrue(d1.hasLogo && d2.hasLogo && d3.hasLogo)
                assertEquals(1, asked.count { it == "/3/tv/401" }, "tv detail endpoint should be hit once per series")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun episodeMissingTmdbNameReturnsNullTitle() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[{"id":501,"name":"Quiet Cove","original_language":"en","overview":"Cove overview."}]}"""
                    "/3/tv/501" -> """{"id":501,"name":"Quiet Cove","overview":"Cove overview."}"""
                    "/3/tv/501/season/1" -> """{"episodes":[{"episode_number":1,"overview":"Ep 1 overview."},{"episode_number":2,"name":"   ","overview":"Ep 2 overview."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(
                    "Quiet Cove/Season 01/Quiet Cove S01E01.mp4" to 100,
                    "Quiet Cove/Season 01/Quiet Cove S01E02.mp4" to 101,
                )
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.sortedBy { it.episode }

                val d1 = s.send(DetailsApi.details(items[0].id)).body().decode<ItemDetails>()
                val d2 = s.send(DetailsApi.details(items[1].id)).body().decode<ItemDetails>()
                assertEquals(null, d1.title)
                assertEquals("Ep 1 overview.", d1.plot)
                assertEquals(null, d2.title)
                assertEquals("Ep 2 overview.", d2.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    // ---- M3.3: Matching tests (invented titles only) ----------------------------------------------

    @Test fun standardFilmExactMatch() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":1001,"title":"Aurora Drift","original_title":"Aurora Drift","release_date":"2024-06-15","original_language":"en","overview":"Icebound racers."}]}"""
                    "/3/movie/1001" -> """{"id":1001,"title":"Aurora Drift","original_title":"Aurora Drift","release_date":"2024-06-15","original_language":"en","overview":"Icebound racers.","vote_average":7.8}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Aurora Drift (2024).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Aurora Drift", details.title)
                assertEquals("Icebound racers.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun titleNormalizationHandlesApostrophesHyphensAndAccents() {
        assertEquals("sardar 2", normTitle("Sardar-2"))
        assertEquals("cafe noir", normTitle("Café Noir"))
        assertTrue(matchesTitle("Im Game", "I'm Game"))
        assertTrue(matchesTitle("Sardar-2", "Sardar 2"))
        assertTrue(matchesTitle("Café Noir", "Cafe Noir"))
        assertFalse(matchesTitle("Vektra", "Farewell, Vektra!"))
    }

    @Test fun yearAndExactNameBeatLooseHigherRankedResult() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[
                        {"id":10,"title":"Farewell, Vektra!","release_date":"2026-01-01","vote_count":5000,"popularity":99.0,"overview":"Wrong loose match."},
                        {"id":20,"title":"Vektra","release_date":"2026-04-12","vote_count":40,"popularity":8.0,"overview":"Exact Vektra 2026."}
                    ]}"""
                    "/3/movie/20" -> """{"id":20,"title":"Vektra","release_date":"2026-04-12","overview":"Exact Vektra 2026.","runtime":112}"""
                    "/3/movie/10" -> """{"id":10,"title":"Farewell, Vektra!","release_date":"2026-01-01","overview":"Wrong loose match."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Vektra.2026.1080p.mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Vektra", details.title)
                assertEquals("Exact Vektra 2026.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun sameNameSeriesTieBrokenByEpisodeCountRuntimeAndNewer() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[
                        {"id":1995,"name":"Gilded Manor","original_language":"en","first_air_date":"1995-03-01","vote_count":50,"overview":"Classic 1995."},
                        {"id":2026,"name":"Gilded Manor","original_language":"en","first_air_date":"2026-01-10","vote_count":50,"overview":"Modern 2026."}
                    ]}"""
                    "/3/tv/1995" -> """{"id":1995,"name":"Gilded Manor","overview":"Classic 1995.","number_of_episodes":24,"seasons":[{"episode_count":24}],"episode_run_time":[25]}"""
                    "/3/tv/2026" -> """{"id":2026,"name":"Gilded Manor","overview":"Modern 2026.","number_of_episodes":2,"seasons":[{"episode_count":2}],"episode_run_time":[45]}"""
                    "/3/tv/2026/season/1" -> """{"episodes":[{"episode_number":1,"name":"New Gate","overview":"Modern ep 1."},{"episode_number":2,"name":"Old Gate","overview":"Modern ep 2."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(
                plugins = listOf(
                    TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, fileDurationMs = { 45L * 60_000L }) { listOf("en") },
                ),
            ).use { s ->
                s.setupOwner()
                val media = mediaFolder(
                    "Gilded Manor/Season 01/Gilded Manor S01E01.mp4" to 100,
                    "Gilded Manor/Season 01/Gilded Manor S01E02.mp4" to 101,
                )
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val ep1 = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single { it.episode == 1 }
                val details = s.send(DetailsApi.details(ep1.id)).body().decode<ItemDetails>()
                assertEquals("New Gate", details.title)
                assertEquals("Modern ep 1.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun contradictingSpokenLanguageMarksUnsureOnMatchesPage() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[{"id":701,"name":"Echoes","original_language":"en","overview":"English only."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("hi", "ta") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Echoes/Season 01/Echoes S01E01.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val ep = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(ep.id)).body().decode<ItemDetails>()
                assertNull(details.plot, "contradicting language must not match")
                val matchesHtml = s.send("/plugins/tmdb/matches").body()
                assertTrue("Not sure" in matchesHtml, matchesHtml)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun doubleExtensionAndSeasonOnlyLooseFilesMatchSeries() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val body = when {
                    ex.requestURI.path == "/3/search/tv" && "Silver+Moon" in uri ->
                        """{"total_pages":1,"results":[{"id":801,"name":"Silver Moon","original_language":"en","overview":"Silver Moon show."}]}"""
                    ex.requestURI.path == "/3/tv/801" ->
                        """{"id":801,"name":"Silver Moon","overview":"Silver Moon show.","poster_path":"/sm.jpg"}"""
                    ex.requestURI.path == "/3/search/tv" && "Frost+Vow" in uri ->
                        """{"total_pages":1,"results":[{"id":802,"name":"Frost Vow","original_language":"en","overview":"Frost Vow show."}]}"""
                    ex.requestURI.path == "/3/tv/802" ->
                        """{"id":802,"name":"Frost Vow","overview":"Frost Vow show.","poster_path":"/fv.jpg"}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(
                    "Silver.Moon.S01.720p.mkv.mp4" to 100,
                    "Frost.Vow.S01.1080p.mkv" to 101,
                )
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items
                val silver = items.single { it.series == "Silver Moon" }
                val frost = items.single { it.series == "Frost Vow" }
                assertEquals("Silver Moon show.", s.send(DetailsApi.details(silver.id)).body().decode<ItemDetails>().plot)
                assertEquals("Frost Vow show.", s.send(DetailsApi.details(frost.id)).body().decode<ItemDetails>().plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun technicalClipNameRejectedWithoutLooseMatch() {
        val asked = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked += ex.requestURI.toString()
                val body = """{"results":[{"id":999,"title":"Some Random HDR Film","overview":"Should never match."}]}""".toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            assertTrue(isTechnicalClipName("hdr10-4k", null))
            assertTrue(isTechnicalClipName("ac3-test-1080p", null))
            assertFalse(isTechnicalClipName("DTS Test", 2025))
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("hdr10-4k.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertNull(details.plot)
                assertTrue(asked.isEmpty(), "technical clip must not query TMDB")
                val matchesHtml = s.send("/plugins/tmdb/matches").body()
                assertTrue("Not sure" in matchesHtml, matchesHtml)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun multiEpisodeFolderInMoviesStaysGroupedAndMatchesSeries() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[{"id":612,"name":"Shadow Cipher","original_language":"en","overview":"Cipher series."}]}"""
                    "/3/tv/612" -> """{"id":612,"name":"Shadow Cipher","overview":"Cipher series.","poster_path":"/sc.jpg"}"""
                    "/3/tv/612/season/1" -> """{"episodes":[${(1..7).joinToString(",") { ep -> """{"episode_number":$ep,"name":"Chapter $ep","overview":"Episode $ep plot."}""" }}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(*(1..7).map { n -> "Shadow.Cipher.S01/Shadow.Cipher.S01E0$n.mkv" to (100 + n) }.toTypedArray())
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.sortedBy { it.episode }
                assertEquals(7, items.size)
                assertTrue(items.all { it.series == "Shadow Cipher" && it.season == 1 })
                val d1 = s.send(DetailsApi.details(items[0].id)).body().decode<ItemDetails>()
                val d7 = s.send(DetailsApi.details(items[6].id)).body().decode<ItemDetails>()
                assertEquals("Chapter 1", d1.title)
                assertEquals("Chapter 7", d7.title)
            }
        } finally {
            fake.stop(0)
        }
    }

    // ---- M3.1: Background prefetch, concurrency, 429 backoff, streaming pause -----------------------

    @Test fun onScannedReturnsImmediatelyAndWarmsCacheInBackground() {
        val poster = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(200, 300, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val backdrop = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val logo = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(200, 80, BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
        val downloaded = CopyOnWriteArrayList<String>()
        val warmed = CountDownLatch(3)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                val (status, body, type) = when (path) {
                    "/3/search/movie" -> {
                        Thread.sleep(250)
                        Triple(200, """{"results":[{"id":77,"title":"Warm Horizon","release_date":"2025-01-01","poster_path":"/p.jpg","backdrop_path":"/b.jpg"}]}""".toByteArray(), "application/json")
                    }
                    "/3/movie/77" -> Triple(200, """{"id":77,"title":"Warm Horizon","overview":"Prefetched.","poster_path":"/p.jpg","backdrop_path":"/b.jpg","images":{"logos":[{"iso_639_1":"en","file_path":"/l.png","vote_average":8.0,"width":500}]}}""".toByteArray(), "application/json")
                    "/t/p/w780/p.jpg" -> { downloaded += path; warmed.countDown(); Triple(200, poster, "image/jpeg") }
                    "/t/p/w1280/b.jpg" -> { downloaded += path; warmed.countDown(); Triple(200, backdrop, "image/jpeg") }
                    "/t/p/w500/l.png" -> { downloaded += path; warmed.countDown(); Triple(200, logo, "image/png") }
                    else -> Triple(404, ByteArray(0), "text/plain")
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val media = mediaFolder("Warm Horizon (2025).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()) }
                val started = System.currentTimeMillis()
                runBlocking { s.server.libraries.scan(lib.id) }
                val elapsed = System.currentTimeMillis() - started
                assertTrue(elapsed < 200, "onScanned must return immediately (took ${elapsed}ms)")
                assertTrue(warmed.await(10, TimeUnit.SECONDS), "poster, backdrop, and logo should warm in background; got $downloaded")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun foregroundLookupIsNotBlockedBySlowBackgroundWorker() {
        val bgEntered = CountDownLatch(1)
        val releaseBg = CountDownLatch(1)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            createContext("/") { ex ->
                val uri = ex.requestURI.toString()
                val body = when {
                    ex.requestURI.path == "/3/search/movie" && "Slow+Bg" in uri -> {
                        bgEntered.countDown()
                        releaseBg.await(10, TimeUnit.SECONDS)
                        """{"results":[{"id":1,"title":"Slow Bg","release_date":"2024-01-01","overview":"Bg."}]}"""
                    }
                    ex.requestURI.path == "/3/movie/1" -> """{"id":1,"title":"Slow Bg","overview":"Bg."}"""
                    ex.requestURI.path == "/3/search/movie" && "Fast+Fg" in uri ->
                        """{"results":[{"id":2,"title":"Fast Fg","release_date":"2024-01-01","overview":"Fg."}]}"""
                    ex.requestURI.path == "/3/movie/2" -> """{"id":2,"title":"Fast Fg","overview":"Fg."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val bgMedia = mediaFolder("Slow Bg (2024).mp4" to 100)
                val fgMedia = mediaFolder("Fast Fg (2024).mp4" to 101)
                val bgLib = runBlocking { s.server.ensureLibrary("BgMovies", LibraryKind.MOVIES, bgMedia.toString()) }
                val fgLib = runBlocking { s.server.ensureLibrary("FgMovies", LibraryKind.MOVIES, fgMedia.toString()) }
                runBlocking { s.server.libraries.scan(bgLib.id) }
                assertTrue(bgEntered.await(5, TimeUnit.SECONDS), "background worker should start Slow Bg")
                runBlocking { s.server.libraries.scan(fgLib.id) }
                val fgItem = s.send("${ApiV1.ITEMS}?library=${fgLib.id}").body().decode<ItemList>().items.single()
                val fgDetails = s.send(DetailsApi.details(fgItem.id)).body().decode<ItemDetails>()
                assertEquals("Fg.", fgDetails.plot, "foreground lookup must finish while background worker is still blocked")
                releaseBg.countDown()
            }
        } finally {
            releaseBg.countDown()
            fake.stop(0)
        }
    }

    @Test fun http429BacksOffAndRetriesSuccessfully() {
        val hits = AtomicInteger(0)
        val firstAt = AtomicLong(0L)
        val secondAt = AtomicLong(0L)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                if (path == "/3/search/movie") {
                    val n = hits.incrementAndGet()
                    if (n == 1) {
                        firstAt.set(System.currentTimeMillis())
                        ex.responseHeaders.add("Retry-After", "1")
                        ex.sendResponseHeaders(429, -1)
                        ex.responseBody.close()
                        return@createContext
                    }
                    secondAt.set(System.currentTimeMillis())
                    val body = """{"results":[{"id":555,"title":"Steady Pulse","release_date":"2025-01-01","overview":"Recovered."}]}""".toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                } else if (path == "/3/movie/555") {
                    val body = """{"id":555,"title":"Steady Pulse","overview":"Recovered."}""".toByteArray()
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                } else {
                    ex.sendResponseHeaders(404, -1)
                    ex.responseBody.close()
                }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Steady Pulse (2025).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Recovered.", details.plot)
                assertTrue(hits.get() >= 2, "must retry after 429")
                assertTrue(secondAt.get() - firstAt.get() >= 900, "must honor Retry-After backoff")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun streamingActivePausesBackgroundPrefetch() {
        val fetched = CountDownLatch(1)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                fetched.countDown()
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":888,"title":"Quiet Stream","release_date":"2025-01-01","overview":"After stream."}]}"""
                    "/3/movie/888" -> """{"id":888,"title":"Quiet Stream","overview":"After stream."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val media = mediaFolder("Quiet Stream (2025).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()) }
                runBlocking {
                    s.server.streaming.serving {
                        s.server.libraries.scan(lib.id)
                        assertFalse(fetched.await(500, TimeUnit.MILLISECONDS), "background prefetch must pause while streaming is active")
                    }
                }
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun onStoppedCancelsPrefetchCleanly() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                Thread.sleep(2_000)
                ex.sendResponseHeaders(200, -1)
                ex.responseBody.close()
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            val s = TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") }))
            s.setupOwner()
            s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
            val media = mediaFolder("Cancel Test (2025).mp4" to 100)
            runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
            s.close()
        } finally {
            fake.stop(0)
        }
    }

    // ---- M3.6: displayTitle on items list without extra network calls -----------------------------

    @Test fun itemsListReturnsCachedDisplayTitleWithoutExtraNetworkCalls() {
        val asked = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked += ex.requestURI.path
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":321,"title":"Clean TMDB Name","original_title":"Raw-File-Name","release_date":"2024-01-01","overview":"Nice."}]}"""
                    "/3/movie/321" -> """{"id":321,"title":"Clean TMDB Name","original_title":"Raw-File-Name","release_date":"2024-01-01","overview":"Nice."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Raw-File-Name.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val initial = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                assertEquals("Raw-File-Name", initial.title)

                val details = s.send(DetailsApi.details(initial.id)).body().decode<ItemDetails>()
                assertEquals("Clean TMDB Name", details.title)

                val before = asked.size
                val listed = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                assertEquals("Raw-File-Name", listed.title)
                assertEquals("Clean TMDB Name", listed.displayTitle)
                val single = s.send(ApiV1.item(initial.id)).body().decode<com.ks.streamflix.api.Item>()
                assertEquals("Raw-File-Name", single.title)
                assertEquals("Clean TMDB Name", single.displayTitle)
                assertEquals(before, asked.size, "items endpoints must not trigger any extra TMDB network calls")
            }
        } finally {
            fake.stop(0)
        }
    }

    // ---- Section Q repairs ------------------------------------------------------------------------

    @Test fun sectionQ_must1_allEpisodesPrefetchedWithOneRequestPerSeason() {
        val asked = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                asked += path
                val body = when (path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[{"id":710,"name":"Harbor Lights","original_language":"en","overview":"Lights."}]}"""
                    "/3/tv/710" -> """{"id":710,"name":"Harbor Lights","overview":"Lights.","poster_path":"/hl.jpg"}"""
                    "/3/tv/710/season/1" -> """{"episodes":[{"episode_number":1,"name":"Chapter 1","overview":"S1E1."},{"episode_number":2,"name":"Chapter 2","overview":"S1E2."}]}"""
                    "/3/tv/710/season/2" -> """{"episodes":[{"episode_number":1,"name":"Chapter 3","overview":"S2E1."},{"episode_number":2,"name":"Chapter 4","overview":"S2E2."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(
                    "Harbor Lights/Season 01/Harbor Lights S01E01.mkv" to 100,
                    "Harbor Lights/Season 01/Harbor Lights S01E02.mkv" to 101,
                    "Harbor Lights/Season 02/Harbor Lights S02E01.mkv" to 102,
                    "Harbor Lights/Season 02/Harbor Lights S02E02.mkv" to 103,
                )
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val deadline = System.currentTimeMillis() + 5_000
                var titles: List<String?> = emptyList()
                while (System.currentTimeMillis() < deadline) {
                    val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.sortedWith(compareBy({ it.season }, { it.episode }))
                    titles = items.map { it.displayTitle }
                    if (titles.all { it != null }) break
                    Thread.sleep(50)
                }
                assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4"), titles)
                assertEquals(2, asked.count { it == "/3/tv/710/season/1" || it == "/3/tv/710/season/2" }, "exactly one request per season: $asked")
                assertEquals(0, asked.count { "/episode/" in it }, "must not call per-episode endpoints: $asked")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun sectionQ_must2_numericAndPlainSingleWordTitlesAreNotTechnicalClips() {
        listOf("300", "83", "96", "24", "Test", "Demo", "Sample", "Clip", "Vision").forEach { name ->
            assertFalse(isTechnicalClipName(name, null), "$name must not be treated as a technical clip")
        }
        assertTrue(isTechnicalClipName("hdr10-4k", null))
        assertTrue(isTechnicalClipName("ac3-test-1080p", null))

        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":1271,"title":"300","release_date":"2007-03-09","overview":"Spartan epic.","poster_path":"/300.jpg"}]}"""
                    "/3/movie/1271" -> """{"id":1271,"title":"300","overview":"Spartan epic.","poster_path":"/300.jpg"}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("300.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("300", details.title)
                assertEquals("Spartan epic.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun sectionQ_must3_unclearTiedFilmAndSeriesStayUnsure() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[
                        {"id":11,"title":"Mirror Echo","original_language":"en","release_date":"2010-01-01","vote_count":500,"overview":"A."},
                        {"id":12,"title":"Mirror Echo","original_language":"en","release_date":"2020-01-01","vote_count":100,"overview":"B."}
                    ]}"""
                    "/3/movie/11" -> """{"id":11,"title":"Mirror Echo","runtime":90,"overview":"A."}"""
                    "/3/movie/12" -> """{"id":12,"title":"Mirror Echo","runtime":150,"overview":"B."}"""
                    "/3/search/tv" -> """{"total_pages":1,"results":[
                        {"id":21,"name":"Twin Tide","original_language":"en","first_air_date":"2015-01-01","vote_count":50,"overview":"S1."},
                        {"id":22,"name":"Twin Tide","original_language":"en","first_air_date":"2022-01-01","vote_count":50,"overview":"S2."}
                    ]}"""
                    "/3/tv/21" -> """{"id":21,"name":"Twin Tide","number_of_episodes":10,"seasons":[{"episode_count":10}],"episode_run_time":[25],"overview":"S1."}"""
                    "/3/tv/22" -> """{"id":22,"name":"Twin Tide","number_of_episodes":24,"seasons":[{"episode_count":24}],"episode_run_time":[60],"overview":"S2."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            // (a) Tied film with mismatched runtime (120 min vs 90/150 min) AND tied series with mismatched episode count/runtime (2 eps, 42 min)
            TestServer(
                plugins = listOf(
                    TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, fileDurationMs = { path ->
                        if ("Mirror" in path.toString()) 120L * 60_000L else 42L * 60_000L
                    }) { listOf("en") },
                ),
            ).use { s ->
                s.setupOwner()
                val movies = mediaFolder("Mirror Echo.mp4" to 100)
                val shows = mediaFolder("Twin Tide/Season 01/Twin Tide S01E01.mp4" to 100, "Twin Tide/Season 01/Twin Tide S01E02.mp4" to 101)
                val mLib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, movies.toString()).also { s.server.libraries.scan(it.id) } }
                val sLib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, shows.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val mItem = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items.single()
                val sItem = s.send("${ApiV1.ITEMS}?library=${sLib.id}").body().decode<ItemList>().items.first()
                assertNull(s.send(DetailsApi.details(mItem.id)).body().decode<ItemDetails>().plot, "mismatched film tie must stay unsure")
                assertNull(s.send(DetailsApi.details(sItem.id)).body().decode<ItemDetails>().plot, "mismatched series tie must stay unsure")
                val matchesHtml = s.send("/plugins/tmdb/matches").body()
                assertTrue(matchesHtml.split("Not sure").size - 1 >= 2, "both tied titles must show Not sure: $matchesHtml")
            }

            // (b) Tied film with unknown duration (null) must also stay unsure
            TestServer(
                plugins = listOf(
                    TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, fileDurationMs = { null }) { listOf("en") },
                ),
            ).use { s ->
                s.setupOwner()
                val movies = mediaFolder("Mirror Echo.mp4" to 100)
                val mLib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, movies.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val mItem = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items.single()
                assertNull(s.send(DetailsApi.details(mItem.id)).body().decode<ItemDetails>().plot, "unknown-duration film tie must stay unsure")
                assertTrue("Not sure" in s.send("/plugins/tmdb/matches").body())
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun sectionQ_small1_hindiVowelSignsPreservedInNormalization() {
        assertFalse(matchesTitle("काल", "कल"))
        assertFalse(matchesTitle("दिल", "दल"))
        assertFalse(matchesTitle("कुल", "कल"))
        assertTrue(matchesTitle("काल", "काल"))
        assertTrue(matchesTitle("Café Noir", "Cafe Noir"))
        assertTrue(matchesTitle("Cafe\u0301 Noir", "Cafe Noir"))
    }

    @Test fun sectionQ_small2_fixMatchSaveRequeuesPrefetchWithoutRescan() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":111,"title":"Auto Title","release_date":"2024-01-01","overview":"Auto."}]}"""
                    "/3/movie/111" -> """{"id":111,"title":"Auto Title","overview":"Auto."}"""
                    "/3/movie/999" -> """{"id":999,"title":"Chosen Title","overview":"Chosen."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Amber Gate.mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val deadline1 = System.currentTimeMillis() + 5_000
                while (System.currentTimeMillis() < deadline1) {
                    val cur = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single().displayTitle
                    if (cur == "Auto Title") break
                    Thread.sleep(50)
                }

                val page = s.send("/plugins/tmdb/match?kind=movie&title=Amber+Gate&year=")
                val csrf = Regex("name=csrf value=\"([^\"]+)\"").find(page.body())!!.groupValues[1]
                val cookie = page.headers().allValues("set-cookie").first { it.startsWith("sf_csrf") }.substringBefore(';')
                val status = s.http.send(
                    HttpRequest.newBuilder(URI("${s.base}/plugins/tmdb/match"))
                        .header("Authorization", "Bearer ${s.token}").header("Cookie", cookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("csrf=$csrf&kind=movie&title=Amber+Gate&year=&id=999")).build(),
                    HttpResponse.BodyHandlers.ofString(),
                ).statusCode()
                assertEquals(302, status)

                val deadline2 = System.currentTimeMillis() + 5_000
                var finalTitle: String? = null
                while (System.currentTimeMillis() < deadline2) {
                    finalTitle = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single().displayTitle
                    if (finalTitle == "Chosen Title") break
                    Thread.sleep(50)
                }
                assertEquals("Chosen Title", finalTitle, "Fix match save must requeue prefetch without a manual rescan")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun sectionQ_small3_backgroundPrefetchRetriesFailed429OnceAtEndOfPass() {
        val searchHits = AtomicInteger(0)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                when (ex.requestURI.path) {
                    "/3/search/movie" -> {
                        val n = searchHits.incrementAndGet()
                        if (n <= 3) {
                            ex.responseHeaders.add("Retry-After", "0")
                            ex.sendResponseHeaders(429, -1)
                            ex.responseBody.close()
                            return@createContext
                        }
                        val body = """{"results":[{"id":777,"title":"Retry Dawn","release_date":"2025-01-01","overview":"Retried."}]}""".toByteArray()
                        ex.responseHeaders.add("Content-Type", "application/json")
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    "/3/movie/777" -> {
                        val body = """{"id":777,"title":"Retry Dawn","overview":"Retried."}""".toByteArray()
                        ex.responseHeaders.add("Content-Type", "application/json")
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    else -> {
                        ex.sendResponseHeaders(404, -1)
                        ex.responseBody.close()
                    }
                }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Retry Dawn (2025).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))

                val deadline = System.currentTimeMillis() + 5_000
                var title: String? = null
                while (System.currentTimeMillis() < deadline) {
                    title = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single().displayTitle
                    if (title == "Retry Dawn") break
                    Thread.sleep(50)
                }
                assertEquals("Retry Dawn", title, "background prefetch must retry failed 429 once at end of pass")
                assertTrue(searchHits.get() >= 4, "expected initial 3x 429 plus end-of-pass retry, got ${searchHits.get()}")
            }
        } finally {
            fake.stop(0)
        }
    }

    private class Rig(val s: TestServer, val asked: CopyOnWriteArrayList<String>, val media: java.nio.file.Path, val lib: Long)
    private fun rig(n: Int, answer: (String) -> Pair<Int, String?>, block: (Rig) -> Unit) {
        val asked = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = java.util.concurrent.Executors.newCachedThreadPool()
            createContext("/") { ex ->
                asked += ex.requestURI.path
                val (code, text) = answer(ex.requestURI.path)
                val body = text?.toByteArray()
                ex.sendResponseHeaders(code, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder(*(1..n).map { k -> "Shadow Cipher/Season 01/Shadow.Cipher.S01E0$k.mkv" to (100 + k) }.toTypedArray())
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                block(Rig(s, asked, media, lib.id))
            }
        } finally { fake.stop(0) }
    }
    private fun Rig.items() = s.send("${ApiV1.ITEMS}?library=$lib").body().decode<ItemList>().items.sortedBy { it.episode }
    private val one = """{"total_pages":1,"results":[{"id":612,"name":"Shadow Cipher","original_language":"en"}]}"""

    @Test fun proofUnsureSeriesAsksOnceNotPerEpisode() = rig(8, { p -> when (p) {
        "/3/search/tv" -> 200 to """{"total_pages":3,"results":[{"id":1,"name":"Shadow Cipher","original_language":"tr"},{"id":2,"name":"Shadow Cipher","original_language":"ko"}]}"""
        else -> 404 to null
    } }) { r -> Thread.sleep(4000)
        val n = r.asked.count { it == "/3/search/tv" }; println("PROOF unsure searches=$n for 8 episodes"); assertTrue(n <= 3, "searches: $n") }

    @Test fun proofUnknownSeasonAsksOnce() = rig(6, { p -> when (p) {
        "/3/search/tv" -> 200 to one
        "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher","poster_path":"/x.jpg"}"""
        else -> 404 to null
    } }) { r -> Thread.sleep(4000)
        val n = r.asked.count { it == "/3/tv/612/season/1" }; val img = r.asked.count { it.endsWith("/x.jpg") }
        println("PROOF 404 season requests=$n, image requests=$img"); assertEquals(1, n) }

    @Test fun proofRunningSeasonGetsNewEpisodeName() {
        val known = AtomicInteger(1)
        rig(1, { p -> when (p) {
            "/3/search/tv" -> 200 to one
            "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher"}"""
            "/3/tv/612/season/1" -> 200 to """{"episodes":[${(1..known.get()).joinToString(",") { """{"episode_number":$it,"name":"Chapter $it"}""" }}]}"""
            else -> 404 to null
        } }) { r ->
            val t = System.currentTimeMillis() + 5000
            while (r.items().any { it.displayTitle == null } && System.currentTimeMillis() < t) Thread.sleep(100)
            assertEquals(listOf<String?>("Chapter 1"), r.items().map { it.displayTitle })
            known.set(2)
            Files.write(r.media.resolve("Shadow Cipher/Season 01/Shadow.Cipher.S01E02.mkv"), ByteArray(222))
            runBlocking { r.s.server.libraries.scan(r.lib) }
            Thread.sleep(3000)
            println("PROOF running season: ${r.items().map { it.displayTitle }} season requests=${r.asked.count { it.endsWith("season/1") }}")
            assertEquals(listOf<String?>("Chapter 1", "Chapter 2"), r.items().map { it.displayTitle })
        }
    }

    @Test fun proofSeasonFailedOnceIsTriedAgain() {
        val hits = AtomicInteger(0)
        rig(1, { p -> when (p) {
            "/3/search/tv" -> 200 to one
            "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher"}"""
            "/3/tv/612/season/1" -> if (hits.incrementAndGet() == 1) 503 to null else 200 to """{"episodes":[{"episode_number":1,"name":"Chapter 1"}]}"""
            else -> 404 to null
        } }) { r -> Thread.sleep(4000)
            println("PROOF season failed once: names=${r.items().map { it.displayTitle }} hits=${hits.get()}")
            assertEquals(listOf<String?>("Chapter 1"), r.items().map { it.displayTitle }) }
    }

    @Test fun proofBrokenSeasonAnswerDoesNotHangOthers() = rig(4, { p -> when (p) {
        "/3/search/tv" -> 200 to one
        "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher"}"""
        "/3/tv/612/season/1" -> { Thread.sleep(700); 200 to "<html>blocked</html>" }
        else -> 404 to null
    } }) { r ->
        val ids = r.items().map { it.id }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val all = ids.map { id -> pool.submit<Int> { r.s.send(DetailsApi.details(id)).statusCode() } }
        val done = all.map { runCatching { it.get(12, TimeUnit.SECONDS) }.getOrNull() }
        println("PROOF broken answer: statuses=$done"); pool.shutdownNow()
        assertTrue(done.none { it == null }, "hanging requests: $done")
    }

    /** Three new episodes of a running season, opened at the same moment (the season page asks for all cards at once). */
    @Test fun claudeNewEpisodesOpenedTogetherAllGetNames() {
        val known = AtomicInteger(1)
        rig(1, { p -> when (p) {
            "/3/search/tv" -> 200 to one
            "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher"}"""
            "/3/tv/612/season/1" -> { Thread.sleep(400); 200 to """{"episodes":[${(1..known.get()).joinToString(",") { """{"episode_number":$it,"name":"Chapter $it"}""" }}]}""" }
            else -> 404 to null
        } }) { r ->
            val t = System.currentTimeMillis() + 6000
            while (r.items().any { it.displayTitle == null } && System.currentTimeMillis() < t) Thread.sleep(100)
            assertEquals(listOf<String?>("Chapter 1"), r.items().map { it.displayTitle })
            known.set(4)
            for (e in 2..4) Files.write(r.media.resolve("Shadow Cipher/Season 01/Shadow.Cipher.S01E0$e.mkv"), ByteArray(220 + e))
            runBlocking { r.s.server.libraries.scan(r.lib) }
            val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
            r.items().map { it.id }.map { id -> pool.submit<Int> { r.s.send(DetailsApi.details(id)).statusCode() } }.forEach { it.get(12, TimeUnit.SECONDS) }
            pool.shutdown(); Thread.sleep(3000)
            println("PROOF opened together: ${r.items().map { it.displayTitle }} season requests=${r.asked.count { it.endsWith("season/1") }}")
            assertEquals(listOf<String?>("Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4"), r.items().map { it.displayTitle })
        }
    }

    @Test fun sectionS_failedSeasonRefreshReturnsDayAndRetries() {
        val known = AtomicInteger(1)
        val hits = AtomicInteger(0)
        rig(1, { p -> when (p) {
            "/3/search/tv" -> 200 to one
            "/3/tv/612" -> 200 to """{"id":612,"name":"Shadow Cipher"}"""
            "/3/tv/612/season/1" -> when (hits.incrementAndGet()) {
                2 -> 503 to null
                else -> 200 to """{"episodes":[${(1..known.get()).joinToString(",") { """{"episode_number":$it,"name":"Chapter $it"}""" }}]}"""
            }
            else -> 404 to null
        } }) { r ->
            val t1 = System.currentTimeMillis() + 6000
            while (r.items().any { it.displayTitle == null } && System.currentTimeMillis() < t1) Thread.sleep(100)
            assertEquals(listOf<String?>("Chapter 1"), r.items().map { it.displayTitle })
            known.set(2)
            Files.write(r.media.resolve("Shadow Cipher/Season 01/Shadow.Cipher.S01E02.mkv"), ByteArray(222))
            runBlocking { r.s.server.libraries.scan(r.lib) }
            val t2 = System.currentTimeMillis() + 8000
            while (r.items().any { it.displayTitle == null } && System.currentTimeMillis() < t2) Thread.sleep(100)
            println("PROOF failed refresh retry: ${r.items().map { it.displayTitle }} hits=${hits.get()}")
            assertEquals(listOf<String?>("Chapter 1", "Chapter 2"), r.items().map { it.displayTitle })
            assertEquals(3, hits.get())
        }
    }

    // ---- Page 59 B2–B5: rough multi-season series, close movie names, first-key auto-enable -------

    @Test fun b2_multiSeasonRoughEpisodeCountPicksFamousOlderShow() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[
                        {"id":9101,"name":"Stranded Isle","original_language":"en","first_air_date":"2004-09-22","vote_count":4500,"popularity":120.0,"overview":"Classic island mystery."},
                        {"id":9102,"name":"Stranded Isle","original_language":"en","first_air_date":"2025-01-10","vote_count":12,"popularity":4.0,"overview":"Obscure 2025 remake."},
                        {"id":9103,"name":"Stranded Isle","original_language":"en","first_air_date":"2023-05-04","vote_count":8,"popularity":3.0,"overview":"Mini series 2023."},
                        {"id":9104,"name":"Stranded Isle","original_language":"en","first_air_date":"2021-08-12","vote_count":5,"popularity":2.0,"overview":"Short 2021 series."}
                    ]}"""
                    "/3/tv/9101" -> """{"id":9101,"name":"Stranded Isle","number_of_seasons":6,"number_of_episodes":121,"seasons":[{"season_number":1,"episode_count":25},{"season_number":2,"episode_count":24},{"season_number":3,"episode_count":23},{"season_number":4,"episode_count":14},{"season_number":5,"episode_count":17},{"season_number":6,"episode_count":18}],"overview":"Classic island mystery."}"""
                    "/3/tv/9102" -> """{"id":9102,"name":"Stranded Isle","number_of_seasons":1,"number_of_episodes":6,"seasons":[{"season_number":1,"episode_count":6}],"overview":"Obscure 2025 remake."}"""
                    "/3/tv/9103" -> """{"id":9103,"name":"Stranded Isle","number_of_seasons":1,"number_of_episodes":8,"seasons":[{"season_number":1,"episode_count":8}],"overview":"Mini series 2023."}"""
                    "/3/tv/9104" -> """{"id":9104,"name":"Stranded Isle","number_of_seasons":1,"number_of_episodes":10,"seasons":[{"season_number":1,"episode_count":10}],"overview":"Short 2021 series."}"""
                    "/3/tv/9101/season/1" -> """{"episodes":[{"episode_number":1,"name":"Pilot Part 1","overview":"Wake up on the shore."}]}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                // 119 local episodes across 6 seasons (classic 2004 show has 6 seasons / 121 episodes).
                val files = buildList {
                    for (season in 1..6) {
                        val epsInSeason = if (season == 6) 19 else 20
                        for (ep in 1..epsInSeason) {
                            add("Stranded Isle/Season 0$season/Stranded Isle S0${season}E${ep.toString().padStart(2, '0')}.mkv" to (100 + season * 30 + ep))
                        }
                    }
                }.toTypedArray()
                val media = mediaFolder(*files)
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val ep1 = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single { it.season == 1 && it.episode == 1 }
                val details = s.send(DetailsApi.details(ep1.id)).body().decode<ItemDetails>()
                assertEquals("Pilot Part 1", details.title)
                assertEquals("Wake up on the shore.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun b2_twoCloseMatchedSeriesStayNotSure() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/tv" -> """{"total_pages":1,"results":[
                        {"id":9201,"name":"Twin Horizon","original_language":"en","first_air_date":"2024-02-01","vote_count":200,"popularity":20.0,"overview":"Show A."},
                        {"id":9202,"name":"Twin Horizon","original_language":"en","first_air_date":"2025-02-01","vote_count":250,"popularity":22.0,"overview":"Show B."}
                    ]}"""
                    "/3/tv/9201" -> """{"id":9201,"name":"Twin Horizon","number_of_seasons":6,"number_of_episodes":120,"overview":"Show A."}"""
                    "/3/tv/9202" -> """{"id":9202,"name":"Twin Horizon","number_of_seasons":6,"number_of_episodes":120,"overview":"Show B."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val files = buildList {
                    for (season in 1..6) {
                        for (ep in 1..20) {
                            add("Twin Horizon/Season 0$season/Twin Horizon S0${season}E${ep.toString().padStart(2, '0')}.mkv" to (100 + ep))
                        }
                    }
                }.toTypedArray()
                val media = mediaFolder(*files)
                val lib = runBlocking { s.server.ensureLibrary("Shows", LibraryKind.SHOWS, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val ep1 = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.first { it.season == 1 && it.episode == 1 }
                val details = s.send(DetailsApi.details(ep1.id)).body().decode<ItemDetails>()
                assertNull(details.plot, "close tied series must stay Not sure")
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun b3_closeNameStripsHyphenTagAndMatchesDoubledVowelWithYear() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val body = when {
                    ex.requestURI.path == "/3/search/movie" && "Kiran+Mahal+House+No+47" in q && "KM47" !in q ->
                        """{"results":[{"id":9301,"title":"Kiraan Mahal House No 47","original_title":"Kiraan Mahal House No 47","release_date":"2026-10-30","original_language":"te","overview":"Family mystery at house 47."}]}"""
                    ex.requestURI.path == "/3/search/movie" -> """{"results":[]}"""
                    ex.requestURI.path == "/3/movie/9301" ->
                        """{"id":9301,"title":"Kiraan Mahal House No 47","release_date":"2026-10-30","original_language":"te","overview":"Family mystery at house 47."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("te", "hi") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Kiran Mahal House No 47-KM47 (2026).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Kiraan Mahal House No 47", details.title)
                assertEquals("Family mystery at house 47.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun b3_closeNameStripsLeadingTheAndMatchesSubtitleWithYear() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val body = when {
                    ex.requestURI.path == "/3/search/movie" && "query=Kvaan" in q ->
                        """{"results":[{"id":9302,"title":"Kvaan: Forest Dawn","original_title":"Kvaan: Forest Dawn","release_date":"2026-05-01","original_language":"hi","overview":"Journey through the mist."}]}"""
                    ex.requestURI.path == "/3/search/movie" -> """{"results":[]}"""
                    ex.requestURI.path == "/3/movie/9302" ->
                        """{"id":9302,"title":"Kvaan: Forest Dawn","release_date":"2026-05-01","original_language":"hi","overview":"Journey through the mist."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("hi") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("The Kvaan (2026).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Kvaan: Forest Dawn", details.title)
                assertEquals("Journey through the mist.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
    }

    @Test fun b3_shortOrUndatedOrContradictingLanguageCloseNameStaysNotSure() {
        val candidate = ApiV1.json.parseToJsonElement(
            """{"id":9303,"title":"Kiraan Mahal House No 47","release_date":"2026-10-30","original_language":"fr"}""",
        ).jsonObject
        val wrongYear = ApiV1.json.parseToJsonElement(
            """{"id":9304,"title":"Kiraan Mahal House No 47","release_date":"2015-10-30","original_language":"hi"}""",
        ).jsonObject
        val loveStory = ApiV1.json.parseToJsonElement(
            """{"id":9305,"title":"Love Story","release_date":"2026-01-01","original_language":"en"}""",
        ).jsonObject
        // Undated generic name never close-matches.
        assertTrue(closeMovieCandidates(listOf(loveStory), listOf("Love"), listOf("en"), year = null).isEmpty())
        assertFalse(isCloseTitleMatch("Love", "Love Story"))
        // Wrong year (>1 year away) rejected.
        assertTrue(closeMovieCandidates(listOf(wrongYear), listOf("Kiran Mahal House No 47"), listOf("hi"), year = 2026).isEmpty())
        // Contradicting language rejected.
        assertTrue(closeMovieCandidates(listOf(candidate), listOf("Kiran Mahal House No 47"), listOf("hi"), year = 2026).isEmpty())
        // Sequel suffixes are never stripped.
        assertTrue(fallbackSearchQueries("Frontier - 2").isEmpty())
        assertTrue(fallbackSearchQueries("Frontier - II").isEmpty())
    }

    @Test fun b4_savingFirstKeyViaHtmlFormAutoEnablesTmdbAndShowsStatus() {
        TestServer(plugins = listOf(TmdbPlugin())).use { s ->
            s.setupOwner()
            val firstGet = s.send("/plugins/tmdb")
            assertEquals(200, firstGet.statusCode())
            val csrf = Regex("name=csrf value=\"([^\"]+)\"").find(firstGet.body())!!.groupValues[1]
            val cookie = firstGet.headers().allValues("set-cookie").first { it.startsWith("sf_csrf") }.substringBefore(';')

            fun post(form: String) = s.http.send(
                HttpRequest.newBuilder(URI("${s.base}/plugins/tmdb"))
                    .header("Authorization", "Bearer ${s.token}")
                    .header("Cookie", cookie)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("csrf=$csrf&$form"))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

            // First key entered WITHOUT ticking "Use TMDB" -> auto-enabled + explanatory status.
            assertEquals(302, post("key=first-demo-key&language=en-US").statusCode())
            val settingsAfterFirst = s.send(TmdbApi.SETTINGS).body().decode<TmdbSettings>()
            assertTrue(settingsAfterFirst.enabled, "first key save must turn TMDB on")
            assertTrue(settingsAfterFirst.hasKey)
            val savedOnPage = s.send("/plugins/tmdb?saved").body()
            assertTrue("On. Names and posters are being fetched." in savedOnPage, savedOnPage)

            // Owner explicitly turns TMDB off later (empty key, checkbox omitted) -> stays off + plain "Saved."
            assertEquals(302, post("key=&language=en-US").statusCode())
            val settingsAfterOff = s.send(TmdbApi.SETTINGS).body().decode<TmdbSettings>()
            assertFalse(settingsAfterOff.enabled, "turning TMDB off later must be respected")
            assertTrue(settingsAfterOff.hasKey)
            val savedOffPage = s.send("/plugins/tmdb?saved").body()
            assertTrue("On. Names and posters are being fetched." !in savedOffPage, savedOffPage)
            assertTrue("Saved." in savedOffPage, savedOffPage)
        }
    }

    @Test fun review59_oldVersionCachedUnsureIsRetriedImmediately() {
        val searchHits = AtomicInteger(0)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> {
                        searchHits.incrementAndGet()
                        """{"results":[{"id":9501,"title":"Amber Ridge","original_title":"Amber Ridge","release_date":"2025-04-01","original_language":"en","overview":"Now found."}]}"""
                    }
                    "/3/movie/9501" ->
                        """{"id":9501,"title":"Amber Ridge","release_date":"2025-04-01","original_language":"en","overview":"Now found."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        val dir = Files.createTempDirectory("tmdb-old-unsure")
        try {
            // Seed settings and an old-version unsure cache file BEFORE opening the server (simulates an upgrade restart).
            val pluginDir = dir.resolve("plugins/tmdb").also { Files.createDirectories(it) }
            val cacheDir = pluginDir.resolve("cache").also { Files.createDirectories(it) }
            Files.writeString(pluginDir.resolve("settings.json"), """{"enabled":true,"apiKey":"test-key","language":"en-US"}""")
            val sha = java.security.MessageDigest.getInstance("SHA-256")
                .digest("movie4|Amber Ridge|2025|en-US".toByteArray())
                .joinToString("") { "%02x".format(it) }
            Files.writeString(cacheDir.resolve("$sha.json"), """{"unsure":true}""")

            TestServer(dataDir = dir, plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("en") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Amber Ridge (2025).mp4" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Amber Ridge", details.title, "old-version unsure cache must be re-searched immediately")
                assertEquals("Now found.", details.plot)
                assertTrue(searchHits.get() >= 1, "expected at least 1 search hit, got ${searchHits.get()}")
            }
        } finally {
            fake.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun review59_fiveLetterDoubledVowelExactYearMatchesSubtitle() {
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val body = when {
                    ex.requestURI.path == "/3/search/movie" && ("query=Kvaan" in q || "query=Kvan" in q) ->
                        """{"results":[{"id":9502,"title":"Kvan: Forest Dawn","original_title":"Kvan: Forest Dawn","release_date":"2026-05-01","original_language":"hi","overview":"Single exact-year hit."}]}"""
                    ex.requestURI.path == "/3/search/movie" -> """{"results":[]}"""
                    ex.requestURI.path == "/3/movie/9502" ->
                        """{"id":9502,"title":"Kvan: Forest Dawn","release_date":"2026-05-01","original_language":"hi","overview":"Single exact-year hit."}"""
                    else -> null
                }?.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        try {
            TestServer(plugins = listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null) { listOf("hi") })).use { s ->
                s.setupOwner()
                val media = mediaFolder("Kvaan (2026).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key")))
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Kvan: Forest Dawn", details.title)
                assertEquals("Single exact-year hit.", details.plot)
            }
        } finally {
            fake.stop(0)
        }
        // Safety: off-by-1 year or two candidates must stay Not sure.
        val offYear = ApiV1.json.parseToJsonElement("""{"id":9503,"title":"Kvan: Forest Dawn","release_date":"2025-05-01","original_language":"hi"}""").jsonObject
        val exactA = ApiV1.json.parseToJsonElement("""{"id":9504,"title":"Kvan: Forest Dawn","release_date":"2026-05-01","original_language":"hi"}""").jsonObject
        val exactB = ApiV1.json.parseToJsonElement("""{"id":9505,"title":"Kvan: Winter Dusk","release_date":"2026-09-01","original_language":"hi"}""").jsonObject
        assertTrue(closeMovieCandidates(listOf(offYear), listOf("Kvaan"), listOf("hi"), year = 2026).isEmpty())
        assertTrue(closeMovieCandidates(listOf(exactA, exactB), listOf("Kvaan"), listOf("hi"), year = 2026).isEmpty())
    }

    @Test fun part2_cachedFieldsReturnedOnItemsWithoutNetworkOrProbe() {
        val httpHits = AtomicInteger(0)
        val probeCalls = AtomicInteger(0)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                httpHits.incrementAndGet()
                ex.sendResponseHeaders(500, -1)
                ex.responseBody.close()
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        val dir = Files.createTempDirectory("tmdb-part2-cache")
        val durationPlugin = object : com.ks.streamflix.server.plugin.ServerPlugin {
            override val id = "fake-duration"
            override fun install(context: com.ks.streamflix.server.plugin.PluginContext) {
                context.setCachedDurationProvider { _, _ -> 8_460_000L }
            }
        }
        try {
            val pluginDir = dir.resolve("plugins/tmdb").also { Files.createDirectories(it) }
            val cacheDir = pluginDir.resolve("cache").also { Files.createDirectories(it) }
            Files.writeString(pluginDir.resolve("settings.json"), """{"enabled":true,"apiKey":"secret-test-key","language":"en-US"}""")
            val sha = java.security.MessageDigest.getInstance("SHA-256")
                .digest("movie4|Harbor Light|2026|en-US".toByteArray())
                .joinToString("") { "%02x".format(it) }
            val longPlot = "A   stormy night\nover the quiet harbor reveals a forgotten diary hidden deep beneath the lighthouse floor for over fifty years and changes everyone."
            Files.writeString(
                cacheDir.resolve("$sha.json"),
                """{"details":{"title":"Harbor Light","plot":"${longPlot.replace("\n", "\\n")}","genres":["Drama","Action","Thriller","Mystery"],"rating":6.3},"matcherVersion":10}""",
            )
            val tmdb = TmdbPlugin(
                apiBase = "$base/3",
                imageBase = "$base/t/p",
                fallbackApiBase = null,
                fileDurationMs = { probeCalls.incrementAndGet(); 999L },
                audioLanguages = { emptyList() },
            )
            TestServer(dataDir = dir, plugins = listOf(tmdb, durationPlugin)).use { s ->
                s.setupOwner()
                val media = mediaFolder("Harbor Light (2026).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }

                val listed = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                assertEquals("Harbor Light", listed.displayTitle)
                assertEquals(8_460_000L, listed.durationMs)
                assertEquals(6.3, listed.rating)
                assertEquals(listOf("Drama", "Action"), listed.genres)
                val plot = requireNotNull(listed.plotLine)
                assertTrue(plot.length <= 120, "plotLine must be <= 120 chars, got ${plot.length}: $plot")
                assertTrue(plot.endsWith("…"), "truncated plotLine should end with ellipsis: $plot")
                assertFalse("\n" in plot || "  " in plot, "plotLine must normalize whitespace: $plot")

                val single = s.send(ApiV1.item(listed.id)).body().decode<com.ks.streamflix.api.Item>()
                assertEquals(listed, single)
                assertEquals(0, httpHits.get(), "GET /items must make 0 TMDB HTTP calls")
                assertEquals(0, probeCalls.get(), "GET /items must make 0 ffprobe calls")
            }
        } finally {
            fake.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun part2_imageEndpointEmitsXKsImageSourceHeader() {
        val posterBytes = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(120, 180, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val posterFile = Files.createTempFile("frame-poster-", ".jpg").also { Files.write(it, posterBytes) }
        val framePlugin = object : com.ks.streamflix.server.plugin.ServerPlugin {
            override val id = "frame-posters"
            override fun install(context: com.ks.streamflix.server.plugin.PluginContext) {
                context.addMetadataProvider(object : com.ks.streamflix.server.details.MetadataProvider {
                    override val id = "frame-posters"
                    override val priority = 50
                    override suspend fun details(item: com.ks.streamflix.api.Item, file: java.nio.file.Path) = null
                    override suspend fun image(item: com.ks.streamflix.api.Item, file: java.nio.file.Path, kind: ImageKind) =
                        if (kind == ImageKind.POSTER) posterFile else null
                })
            }
        }
        try {
            TestServer(plugins = listOf(framePlugin)).use { s ->
                s.setupOwner()
                val media = mediaFolder("Coral Dawn (2025).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()
                val response = s.bytes(DetailsApi.image(item.id, ImageKind.POSTER, 240))
                assertEquals(200, response.statusCode())
                assertEquals("frame-posters", response.headers().firstValue("X-KS-Image-Source").orElse(null))
            }
        } finally {
            Files.deleteIfExists(posterFile)
        }
    }

    @Test fun part2_s4FetchFailureWarningOmitsApiKeyAndFilePath() {
        val secretKey = "SUPER_SECRET_TMDB_KEY_987654"
        val secretPath = "/Users/private-owner/Movies/HiddenFilm.mkv"
        val item = com.ks.streamflix.api.Item(
            id = 42L,
            libraryId = 1L,
            kind = com.ks.streamflix.api.ItemKind.MOVIE,
            title = "Quiet Harbor",
            year = 2026,
            size = 1000L,
            container = "mkv",
        )
        val msg = formatFetchFailureWarning(
            item,
            java.io.IOException("Failed GET https://api.tmdb.org/3/search/movie?api_key=$secretKey for $secretPath"),
        )
        assertTrue("42" in msg && "MOVIE" in msg && "IOException" in msg, msg)
        assertFalse(secretKey in msg, "warning log must never leak API key: $msg")
        assertFalse(secretPath in msg, "warning log must never leak file path: $msg")
    }

    @Test fun r7_builtInKeyPriorityPrivacyAndUserDisable() {
        val seenKeys = CopyOnWriteArrayList<String>()
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val q = ex.requestURI.query.orEmpty()
                Regex("""api_key=([^&]+)""").find(q)?.groupValues?.get(1)?.let { seenKeys += it }
                val body = when (ex.requestURI.path) {
                    "/3/search/movie" -> """{"results":[{"id":501,"title":"Lantern Cove","release_date":"2025-01-01","poster_path":"/cove.jpg","overview":"Built-in hit"}]}"""
                    "/3/movie/501" -> """{"id":501,"title":"Lantern Cove","release_date":"2025-01-01","poster_path":"/cove.jpg","overview":"Built-in hit"}"""
                    else -> null
                }?.toByteArray()
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        val builtIn = "builtin-test-token-r7"
        val ownerKey = "owner-override-token-r7"
        val data = Files.createTempDirectory("sf-tmdb-r7")
        try {
            var capturedCore: com.ks.streamflix.server.plugin.Core? = null
            val coreSpy = object : com.ks.streamflix.server.plugin.ServerPlugin {
                override val id = "core-spy"
                override fun install(context: com.ks.streamflix.server.plugin.PluginContext) { capturedCore = context.core }
            }
            val plugin = TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, builtInApiKey = builtIn, audioLanguages = { emptyList() })
            TestServer(data, listOf(plugin, coreSpy)).use { s ->
                s.setupOwner()
                val media = mediaFolder("Lantern Cove (2025).mkv" to 100)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val item = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items.single()

                // (a) Active out of the box with built-in key; no user key saved
                val settingsResp = s.send(TmdbApi.SETTINGS).body()
                assertFalse(builtIn in settingsResp, "built-in key must never appear in API response")
                val initial = settingsResp.decode<TmdbSettings>()
                assertTrue(initial.enabled)
                assertFalse(initial.hasKey)
                assertTrue(requireNotNull(capturedCore).dashboardNotices.mapNotNull { it(com.ks.streamflix.server.lang.Language.ENGLISH) }.isEmpty())

                val details = s.send(DetailsApi.details(item.id)).body().decode<ItemDetails>()
                assertEquals("Built-in hit", details.plot)
                assertTrue(seenKeys.contains(builtIn))

                // (d) Never in HTML, settings.json, or storedData backup
                val pageHtml = s.send("/plugins/tmdb").body()
                val matchesHtml = s.send("/plugins/tmdb/matches").body()
                assertFalse(builtIn in pageHtml, "built-in key must never appear in /plugins/tmdb")
                assertFalse(builtIn in matchesHtml, "built-in key must never appear in /plugins/tmdb/matches")
                val settingsFile = data.resolve("plugins/tmdb/settings.json")
                if (Files.exists(settingsFile)) assertFalse(builtIn in settingsFile.readText())
                val stored = plugin.storedData(data.resolve("plugins/tmdb"), null).settings.first().read(true)?.decodeToString().orEmpty()
                assertFalse(builtIn in stored, "built-in key must never enter backup")

                // (c) Turning TMDB off sets userDisabled and stops requests
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(enabled = false)))
                val disabledSettings = s.send(TmdbApi.SETTINGS).body().decode<TmdbSettings>()
                assertFalse(disabledSettings.enabled)
                assertTrue("userDisabled" in settingsFile.readText())

                // (b) Owner key overrides built-in key
                seenKeys.clear()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(enabled = true, apiKey = ownerKey)))
                val overridePage = s.send("/plugins/tmdb/match?kind=movie&title=Lantern+Cove&year=2025")
                assertEquals(200, overridePage.statusCode())
                assertTrue(seenKeys.contains(ownerKey), "owner key should override built-in key: $seenKeys")
                assertFalse(seenKeys.contains(builtIn), "built-in key must not be used when owner key is set")
            }
        } finally {
            fake.stop(0)
            data.toFile().deleteRecursively()
        }
    }

    @Test fun r7_noKeyNoticeCoverageRetryAndOld1120MissCacheInvalidation() {
        val searchHits = AtomicInteger(0)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val path = ex.requestURI.path
                val q = ex.requestURI.query.orEmpty()
                val body = when {
                    path == "/3/search/movie" -> {
                        searchHits.incrementAndGet()
                        when {
                            "Harbor" in q -> """{"results":[{"id":601,"title":"Harbor Light","release_date":"2024-01-01","poster_path":"/harbor.jpg","overview":"Found now"}]}"""
                            else -> """{"results":[]}"""
                        }
                    }
                    path == "/3/movie/601" -> """{"id":601,"title":"Harbor Light","release_date":"2024-01-01","poster_path":"/harbor.jpg","overview":"Found now"}"""
                    else -> null
                }?.toByteArray()
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        val data = Files.createTempDirectory("sf-tmdb-r7-miss")
        try {
            // 1. No key -> dashboard notice in EN & HI pointing to /plugins/tmdb
            var capturedCore: com.ks.streamflix.server.plugin.Core? = null
            val coreSpy = object : com.ks.streamflix.server.plugin.ServerPlugin {
                override val id = "core-spy"
                override fun install(context: com.ks.streamflix.server.plugin.PluginContext) { capturedCore = context.core }
            }
            TestServer(data, listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, builtInApiKey = null, audioLanguages = { emptyList() }), coreSpy)).use { s ->
                s.setupOwner()
                val enNotice = requireNotNull(capturedCore).dashboardNotices.mapNotNull { it(com.ks.streamflix.server.lang.Language.ENGLISH) }.single()
                assertEquals("Posters are off: no TMDB key", enNotice.text)
                assertEquals("/plugins/tmdb", enNotice.actionPath)
                val hiNotice = requireNotNull(capturedCore).dashboardNotices.mapNotNull { it(com.ks.streamflix.server.lang.Language.HINDI) }.single()
                assertEquals("पोस्टर बंद हैं: कोई TMDB कुंजी नहीं", hiNotice.text)

                val media = mediaFolder("Harbor Light (2024).mkv" to 100, "Quiet Pier (2023).mkv" to 100, "Quiet Pier (2023)-poster.jpg" to 50)
                val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()).also { s.server.libraries.scan(it.id) } }
                val items = s.send("${ApiV1.ITEMS}?library=${lib.id}").body().decode<ItemList>().items
                val harbor = items.single { it.title == "Harbor Light" }

                // Seed a 1.12.0 "nothing found" cache file (no matcherVersion, fresh mtime)
                val cacheDir = data.resolve("plugins/tmdb/cache").also { Files.createDirectories(it) }
                val keyStr = "movie4|Harbor Light|2024|en-US"
                val shaHex = java.security.MessageDigest.getInstance("SHA-256").digest(keyStr.toByteArray()).joinToString("") { "%02x".format(it) }
                Files.writeString(cacheDir.resolve("$shaHex.json"), "{}")

                // Coverage before key/fetch: Quiet Pier has local poster, Harbor Light does not
                val beforeSettingsHtml = s.send("/plugins/tmdb").body()
                assertTrue("1 with poster · 1 without poster" in beforeSettingsHtml, beforeSettingsHtml)
                val beforeMatchesResp = s.send("/plugins/tmdb/matches")
                val beforeMatchesHtml = beforeMatchesResp.body()
                assertTrue("1 with poster · 1 without poster" in beforeMatchesHtml, beforeMatchesHtml)
                assertTrue("Search again" in beforeMatchesHtml, beforeMatchesHtml)
                assertTrue("Choose the right film" in beforeMatchesHtml, beforeMatchesHtml)
                assertTrue("name=csrf" in beforeMatchesHtml, "retry form must include CSRF token: $beforeMatchesHtml")
                val csrf = Regex("name=csrf value=\"([^\"]+)\"").find(beforeMatchesHtml)!!.groupValues[1]
                val cookie = beforeMatchesResp.headers().allValues("set-cookie").first { it.startsWith("sf_csrf") }.substringBefore(';')

                // Turn on with a key: old 1.12.0 miss cache MUST be invalidated and re-queried immediately
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key-r7")))
                assertTrue(requireNotNull(capturedCore).dashboardNotices.mapNotNull { it(com.ks.streamflix.server.lang.Language.ENGLISH) }.isEmpty())
                val details = s.send(DetailsApi.details(harbor.id)).body().decode<ItemDetails>()
                assertEquals("Found now", details.plot)
                assertTrue(searchHits.get() >= 1, "expected 1.12.0 miss cache file to be re-queried")

                // CSRF-protected POST /plugins/tmdb/retry rejects missing CSRF and succeeds with valid CSRF
                fun retry(body: String) = s.http.send(
                    HttpRequest.newBuilder(URI("${s.base}/plugins/tmdb/retry"))
                        .header("Authorization", "Bearer ${s.token}")
                        .header("Cookie", cookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString(),
                ).statusCode()
                assertEquals(403, retry("kind=movie&title=Harbor+Light&year=2024"), "missing CSRF must be rejected")
                assertEquals(302, retry("csrf=$csrf&kind=movie&title=Harbor+Light&year=2024"))
            }
        } finally {
            fake.stop(0)
            data.toFile().deleteRecursively()
        }
    }

    // issue: SF-119
    @Test fun movieAndTvCertificationsAreParsedAndFailedFetchThrowsForIncompleteLookup() {
        val movieJson = ApiV1.json.parseToJsonElement(
            """
            {
              "release_dates": {
                "results": [
                  {"iso_3166_1": "DE", "release_dates": [{"certification": "12", "type": 3}]},
                  {"iso_3166_1": "US", "release_dates": [{"certification": "PG-13", "type": 3}]},
                  {"iso_3166_1": "IN", "release_dates": [{"certification": "", "type": 1}, {"certification": "UA", "type": 3}]}
                ]
              }
            }
            """.trimIndent(),
        ).jsonObject
        assertEquals("UA", parseMovieCertification(movieJson))
        val movieUsOnly = ApiV1.json.parseToJsonElement(
            """{"release_dates":{"results":[{"iso_3166_1":"FR","release_dates":[{"certification":"16","type":3}]},{"iso_3166_1":"US","release_dates":[{"certification":"R","type":3}]}]}}""",
        ).jsonObject
        assertEquals("R", parseMovieCertification(movieUsOnly))
        val movieFallback = ApiV1.json.parseToJsonElement(
            """{"release_dates":{"results":[{"iso_3166_1":"DE","release_dates":[{"certification":"FSK 12","type":3}]}]}}""",
        ).jsonObject
        assertEquals("FSK 12", parseMovieCertification(movieFallback))

        val tvJson = ApiV1.json.parseToJsonElement(
            """{"content_ratings":{"results":[{"iso_3166_1":"US","rating":"TV-14"},{"iso_3166_1":"IN","rating":"U/A 13+"}]}}""",
        ).jsonObject
        assertEquals("U/A 13+", parseTvCertification(tvJson))

        val requests = CopyOnWriteArrayList<String>()
        val failMode = java.util.concurrent.atomic.AtomicBoolean(true)
        val fake = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                val uri = "${ex.requestURI.path}?${ex.requestURI.query.orEmpty()}"
                requests += uri
                if (failMode.get()) {
                    ex.sendResponseHeaders(500, -1)
                    ex.close()
                    return@createContext
                }
                val body = when (ex.requestURI.path) {
                    "/3/movie/42" -> """{"id":42,"title":"Rated Film","release_dates":{"results":[{"iso_3166_1":"IN","release_dates":[{"certification":"A","type":3}]}]}}"""
                    "/3/tv/99" -> """{"id":99,"name":"Rated Show","content_ratings":{"results":[{"iso_3166_1":"US","rating":"TV-MA"}]}}"""
                    "/3/tv/99/season/1" -> """{"episodes":[{"episode_number":1,"name":"Pilot"}]}"""
                    else -> null
                }?.toByteArray()
                ex.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                ex.responseBody.use { if (body != null) it.write(body) }
            }
            start()
        }
        val base = "http://127.0.0.1:${fake.address.port}"
        val data = Files.createTempDirectory("sf-tmdb-cert")
        try {
            var capturedCore: com.ks.streamflix.server.plugin.Core? = null
            val spy = object : com.ks.streamflix.server.plugin.ServerPlugin {
                override val id = "cert-spy"
                override fun install(context: com.ks.streamflix.server.plugin.PluginContext) { capturedCore = context.core }
            }
            TestServer(data, listOf(TmdbPlugin("$base/3", "$base/t/p", fallbackApiBase = null, builtInApiKey = null, audioLanguages = { emptyList() }), spy)).use { s ->
                s.setupOwner()
                s.send(TmdbApi.SETTINGS, "PUT", ApiV1.json.encodeToString(TmdbSettingsUpdate(true, "test-key-cert")))
                val movies = mediaFolder("Rated Film (2025) [tmdbid-42].mkv" to 100)
                val shows = mediaFolder("Rated Show [tmdbid-99]/Rated Show S01E01.mkv" to 100)
                val (mLib, sLib) = runBlocking {
                    listOf(
                        s.server.ensureLibrary("Movies", LibraryKind.MOVIES, movies.toString()),
                        s.server.ensureLibrary("Shows", LibraryKind.SHOWS, shows.toString()),
                    ).onEach { s.server.libraries.scan(it.id) }
                }
                val movieItem = s.send("${ApiV1.ITEMS}?library=${mLib.id}").body().decode<ItemList>().items.single()
                val epItem = s.send("${ApiV1.ITEMS}?library=${sLib.id}").body().decode<ItemList>().items.single()

                // While TMDB fails, itemCertification reports complete = false
                val failedLookup = runBlocking { requireNotNull(capturedCore).itemCertification(movieItem) }
                assertFalse(failedLookup.complete, "active TMDB failure must mark certification lookup incomplete")
                assertNull(failedLookup.certification)

                // Once TMDB recovers, movie and TV certifications are requested via append_to_response and parsed
                failMode.set(false)
                val movieLookup = runBlocking { requireNotNull(capturedCore).itemCertification(movieItem) }
                assertTrue(movieLookup.complete)
                assertEquals("A", movieLookup.certification)
                val tvLookup = runBlocking { requireNotNull(capturedCore).itemCertification(epItem) }
                assertTrue(tvLookup.complete)
                assertEquals("TV-MA", tvLookup.certification)

                assertTrue(requests.any { "/3/movie/42" in it && "release_dates" in it }, "movie fetch must request release_dates: $requests")
                assertTrue(requests.any { "/3/tv/99" in it && "content_ratings" in it }, "tv fetch must request content_ratings: $requests")
            }
        } finally {
            fake.stop(0)
            data.toFile().deleteRecursively()
        }
    }
}
