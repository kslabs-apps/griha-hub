package com.ks.streamflix.server.details

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Serializable
private enum class OldImageKind {
    @SerialName("poster") POSTER,
    @SerialName("backdrop") BACKDROP,
}

@Serializable
private data class OldItemDetails(
    val itemId: Long,
    val title: String? = null,
    val plot: String? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    val certification: String? = null,
    val images: List<OldImageKind> = emptyList(),
    val sources: List<String> = emptyList(),
)

class DetailsLogoCompatTest {
    @Test fun logoSetsHasLogoAndStaysReadableByOldTwoValueImageKindClients() {
        val dir = Files.createTempDirectory("sf-details-logo")
        val poster = dir.resolve("poster.jpg").also { Files.write(it, byteArrayOf(1)) }
        val backdrop = dir.resolve("backdrop.jpg").also { Files.write(it, byteArrayOf(2)) }
        val logo = dir.resolve("logo.png").also { Files.write(it, byteArrayOf(3)) }
        val media = dir.resolve("Harbor Lights (2025).mp4").also { Files.write(it, byteArrayOf(4)) }

        val service = DetailsService(dir.resolve("cache"))
        service.add(object : MetadataProvider {
            override val id = "fake"
            override val priority = 1
            override suspend fun details(item: Item, file: Path) = PartialDetails(title = "Harbor Lights", plot = "Invented test plot.")
            override suspend fun image(item: Item, file: Path, kind: ImageKind): Path? = when (kind) {
                ImageKind.POSTER -> poster
                ImageKind.BACKDROP -> backdrop
                ImageKind.LOGO -> logo
            }
        })

        val item = Item(id = 7L, libraryId = 1L, kind = ItemKind.MOVIE, title = "Harbor Lights", year = 2025, size = 4L, container = "mp4")
        val details = runBlocking { service.details(item, media) }
        assertEquals(listOf(ImageKind.POSTER, ImageKind.BACKDROP), details.images)
        assertTrue(details.hasLogo)

        val json = ApiV1.json.encodeToString(details)
        assertFalse("\"logo\"" in json, "logo must not appear in ItemDetails.images JSON: $json")
        assertTrue("\"hasLogo\":true" in json, "hasLogo must be true in JSON: $json")

        val decodedByOldClient = ApiV1.json.decodeFromString<OldItemDetails>(json)
        assertEquals(7L, decodedByOldClient.itemId)
        assertEquals("Harbor Lights", decodedByOldClient.title)
        assertEquals(listOf(OldImageKind.POSTER, OldImageKind.BACKDROP), decodedByOldClient.images)
    }
}
