package com.ks.streamflix.client

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.client.net.HttpResponse
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.ui.displayTitle
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString

class TitledItemsTest {
    private class FakeTransport(
        private val respond: (method: String, url: String) -> HttpResponse,
    ) : HttpTransport {
        val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

        override suspend fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
        ): HttpResponse {
            requests.add("$method $url")
            return respond(method, url)
        }
    }

    private fun item(
        id: Long,
        kind: ItemKind,
        title: String,
        displayTitle: String? = null,
        season: Int? = null,
        episode: Int? = null,
        series: String? = null,
        container: String = "mkv",
    ) = Item(
        id = id,
        libraryId = 1L,
        kind = kind,
        title = title,
        series = series,
        season = season,
        episode = episode,
        size = 1024L,
        container = container,
        displayTitle = displayTitle,
    )

    @Test
    fun skipsNetworkForMoviesAndItemsWithDisplayTitle() = runTest {
        val transport = FakeTransport { _, _ ->
            error("No network call expected")
        }
        val client = StreamflixClient(transport, "http://test-skip.invalid")
        val items = listOf(
            item(id = 101L, kind = ItemKind.MOVIE, title = "Harbor.Lantern.2024.mkv", displayTitle = null),
            item(id = 102L, kind = ItemKind.MOVIE, title = "Cedar.Ridge.2023.mkv", displayTitle = "Cedar Ridge"),
            item(id = 103L, kind = ItemKind.EPISODE, title = "Maple.Lane.S01E01.mkv", displayTitle = "First Frost", series = "Maple Lane", season = 1, episode = 1),
            item(id = 104L, kind = ItemKind.SONG, title = "track_01_raw.flac", displayTitle = "Morning Tide", container = "flac"),
        )

        val result = TitledItems.of(client, items)

        assertEquals(items, result)
        assertEquals(emptyList(), transport.requests)
    }

    @Test
    fun resolvesEpisodeWhenDisplayTitleIsNullOrBlank() = runTest {
        val titles = mapOf(
            201L to "Quiet Bridge",
            202L to "Paper Kites",
        )
        val transport = FakeTransport { _, url ->
            val id = url.substringAfter("/items/").substringBefore("/details").toLong()
            val body = ApiV1.json.encodeToString(ItemDetails(itemId = id, title = titles[id]))
            HttpResponse(200, body.encodeToByteArray())
        }
        val client = StreamflixClient(transport, "http://test-resolve.invalid")
        val epNull = item(id = 201L, kind = ItemKind.EPISODE, title = "Maple.Lane.S01E02.mkv", displayTitle = null, series = "Maple Lane", season = 1, episode = 2)
        val epBlank = item(id = 202L, kind = ItemKind.EPISODE, title = "Maple.Lane.S01E03.mkv", displayTitle = "   ", series = "Maple Lane", season = 1, episode = 3)

        val result = TitledItems.of(client, listOf(epNull, epBlank))

        assertEquals(listOf("Quiet Bridge", "Paper Kites"), result.map { it.title })
        assertEquals(2, transport.requests.size)
        assertEquals(
            setOf(
                "GET http://test-resolve.invalid/api/v1/items/201/details",
                "GET http://test-resolve.invalid/api/v1/items/202/details",
            ),
            transport.requests.toSet(),
        )
    }

    @Test
    fun rethrowsCancellationException() = runTest {
        val transport = FakeTransport { _, _ ->
            throw CancellationException("stopped")
        }
        val client = StreamflixClient(transport, "http://test-cancel.invalid")
        val ep = item(id = 301L, kind = ItemKind.EPISODE, title = "River.Bend.S01E01.mkv", displayTitle = null, series = "River Bend", season = 1, episode = 1)

        assertFailsWith<CancellationException> {
            TitledItems.of(client, listOf(ep))
        }
    }

    @Test
    fun displayTitleFormatsMoviesAndEpisodes() {
        val movieWithClean = item(id = 401L, kind = ItemKind.MOVIE, title = "Harbor.Lantern.2024.1080p.mkv", displayTitle = "Harbor Lantern")
        val movieNull = item(id = 402L, kind = ItemKind.MOVIE, title = "Cedar.Ridge.2023.mkv", displayTitle = null)
        val movieBlank = item(id = 403L, kind = ItemKind.MOVIE, title = "Pine.Hollow.2022.mkv", displayTitle = "   ")
        val episodeWithClean = item(id = 404L, kind = ItemKind.EPISODE, title = "Maple.Lane.S01E02.mkv", displayTitle = "Clean Name", series = "Maple Lane", season = 1, episode = 2)
        val episodeNoNumber = item(id = 405L, kind = ItemKind.EPISODE, title = "Maple.Lane.Special.mkv", displayTitle = "Winter Walk", series = "Maple Lane")
        val episodeFallback = item(id = 406L, kind = ItemKind.EPISODE, title = "Maple.Lane.S01E04.mkv", displayTitle = null, series = "Maple Lane", season = 1, episode = 4)

        assertEquals("Harbor Lantern", displayTitle(movieWithClean))
        assertEquals("Cedar.Ridge.2023.mkv", displayTitle(movieNull))
        assertEquals("Pine.Hollow.2022.mkv", displayTitle(movieBlank))
        assertEquals("S1 E2 · Clean Name", displayTitle(episodeWithClean))
        assertEquals("Winter Walk", displayTitle(episodeNoNumber))
        assertEquals("S1 E4 · Maple.Lane.S01E04.mkv", displayTitle(episodeFallback))
    }
}
