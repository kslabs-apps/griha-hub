package com.ks.streamflix.server.http

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.NewLibrary
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.details.MetadataProvider
import com.ks.streamflix.server.details.PartialDetails
import com.ks.streamflix.server.mediaFolder
import kotlinx.serialization.encodeToString
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ImageEtagTest {
    @Test fun etagChangesWhenMetadataOrProviderChanges() {
        val dir = Files.createTempDirectory("sf-etag")
        try {
            val file = dir.resolve("poster.jpg")
            Files.write(file, byteArrayOf(1, 2, 3, 4))
            Files.setLastModifiedTime(file, FileTime.from(Instant.ofEpochSecond(1_700_000_000L)))

            val a = imageEtag(file, "local")
            assertTrue(a.startsWith("\"") && a.endsWith("\""), "ETag must be strong quoted token: $a")
            assertEquals(a, imageEtag(file, "local"), "same file and provider produce identical ETag")
            assertNotEquals(a, imageEtag(file, "tmdb"), "different provider changes ETag")

            Files.write(file, byteArrayOf(1, 2, 3, 4, 5, 6))
            Files.setLastModifiedTime(file, FileTime.from(Instant.ofEpochSecond(1_700_000_000L)))
            assertNotEquals(a, imageEtag(file, "local"), "changed size changes ETag")

            Files.setLastModifiedTime(file, FileTime.from(Instant.ofEpochSecond(1_700_000_001L)))
            assertNotEquals(imageEtag(file, "local").also { }, a)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun ifNoneMatchHandlesWildcardListsAndWeakPrefix() {
        val etag = "\"0123456789abcdef\""
        assertTrue(ifNoneMatchMatches(etag, etag))
        assertTrue(ifNoneMatchMatches("*", etag))
        assertTrue(ifNoneMatchMatches("\"other\", $etag, \"third\"", etag))
        assertTrue(ifNoneMatchMatches("W/$etag", etag))
        assertFalse(ifNoneMatchMatches(null, etag))
        assertFalse(ifNoneMatchMatches("", etag))
        assertFalse(ifNoneMatchMatches("\"different\"", etag))
    }

    @Test fun scaledPosterEndpointServesStrongEtagAnd304NotModified() {
        val media = mediaFolder("Holiday (2025).mp4" to 4_096)
        val poster = media.resolve("poster.jpg")
        val img = BufferedImage(400, 600, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            color = Color(24, 64, 128)
            fillRect(0, 0, 400, 600)
            dispose()
        }
        ImageIO.write(img, "jpg", poster.toFile())

        val provider = object : MetadataProvider {
            override val id = "test-poster"
            override val priority = 0
            override suspend fun details(item: Item, file: Path): PartialDetails? = null
            override suspend fun image(item: Item, file: Path, kind: ImageKind): Path? =
                if (kind == ImageKind.POSTER) poster else null
        }

        TestServer(plugins = listOf(object : com.ks.streamflix.server.plugin.ServerPlugin {
            override val id = "test-poster-plugin"
            override fun install(context: com.ks.streamflix.server.plugin.PluginContext) {
                context.addMetadataProvider(provider)
            }
        })).use { s ->
            s.setupOwner()
            val lib = ApiV1.json.decodeFromString<Library>(
                s.send(ApiV1.LIBRARIES, "POST", ApiV1.json.encodeToString(NewLibrary("Movies", LibraryKind.MOVIES, listOf(media.toString())))).body(),
            )
            s.send(ApiV1.libraryScan(lib.id), "POST")
            val item = ApiV1.json.decodeFromString<ItemList>(s.send("${ApiV1.ITEMS}?library=${lib.id}").body()).items.single()

            val first = s.bytes("${ApiV1.item(item.id)}/image/poster?width=320")
            assertEquals(200, first.statusCode())
            val etag = first.headers().firstValue("ETag").orElse("")
            assertTrue(etag.startsWith("\"") && etag.endsWith("\""), "expected strong ETag, got '$etag'")
            assertEquals("private, max-age=86400", first.headers().firstValue("Cache-Control").orElse(""))
            assertEquals("test-poster", first.headers().firstValue("X-KS-Image-Source").orElse(""))
            assertTrue(first.body().isNotEmpty())

            val revalidated = s.bytes("${ApiV1.item(item.id)}/image/poster?width=320", mapOf("If-None-Match" to etag))
            assertEquals(304, revalidated.statusCode())
            assertEquals(etag, revalidated.headers().firstValue("ETag").orElse(""))
            assertEquals(0, revalidated.body().size)

            val stale = s.bytes("${ApiV1.item(item.id)}/image/poster?width=320", mapOf("If-None-Match" to "\"deadbeef\""))
            assertEquals(200, stale.statusCode())
            assertTrue(stale.body().isNotEmpty())
        }
    }
}
