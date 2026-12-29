package com.ks.streamflix.server.details

import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile

/** What one metadata plugin knows; null fields are left to the next plugin. */
@kotlinx.serialization.Serializable
data class PartialDetails(
    val title: String? = null,
    val plot: String? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    /** An age certification as the source writes it (`PG-13`, `UA`, `15`). */
    val certification: String? = null,
)

/**
 * A source of details and images for items: plugins such as `local-metadata` and `tmdb` add one.
 * The core merges them by [priority] (lower first) and serves the result; it reads no metadata itself.
 */
interface MetadataProvider {
    val id: String
    val priority: Int

    suspend fun details(item: Item, file: Path): PartialDetails?

    /** An image file for [kind], or null. */
    suspend fun image(item: Item, file: Path, kind: ImageKind): Path?

    /** Cached display title for [item] with zero network calls and no blocking locks. */
    fun cachedTitle(item: Item, file: Path): String? = null
}

/** The core's merge of all metadata providers, and the resized-image cache (at most [cacheBytes]). */
class DetailsService(private val cacheDir: Path, cacheBytes: Long = PictureCache.DEFAULT_BYTES) {
    /** Shared with the plugins that make pictures. */
    val pictures = PictureWork()
    private val cache = PictureCache(cacheDir, cacheBytes)
    private val providers = CopyOnWriteArrayList<MetadataProvider>()

    fun add(provider: MetadataProvider) {
        providers += provider
        providers.sortWith(compareBy { it.priority })
    }

    val hasProviders get() = providers.isNotEmpty()

    /** First non-blank cached display title from providers, with zero network calls and no blocking locks. */
    fun cachedTitle(item: Item, file: Path?): String? {
        if (file == null) return null
        return providers.firstNotNullOfOrNull { p ->
            runCatching { p.cachedTitle(item, file) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    suspend fun details(item: Item, file: Path): ItemDetails {
        val parts = providers.mapNotNull { p -> runCatching { p.details(item, file) }.getOrNull()?.let { p.id to it } }
        val images = listOf(ImageKind.POSTER, ImageKind.BACKDROP).filter { kind -> providers.any { runCatching { it.image(item, file, kind) }.getOrNull() != null } }
        val hasLogo = providers.any { runCatching { it.image(item, file, ImageKind.LOGO) }.getOrNull() != null }
        return ItemDetails(
            itemId = item.id,
            title = parts.firstNotNullOfOrNull { it.second.title },
            plot = parts.firstNotNullOfOrNull { it.second.plot },
            genres = parts.firstOrNull { it.second.genres.isNotEmpty() }?.second?.genres ?: emptyList(),
            rating = parts.firstNotNullOfOrNull { it.second.rating },
            certification = parts.firstNotNullOfOrNull { it.second.certification },
            images = images,
            hasLogo = hasLogo,
            sources = parts.map { it.first }.distinct(),
        )
    }

    /** The [kind] image of [item] as a JPEG (or transparent PNG for a logo) [width] pixels wide (snapped to a step), from the cache when it can. */
    suspend fun image(item: Item, file: Path, kind: ImageKind, width: Int): Path? {
        val source = providers.firstNotNullOfOrNull { runCatching { it.image(item, file, kind) }.getOrNull() } ?: return null
        return resized(source, snapWidth(width), png = (kind == ImageKind.LOGO))
    }

    /** Widths are snapped to steps, so a few sizes are cached per image, not one per screen. */
    fun snapWidth(width: Int): Int = WIDTHS.firstOrNull { it >= width } ?: WIDTHS.last()

    private suspend fun resized(source: Path, width: Int, png: Boolean): Path? {
        if (!source.isRegularFile()) return null
        val key = sha("${source.toAbsolutePath()}|${source.getLastModifiedTime().toMillis()}|$width")
        val target = cacheDir.resolve("${key.take(2)}/$key.${if (png) "png" else "jpg"}")
        if (target.isRegularFile()) return target.also(cache::used)
        return pictures.make { if (target.isRegularFile()) target else write(source, width, target, png) }
    }

    private fun write(source: Path, width: Int, target: Path, png: Boolean): Path? {
        val image = ImageIO.read(source.toFile()) ?: return null
        val w = minOf(width, image.width)
        val h = (image.height.toLong() * w / image.width).toInt().coerceAtLeast(1)
        val out = BufferedImage(w, h, if (png) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(image, 0, 0, w, h, null)
            dispose()
        }
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "img", ".tmp")
        if (png) {
            if (!ImageIO.write(out, "png", temp.toFile())) {
                Files.deleteIfExists(temp)
                return null
            }
        } else {
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            ImageIO.createImageOutputStream(temp.toFile()).use { stream ->
                writer.output = stream
                val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.85f }
                writer.write(null, IIOImage(out, null, null), param)
                writer.dispose()
            }
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        cache.added(target)
        return target
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        val WIDTHS = listOf(160, 240, 320, 480, 640, 960, 1280, 1920)
    }
}
