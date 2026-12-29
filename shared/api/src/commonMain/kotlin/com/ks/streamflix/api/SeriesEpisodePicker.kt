package com.ks.streamflix.api

/** How the primary button on a Series page starts playback. */
enum class SeriesPlayKind { RESUME, NEXT, PLAY_AGAIN }

/** The single episode a Series page (and Continue watching) points to. */
data class SeriesPlayTarget(
    val episode: Item,
    val kind: SeriesPlayKind,
    val positionMs: Long = 0L,
)

/** Shared ordering for episodes inside a series: season, then episode number, then title. */
fun episodeOrderComparator(): Comparator<Item> = compareBy(
    { it.season ?: Int.MAX_VALUE },
    { it.episode ?: Int.MAX_VALUE },
    { it.title },
)

/**
 * Shared next-episode rule for BOTH Continue watching (#11) and the Series page (#14):
 * strictly after ([afterSeason], [afterEpisode]), regular seasons only (`season > 0`),
 * available, and not already watched.
 */
fun nextEpisodeAfterWatched(
    episodes: List<Item>,
    afterSeason: Int,
    afterEpisode: Int,
    watchedIds: Set<Long>,
): Item? {
    if (afterSeason <= 0) return null
    val order = episodeOrderComparator()
    return episodes
        .filter {
            val epSeason = it.season ?: 0
            val epEpisode = it.episode ?: 0
            it.kind == ItemKind.EPISODE &&
                epSeason > 0 &&
                it.available &&
                it.id !in watchedIds &&
                (epSeason > afterSeason || (epSeason == afterSeason && epEpisode > afterEpisode))
        }
        .minWithOrNull(order)
}

/**
 * Shared rule picking the Series page's primary button episode:
 * 1. Most recently updated in-progress regular episode (`!watched && positionMs > 0`).
 * 2. Else the next unwatched regular episode after the most recently watched regular episode,
 *    or the first unwatched available regular episode.
 * 3. Else the first available regular episode (falling back to any available episode) with [SeriesPlayKind.PLAY_AGAIN].
 */
fun pickSeriesPlayTarget(
    episodes: List<Item>,
    progressByItem: Map<Long, WatchProgress>,
): SeriesPlayTarget? {
    val available = episodes.filter { it.available }
    if (available.isEmpty()) return null
    val order = episodeOrderComparator()
    val regular = available.filter { (it.season ?: 0) > 0 }.sortedWith(order)
    val pool = regular.ifEmpty { available.sortedWith(order) }

    val inProgress = pool
        .mapNotNull { ep ->
            val p = progressByItem[ep.id] ?: return@mapNotNull null
            if (!p.watched && p.positionMs > 0L) ep to p else null
        }
        .maxByOrNull { it.second.updatedAt }
    if (inProgress != null) {
        return SeriesPlayTarget(inProgress.first, SeriesPlayKind.RESUME, inProgress.second.positionMs)
    }

    val watchedIds = progressByItem.values.filter { it.watched }.map { it.itemId }.toSet()
    val latestWatched = episodes
        .filter { (it.season ?: 0) > 0 && it.id in watchedIds }
        .maxByOrNull { progressByItem[it.id]?.updatedAt ?: 0L }
    if (latestWatched != null) {
        val nextAfter = nextEpisodeAfterWatched(
            episodes = pool,
            afterSeason = latestWatched.season ?: 0,
            afterEpisode = latestWatched.episode ?: 0,
            watchedIds = watchedIds,
        )
        if (nextAfter != null) return SeriesPlayTarget(nextAfter, SeriesPlayKind.NEXT, 0L)
    }

    val firstUnwatched = pool.firstOrNull { it.id !in watchedIds }
    if (firstUnwatched != null) return SeriesPlayTarget(firstUnwatched, SeriesPlayKind.NEXT, 0L)

    return SeriesPlayTarget(pool.first(), SeriesPlayKind.PLAY_AGAIN, 0L)
}
