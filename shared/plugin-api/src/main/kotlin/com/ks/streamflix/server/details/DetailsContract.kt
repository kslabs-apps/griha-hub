package com.ks.streamflix.server.details

import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import java.nio.file.Path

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

/** Result of a certification lookup; [complete] is false if any metadata provider failed to answer. */
data class CertificationLookup(
    val certification: String? = null,
    val complete: Boolean = true,
)

/** Cache-only summary fields for an item row (zero network calls, zero ffprobe runs, zero blocking locks). */
data class CachedItemMeta(
    val title: String? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    val plotLine: String? = null,
)

/** Collapses whitespace and truncates [raw] to at most [maxChars] characters (with ellipsis when cut). */
fun normalizePlotLine(raw: String?, maxChars: Int = 120): String? {
    val clean = raw?.replace(Regex("\\s+"), " ")?.trim()?.ifEmpty { null } ?: return null
    if (clean.length <= maxChars) return clean
    return clean.take(maxChars - 1).trimEnd() + "…"
}

/**
 * A source of details and images for items: plugins such as `local-metadata` and `tmdb` add one.
 * The core merges them by [priority] (lower first) and serves the result; it reads no metadata itself.
 */
interface MetadataProvider {
    val id: String
    val priority: Int

    suspend fun details(item: Item, file: Path): PartialDetails?

    /** Certification lookup with completeness flag so partial-detail fallbacks do not hide failed rating fetches (SF-119). */
    suspend fun certification(item: Item, file: Path): CertificationLookup =
        CertificationLookup(certification = details(item, file)?.certification, complete = true)

    /** An image file for [kind], or null. */
    suspend fun image(item: Item, file: Path, kind: ImageKind): Path?

    /** Cached display title for [item] with zero network calls and no blocking locks. */
    fun cachedTitle(item: Item, file: Path): String? = null

    /** Cached summary metadata for [item] with zero network calls and no blocking locks. */
    fun cachedMeta(item: Item, file: Path): CachedItemMeta? = cachedTitle(item, file)?.let { CachedItemMeta(title = it) }
}

/** Contract implemented by `DetailsService` in `:shared:server`. */
interface DetailsApi {
    val pictures: PictureWork
    val hasProviders: Boolean
    val hasCachedDurationProvider: Boolean

    fun add(provider: MetadataProvider)
    fun setCachedDurationProvider(fn: (Item, Path) -> Long?)
    fun cachedDurationMs(item: Item, file: Path?): Long?
    fun cachedTitle(item: Item, file: Path?): String?
    fun cachedMeta(item: Item, file: Path?): CachedItemMeta?
    suspend fun details(item: Item, file: Path): ItemDetails
    /** Certification lookup with completeness flag so callers can fail closed on provider outages (SF-119). */
    suspend fun certification(item: Item, file: Path): CertificationLookup =
        CertificationLookup(certification = details(item, file).certification, complete = true)
    suspend fun imageWithSource(item: Item, file: Path, kind: ImageKind, width: Int): Pair<Path, String>?
    suspend fun image(item: Item, file: Path, kind: ImageKind, width: Int): Path?
}
