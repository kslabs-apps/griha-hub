package com.ks.streamflix.client.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.MediaInfo
import com.ks.streamflix.api.SeriesPlayKind
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.api.pickSeriesPlayTarget
import com.ks.streamflix.client.breakableName
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_episode_numbered
import com.ks.streamflix.client.resources.client_item_play
import com.ks.streamflix.client.resources.client_item_unavailable
import com.ks.streamflix.client.resources.client_item_watched
import com.ks.streamflix.client.resources.client_library_empty
import com.ks.streamflix.client.resources.client_series_mark_unwatched
import com.ks.streamflix.client.resources.client_series_mark_watched
import com.ks.streamflix.client.resources.client_series_mark_watched_confirm_body
import com.ks.streamflix.client.resources.client_series_mark_watched_confirm_title
import com.ks.streamflix.client.resources.client_series_play_again
import com.ks.streamflix.client.resources.client_series_play_episode
import com.ks.streamflix.client.resources.client_series_resume_episode
import com.ks.streamflix.client.resources.client_preplay_season
import com.ks.streamflix.client.resources.client_series_season
import com.ks.streamflix.client.resources.client_series_seasons
import com.ks.streamflix.client.resources.client_series_specials
import com.ks.streamflix.client.resources.common_cancel
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val TV_SERIES_POSTER_WIDTH = 132.dp
private val WIDE_SERIES_POSTER_WIDTH = 168.dp
private val PHONE_SERIES_POSTER_WIDTH = 124.dp
private val TV_EPISODE_CARD_WIDTH = 196.dp
private val WIDE_EPISODE_GRID_MIN_WIDTH = 220.dp
private val MAX_BACKDROP_WIDTH_PX = 640

private val GENERIC_EPISODE_NAME_REGEX = Regex(
    """^(?:s\d{1,3}[\s._-]*e\d{1,4}|\d{1,2}x\d{1,3}|e\d{1,4}|ep\.?\s*\d{1,4}|episode\s*\d{1,4}|एपिसोड\s*\d{1,4})$""",
    RegexOption.IGNORE_CASE,
)

/** Clean text check that rejects blank strings and literal `"null"`. */
private fun cleanTextOrNull(raw: String?): String? =
    raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

/** Cleans a raw filename when an episode has no number or metadata title (R3). */
internal fun cleanFileFallbackName(raw: String): String = raw
    .trim()
    .replace(Regex("""\.[a-zA-Z0-9]{2,5}$"""), "")
    .replace(Regex("""[._]+"""), " ")
    .replace(Regex("""\s+"""), " ")
    .trim()

/** Strips a leading [seriesName] (plus spaces/dots/underscores/hyphens) so `"Lantern Harbour S02E02"` matches `S02E02` (R9). */
internal fun stripLeadingSeriesName(raw: String, seriesName: String): String {
    val clean = raw.trim()
    val sName = seriesName.trim()
    if (sName.isEmpty()) return clean
    val tokenPattern = sName
        .split(Regex("""[\s._-]+"""))
        .filter { it.isNotEmpty() }
        .joinToString("""[\s._-]+""") { Regex.escape(it) }
    if (tokenPattern.isEmpty()) return clean
    val prefixRegex = Regex("""^$tokenPattern[\s._:-]+""", RegexOption.IGNORE_CASE)
    return prefixRegex.replace(clean, "").trim()
}

/** True when [raw] is absent, matches the series title, or is only a raw episode code (e.g. `S1 E1`, `Lantern Harbour S02E02`, `Ep 2`). */
internal fun isGenericEpisodeName(raw: String?, seriesName: String, episodeNumber: Int?): Boolean {
    val s = cleanTextOrNull(raw) ?: return true
    if (seriesName.isNotBlank() && s.equals(seriesName.trim(), ignoreCase = true)) return true
    val stripped = stripLeadingSeriesName(s, seriesName)
    if (stripped.isEmpty()) return true
    if (GENERIC_EPISODE_NAME_REGEX.matches(s) || GENERIC_EPISODE_NAME_REGEX.matches(stripped)) return true
    if (episodeNumber != null && (s.toIntOrNull() == episodeNumber || stripped.toIntOrNull() == episodeNumber)) return true
    return false
}

/**
 * Line 1 on a Series-page episode card:
 * - Named episode: `"1 · Name"` (or `"Name"` when episode number is absent).
 * - Unnamed numbered episode: [numberedText] (`"Episode 1"` / `"एपिसोड 1"`), never raw `S1 E1`, `Series S02E02`, or `"null"`.
 * - Unnumbered episode without metadata name: cleaned filename, never blank (R3).
 */
internal fun seriesEpisodeLine1(item: Item, seriesName: String, numberedText: String): String {
    val epNum = item.episode?.takeIf { it > 0 }
    val named = cleanTextOrNull(item.displayTitle)?.takeUnless { isGenericEpisodeName(it, seriesName, epNum) }
        ?: cleanTextOrNull(item.title)?.let(::cleanFileFallbackName)?.takeIf { it.isNotEmpty() }?.takeUnless { isGenericEpisodeName(it, seriesName, epNum) }
    return when {
        epNum != null && named != null -> "$epNum · $named"
        epNum != null -> numberedText
        named != null -> named
        else -> cleanTextOrNull(item.displayTitle)
            ?: cleanTextOrNull(item.title)?.let(::cleanFileFallbackName)?.ifEmpty { null }
            ?: cleanTextOrNull(seriesName)
            ?: ""
    }
}

/**
 * Builds the series metadata line (`year · N seasons · Genre1, Genre2`),
 * omitting blanks with no `"null"` and no lonely `·`.
 */
internal fun buildSeriesMetaLine(year: Int?, seasonsLabel: String?, genres: List<String>?): String {
    val genresText = genres
        .orEmpty()
        .mapNotNull(::cleanTextOrNull)
        .take(3)
        .joinToString(", ")
        .ifEmpty { null }
    return listOfNotNull(
        year?.takeIf { it > 0 }?.toString(),
        cleanTextOrNull(seasonsLabel),
        genresText,
    ).joinToString(" · ")
}

/**
 * One series (#14):
 * - Hero backdrop behind the header only (requested at `minOf(640, widthPx)`).
 * - TV: compact layout fitting inside 960×540 dp with poster left, meta + story + action row right,
 *   season chips below, and one horizontal LazyRow of 16:9 episode cards.
 * - Phone (narrow non-TV): poster on top, stacked buttons, season chips, vertical LazyColumn of episodes.
 * - Desktop & tablet (wide non-TV): wide header like TV, season chips, responsive LazyVerticalGrid of episodes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeriesScreen(
    vm: AppViewModel,
    state: UiState,
    screen: Screen.Series,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    topBar: @Composable () -> Unit = {},
    onSetWatched: (Item, Boolean) -> Unit = { item, watched -> vm.setWatched(item, watched) },
) {
    val key = "series-${screen.library.id}-${screen.name}"
    val isTv = vm.host.isTv
    var headerSwitched by remember(key) { mutableStateOf(false) }
    var userMoved by remember(key) { mutableStateOf(false) }
    var initialFocusDone by remember(key) { mutableStateOf(false) }
    var primaryPlaced by remember(key) { mutableStateOf(false) }
    var primaryFocused by remember(key) { mutableStateOf(false) }
    var confirmMarkWatched by remember(key) { mutableStateOf(false) }
    val primaryFocus = remember(key) { FocusRequester() }
    val selectedSeasonFocus = remember(key) { FocusRequester() }
    val seasonRowState = rememberLazyListState()
    val seasonRowScope = rememberCoroutineScope()
    var attachedSeasonKey by remember(key) { mutableStateOf<Int?>(null) }

    val episodes = remember(state.libraryItems, screen.library.id, screen.name) {
        groupSeries(state.libraryItems.filter { it.libraryId == screen.library.id })
            .firstOrNull { it.name == screen.name }
            ?.episodes
            .orEmpty()
    }
    val bySeason = remember(episodes) {
        episodes.groupBy { it.season ?: 0 }.entries.sortedWith(compareBy({ it.key == 0 }, { it.key }))
    }

    val isWatched = LocalCardWatched.current
    val realWatchProgress = LocalCardWatchProgress.current
    val cardProgress = LocalCardProgress.current
    val cardRemainingMs = LocalCardRemainingMs.current

    // R1: prefer the server's real WatchProgress (updatedAt + exact positionMs) over synthesized fraction.
    val progressByItem by remember(episodes, realWatchProgress, isWatched, cardProgress, cardRemainingMs) {
        derivedStateOf {
            episodes.associate { ep ->
                val real = realWatchProgress(ep.id)
                if (real != null) {
                    ep.id to real
                } else {
                    val watched = isWatched(ep.id)
                    val frac = cardProgress(ep.id)
                    val rem = cardRemainingMs(ep.id)
                    val dur = ep.durationMs ?: 0L
                    val inProgress = !watched && ((frac != null && frac > 0f) || (rem != null && rem > 0L))
                    val posMs = when {
                        !inProgress -> 0L
                        dur > 0L && frac != null && frac > 0f -> (dur * frac).toLong().coerceAtLeast(1L)
                        else -> 1L
                    }
                    ep.id to WatchProgress(ep.id, positionMs = posMs, durationMs = dur, watched = watched, updatedAt = 0L)
                }
            }
        }
    }
    val playTarget = remember(episodes, progressByItem) {
        pickSeriesPlayTarget(episodes, progressByItem)
    }
    val allWatched by remember(episodes, isWatched) {
        derivedStateOf { episodes.isNotEmpty() && episodes.all { isWatched(it.id) } }
    }

    val returningEpisodeId = remember(episodes, state.lastFocused[key]) {
        state.lastFocused[key]?.takeIf { id -> episodes.any { it.id == id } }
    }
    val initialSeason = remember(episodes, returningEpisodeId, playTarget?.episode?.id, bySeason.map { it.key }) {
        val fromLast = returningEpisodeId?.let { id -> episodes.firstOrNull { it.id == id }?.season ?: 0 }
        val fromTarget = playTarget?.episode?.let { it.season ?: 0 }
        fromLast ?: fromTarget ?: bySeason.firstOrNull()?.key
    }
    var selectedSeason by remember(screen.library.id, screen.name, returningEpisodeId, bySeason.map { it.key }) {
        mutableStateOf(initialSeason)
    }
    val activeSeason = bySeason.firstOrNull { it.key == selectedSeason } ?: bySeason.firstOrNull()
    val activeSeasonIndex = bySeason.indexOfFirst { it.key == activeSeason?.key }
    val canFocusSelectedSeason = attachedSeasonKey == activeSeason?.key
    LaunchedEffect(key, activeSeasonIndex) {
        if (activeSeasonIndex in bySeason.indices && (activeSeasonIndex > 0 || !isSeasonItemVisible(seasonRowState, activeSeasonIndex))) {
            seasonRowState.scrollToItem(activeSeasonIndex)
        }
    }
    val ensureSelectedSeasonVisible: () -> Unit = {
        if (activeSeasonIndex in bySeason.indices && !isSeasonItemVisible(seasonRowState, activeSeasonIndex)) {
            seasonRowScope.launch { seasonRowState.scrollToItem(activeSeasonIndex) }
        }
    }
    val visibleEpisodes = activeSeason?.value.orEmpty()

    // Representative item for poster, backdrop, and series-level details.
    val repItem = remember(episodes) {
        episodes.firstOrNull { (it.season ?: 0) > 0 } ?: episodes.firstOrNull()
    }
    val cachedDetails = repItem?.let { LocalItemDetails.current(it.id) }
    val loadDetails = LocalLoadItemDetails.current
    var loadedDetails by remember(repItem?.id) { mutableStateOf<ItemDetails?>(null) }
    LaunchedEffect(repItem?.id, cachedDetails) {
        val item = repItem ?: return@LaunchedEffect
        if (cachedDetails == null && loadedDetails == null) {
            loadedDetails = loadDetails(item)
        }
    }
    val seriesDetails = loadedDetails ?: cachedDetails

    // Focus target logic:
    // - Returning from an episode focuses that episode.
    // - Otherwise, opening the series page focuses the Resume/Play/Play again button.
    val shouldFocusPrimary = isTv && !headerSwitched && !userMoved && !initialFocusDone &&
        returningEpisodeId == null && playTarget != null
    val focusEpisodeId = if (isTv && !headerSwitched && !userMoved && !initialFocusDone &&
        returningEpisodeId != null && visibleEpisodes.any { it.id == returningEpisodeId }
    ) returningEpisodeId else null

    LaunchedEffect(key, shouldFocusPrimary, primaryPlaced) {
        if (shouldFocusPrimary && primaryPlaced) {
            withFrameNanos { }
            if (!headerSwitched && !userMoved && !initialFocusDone && !primaryFocused) {
                runCatching { primaryFocus.requestFocus() }
            }
            initialFocusDone = true
        }
    }

    val onMarkWatchedClick: () -> Unit = {
        if (allWatched) {
            episodes.forEach { onSetWatched(it, false) }
        } else {
            confirmMarkWatched = true
        }
    }

    if (confirmMarkWatched) {
        val cancelFocus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { confirmMarkWatched = false },
            title = { Text(stringResource(Res.string.client_series_mark_watched_confirm_title)) },
            text = { Text(stringResource(Res.string.client_series_mark_watched_confirm_body, screen.name)) },
            dismissButton = {
                OutlinedButton(
                    onClick = { confirmMarkWatched = false },
                    modifier = Modifier.focusRequester(cancelFocus).focusRing(PillShape),
                ) {
                    Text(stringResource(Res.string.common_cancel))
                }
                LaunchedEffect(Unit) {
                    if (isTv) {
                        withFrameNanos { }
                        runCatching { cancelFocus.requestFocus() }
                    }
                }
            },
            confirmButton = {
                PrimaryButton(
                    stringResource(Res.string.client_series_mark_watched),
                    onClick = {
                        confirmMarkWatched = false
                        episodes.forEach { onSetWatched(it, true) }
                    },
                )
            },
        )
    }

    val regularSeasonCount = bySeason.count { it.key > 0 }
    val seasonCount = if (regularSeasonCount > 0) regularSeasonCount else bySeason.size
    val year = remember(episodes) { episodes.mapNotNull { it.year?.takeIf { y -> y > 0 } }.minOrNull() }
    val seasonsLabel = if (seasonCount > 0) {
        pluralStringResource(Res.plurals.client_series_seasons, seasonCount, seasonCount.toString())
    } else null
    val genres = remember(seriesDetails?.genres, episodes) {
        seriesDetails?.genres?.takeIf { it.isNotEmpty() }
            ?: episodes.firstNotNullOfOrNull { it.genres?.takeIf { g -> g.isNotEmpty() } }
    }
    val metaLine = buildSeriesMetaLine(year, seasonsLabel, genres)
    val plot = remember(seriesDetails?.plot, episodes) {
        cleanTextOrNull(seriesDetails?.plot) ?: episodes.firstNotNullOfOrNull { cleanTextOrNull(it.plotLine) }
    }

    val targetEpLabel = playTarget?.episode?.let { ep ->
        val hasEpNum = ep.episode != null && ep.episode!! > 0
        if (hasEpNum) {
            episodeLabel(ep.season, ep.episode)
                ?: stringResource(Res.string.client_episode_numbered, ep.episode.toString())
        } else {
            cleanTextOrNull(ep.displayTitle)
                ?: cleanTextOrNull(ep.title)?.let(::cleanFileFallbackName)?.ifEmpty { null }
        }
    }
    val primaryLabel = when (playTarget?.kind) {
        SeriesPlayKind.RESUME -> if (targetEpLabel != null) {
            stringResource(Res.string.client_series_resume_episode, targetEpLabel)
        } else {
            stringResource(Res.string.client_item_play)
        }
        SeriesPlayKind.NEXT -> if (targetEpLabel != null) {
            stringResource(Res.string.client_series_play_episode, targetEpLabel)
        } else {
            stringResource(Res.string.client_item_play)
        }
        SeriesPlayKind.PLAY_AGAIN -> stringResource(Res.string.client_series_play_again)
        null -> stringResource(Res.string.client_item_play)
    }
    val onPrimaryClick: () -> Unit = {
        val target = playTarget
        if (target != null) {
            val ep = target.episode
            vm.rememberFocus(key, ep.id)
            if (target.kind == SeriesPlayKind.RESUME && target.positionMs > 0L) {
                vm.play(ep, target.positionMs)
            } else {
                vm.play(ep, 0L)
            }
        }
    }
    val markLabel = stringResource(
        if (allWatched) Res.string.client_series_mark_unwatched else Res.string.client_series_mark_watched,
    )
    val prePlayTracks = vm.plugins.prePlayTrackControls
    LaunchedEffect(playTarget?.episode?.id, vm.client?.serverKey) {
        val ep = playTarget?.episode ?: return@LaunchedEffect
        val c = vm.client ?: return@LaunchedEffect
        prePlayTracks?.let { runCatching { it.preload(c, ep) } }
    }

    val rootModifier = Modifier
        .fillMaxSize()
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key in setOf(
                    Key.DirectionUp,
                    Key.DirectionDown,
                    Key.DirectionLeft,
                    Key.DirectionRight,
                    Key.Tab,
                )
            ) {
                userMoved = true
            }
            false
        }

    BoxWithConstraints(rootModifier) {
        val wide = isTv || maxWidth >= 680.dp * maxOf(1f, LocalDensity.current.fontScale)
        val density = LocalDensity.current
        val backdropWidthPx = minOf(MAX_BACKDROP_WIDTH_PX, maxOf(1, with(density) { maxWidth.roundToPx() }))
        val posterWidthDp = when {
            isTv -> TV_SERIES_POSTER_WIDTH
            wide -> WIDE_SERIES_POSTER_WIDTH
            else -> PHONE_SERIES_POSTER_WIDTH
        }
        val posterWidthPx = with(density) { posterWidthDp.roundToPx() }

        val loadPoster = LocalCardImage.current
        val loadBackdrop = LocalCardBackdrop.current
        val peekPoster = LocalPeekCardImage.current
        val peekBackdrop = LocalPeekCardBackdrop.current

        val initialBackdrop = remember(repItem?.id, backdropWidthPx) {
            repItem?.let { peekBackdrop(it, backdropWidthPx) }
        }
        val backdrop by produceState<ImageBitmap?>(initialBackdrop, repItem?.id, backdropWidthPx) {
            val item = repItem ?: return@produceState
            value = initialBackdrop ?: loadBackdrop(item, backdropWidthPx)
        }
        val initialPoster = remember(repItem?.id, posterWidthPx) {
            repItem?.let { peekPoster(it, posterWidthPx) }
        }
        val poster by produceState<ImageBitmap?>(initialPoster, repItem?.id, posterWidthPx) {
            val item = repItem ?: return@produceState
            value = initialPoster ?: loadPoster(item, posterWidthPx)
        }

        val bgColor = MaterialTheme.colorScheme.background
        val isDark = bgColor.luminance() < 0.5f

        // R2: edge-to-edge full-bleed hero backdrop (matching DetailScreen — zero hard box edges).
        val bgImage = backdrop ?: poster
        if (bgImage != null) {
            val fade = Modifier.fadeInWhenLoaded(true, skipFade = (initialBackdrop ?: initialPoster) != null)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (isTv) 440.dp else 340.dp)
                    .align(Alignment.TopCenter)
                    .testTag("seriesBackdropEdgeToEdge"),
            ) {
                Image(
                    bitmap = bgImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (isDark) 0.30f else 0.12f)
                        .then(fade),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to bgColor.copy(alpha = if (isDark) 0.25f else 0.42f),
                                0.55f to bgColor.copy(alpha = if (isDark) 0.72f else 0.84f),
                                1f to bgColor,
                            ),
                        ),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to bgColor.copy(alpha = if (isDark) 0.55f else 0.68f),
                                0.65f to Color.Transparent,
                            ),
                        ),
                )
            }
        }

        val backdropHeader: @Composable (content: @Composable () -> Unit) -> Unit = { content ->
            content()
        }

        val posterArt: @Composable (Dp) -> Unit = { widthDp ->
            Box(
                Modifier
                    .width(widthDp)
                    .aspectRatio(POSTER_ASPECT)
                    .clip(PictureShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), PictureShape),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = poster
                val fade = Modifier.fadeInWhenLoaded(bmp != null, skipFade = initialPoster != null)
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().then(fade),
                    )
                } else {
                    Text(
                        screen.name.take(1).uppercase(),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val metaBlock: @Composable (Boolean) -> Unit = { compact ->
            key("seriesMeta") {
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
                    Text(
                        breakableName(screen.name),
                        style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (metaLine.isNotEmpty()) {
                        Text(
                            metaLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("seriesMetaLine"),
                        )
                    }
                }
            }
        }

        val plotBlock: @Composable (Boolean) -> Unit = { compact ->
            if (plot != null) {
                Text(
                    plot,
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 680.dp),
                )
            }
        }

        val seasonPickerLabel: @Composable (Int) -> String = { season ->
            if (season > 0) stringResource(Res.string.client_series_season, season.toString())
            else stringResource(Res.string.client_series_specials)
        }
        val seasonDropDown: @Composable (Modifier) -> Unit = { mod ->
            if (bySeason.size > 1) {
                val activeKey = activeSeason?.key ?: bySeason.first().key
                val activeLabel = seasonPickerLabel(activeKey)
                val options = bySeason.map { (season, _) -> DropDownOption(season, seasonPickerLabel(season)) }
                SettingDropDown(
                    current = activeKey,
                    options = options,
                    onPick = { season ->
                        headerSwitched = true
                        selectedSeason = season
                    },
                    tag = "preplaySeason",
                    modifier = mod,
                    buttonMinWidth = 0.dp,
                    menuMinWidth = 180.dp,
                    buttonLabel = stringResource(Res.string.client_preplay_season, activeLabel),
                    onButtonFocused = { initialFocusDone = true },
                )
            }
        }
        val actionsBlock: @Composable (Boolean) -> Unit = { stacked ->
            key("seriesActions") {
                val hasPrePlayPickers = bySeason.size > 1 || (prePlayTracks != null && playTarget != null)
                val pickerDownMod = if (isTv && bySeason.isNotEmpty()) {
                    Modifier.focusProperties {
                        down = if (canFocusSelectedSeason) selectedSeasonFocus else FocusRequester.Default
                    }
                } else Modifier
                if (stacked) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        key("seriesPrimary") {
                            PrimaryButton(
                                primaryLabel,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(primaryFocus)
                                    .onGloballyPositioned { primaryPlaced = true }
                                    .onFocusChanged {
                                        primaryFocused = it.isFocused
                                        if (it.isFocused) initialFocusDone = true
                                    },
                                enabled = playTarget != null,
                                onClick = onPrimaryClick,
                            )
                        }
                        if (episodes.isNotEmpty()) {
                            key("seriesMarkWatched") {
                                OutlinedButton(
                                    onClick = onMarkWatchedClick,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing(PillShape),
                                ) {
                                    Text(markLabel)
                                }
                            }
                        }
                        if (hasPrePlayPickers) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                seasonDropDown(Modifier)
                                playTarget?.episode?.let { ep ->
                                    prePlayTracks?.Content(ep, Modifier) { initialFocusDone = true }
                                }
                            }
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        key("seriesPrimary") {
                            PrimaryButton(
                                primaryLabel,
                                modifier = Modifier
                                    .focusRequester(primaryFocus)
                                    .then(pickerDownMod)
                                    .onGloballyPositioned { primaryPlaced = true }
                                    .onFocusChanged {
                                        primaryFocused = it.isFocused
                                        if (it.isFocused) {
                                            initialFocusDone = true
                                            if (isTv) ensureSelectedSeasonVisible()
                                        }
                                    },
                                enabled = playTarget != null,
                                onClick = onPrimaryClick,
                            )
                        }
                        if (episodes.isNotEmpty()) {
                            key("seriesMarkWatched") {
                                OutlinedButton(
                                    onClick = onMarkWatchedClick,
                                    modifier = Modifier
                                        .then(
                                            if (isTv) {
                                                Modifier
                                                    .onFocusChanged { if (it.isFocused) ensureSelectedSeasonVisible() }
                                                    .focusProperties {
                                                        if (!hasPrePlayPickers) right = FocusRequester.Cancel
                                                        if (bySeason.isNotEmpty()) {
                                                            down = if (canFocusSelectedSeason) selectedSeasonFocus else FocusRequester.Default
                                                        }
                                                    }
                                                    .then(
                                                        if (!hasPrePlayPickers) Modifier.onPreviewKeyEvent { ev ->
                                                            ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight
                                                        } else Modifier,
                                                    )
                                            } else Modifier.heightIn(min = 48.dp),
                                        )
                                        .focusRing(PillShape),
                                ) {
                                    Text(markLabel)
                                }
                            }
                        }
                        seasonDropDown(pickerDownMod)
                        playTarget?.episode?.let { ep ->
                            prePlayTracks?.Content(ep, pickerDownMod) { initialFocusDone = true }
                        }
                    }
                }
            }
        }

        val seasonChipsRow: @Composable () -> Unit = {
            if (bySeason.isNotEmpty()) {
                LazyRow(
                    state = seasonRowState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = if (isTv) 8.dp else 4.dp, vertical = 4.dp),
                ) {
                    items(bySeason.size, key = { bySeason[it].key }) { idx ->
                        val (season, _) = bySeason[idx]
                        val selected = season == activeSeason?.key
                        if (isTv && selected) {
                            DisposableEffect(season) {
                                attachedSeasonKey = season
                                onDispose { if (attachedSeasonKey == season) attachedSeasonKey = null }
                            }
                        }
                        val label = if (season > 0) {
                            stringResource(Res.string.client_series_season, season.toString())
                        } else {
                            stringResource(Res.string.client_series_specials)
                        }
                        val isFirst = idx == 0
                        val isLast = idx == bySeason.lastIndex
                        val chipModifier = Modifier
                            .then(if (isTv && selected) Modifier.focusRequester(selectedSeasonFocus) else Modifier)
                            .then(
                                if (isTv) {
                                    Modifier
                                        .focusProperties {
                                            up = primaryFocus
                                            if (isFirst) left = FocusRequester.Cancel
                                            if (isLast) right = FocusRequester.Cancel
                                        }
                                        .onPreviewKeyEvent { ev ->
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                                ensureSelectedSeasonVisible()
                                                false
                                            } else {
                                                ev.type == KeyEventType.KeyDown && (
                                                    (isFirst && ev.key == Key.DirectionLeft) ||
                                                        (isLast && ev.key == Key.DirectionRight)
                                                    )
                                            }
                                        }
                                } else Modifier,
                            )
                        ChoiceButton(label, selected, modifier = chipModifier) {
                            headerSwitched = true
                            selectedSeason = season
                        }
                    }
                }
            }
        }

        when {
            isTv -> {
                val tvRowState = rememberLazyListState()
                val focusEpIndex = visibleEpisodes.indexOfFirst { it.id == focusEpisodeId }
                LaunchedEffect(key, activeSeason?.key, focusEpIndex) {
                    if (focusEpIndex > 0) tvRowState.scrollToItem(focusEpIndex)
                }
                Column(
                    modifier = Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    topBar()
                    backdropHeader {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BackRow(vm, "")
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                posterArt(posterWidthDp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    metaBlock(true)
                                    actionsBlock(false)
                                    plotBlock(true)
                                }
                            }
                        }
                    }
                    seasonChipsRow()
                    if (visibleEpisodes.isNotEmpty()) {
                        vm.plugins.seasonActions.forEach { it(visibleEpisodes) }
                    }
                    if (episodes.isEmpty() && !state.busy) {
                        Muted(stringResource(Res.string.client_library_empty))
                    }
                    if (visibleEpisodes.isNotEmpty()) {
                        LazyRow(
                            state = tvRowState,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            items(visibleEpisodes.size, key = { visibleEpisodes[it].id }) { idx ->
                                val ep = visibleEpisodes[idx]
                                val isLastEp = idx == visibleEpisodes.lastIndex
                                val isFirstEp = idx == 0
                                val epMod = Modifier
                                    .width(TV_EPISODE_CARD_WIDTH)
                                    .focusProperties {
                                        if (isFirstEp) left = FocusRequester.Cancel
                                        if (isLastEp) right = FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        ev.type == KeyEventType.KeyDown && (
                                            (isFirstEp && ev.key == Key.DirectionLeft) ||
                                                (isLastEp && ev.key == Key.DirectionRight)
                                            )
                                    }
                                SeriesEpisodeCard(
                                    item = ep,
                                    seriesName = screen.name,
                                    modifier = epMod,
                                    focus = ep.id == focusEpisodeId,
                                    onFocused = { initialFocusDone = true },
                                    onClick = { vm.rememberFocus(key, ep.id); vm.openItem(ep) },
                                )
                            }
                        }
                    }
                    ErrorText(state.error)
                }
            }

            wide -> {
                val gridState = rememberLazyGridState()
                Column(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    topBar()
                    backdropHeader {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BackRow(vm, "")
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                posterArt(posterWidthDp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    metaBlock(false)
                                    actionsBlock(false)
                                    plotBlock(false)
                                }
                            }
                        }
                    }
                    seasonChipsRow()
                    if (visibleEpisodes.isNotEmpty()) {
                        vm.plugins.seasonActions.forEach { it(visibleEpisodes) }
                    }
                    if (episodes.isEmpty() && !state.busy) {
                        Muted(stringResource(Res.string.client_library_empty))
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(WIDE_EPISODE_GRID_MIN_WIDTH),
                        state = gridState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        items(visibleEpisodes, key = { it.id }) { ep ->
                            SeriesEpisodeCard(
                                item = ep,
                                seriesName = screen.name,
                                onClick = { vm.rememberFocus(key, ep.id); vm.openItem(ep) },
                            )
                        }
                    }
                    ErrorText(state.error)
                }
            }

            else -> {
                // Phone (narrow non-TV): single smooth vertical LazyColumn (header + season chips + episodes).
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    item(key = "seriesPhoneHeader") {
                        topBar()
                        backdropHeader {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                BackRow(vm, "")
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    posterArt(posterWidthDp)
                                }
                                metaBlock(false)
                                actionsBlock(true)
                                plotBlock(false)
                            }
                        }
                    }
                    if (bySeason.isNotEmpty()) {
                        item(key = "seriesPhoneSeasons") {
                            seasonChipsRow()
                        }
                    }
                    if (visibleEpisodes.isNotEmpty() && vm.plugins.seasonActions.isNotEmpty()) {
                        item(key = "seriesPhoneSeasonActions") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                vm.plugins.seasonActions.forEach { it(visibleEpisodes) }
                            }
                        }
                    }
                    if (episodes.isEmpty() && !state.busy) {
                        item(key = "seriesPhoneEmpty") {
                            Muted(stringResource(Res.string.client_library_empty))
                        }
                    }
                    items(visibleEpisodes, key = { it.id }) { ep ->
                        SeriesEpisodeListRow(
                            item = ep,
                            seriesName = screen.name,
                            onClick = { vm.rememberFocus(key, ep.id); vm.openItem(ep) },
                        )
                    }
                    if (state.error != null) {
                        item(key = "seriesPhoneError") { ErrorText(state.error) }
                    }
                }
            }
        }
    }
}

private fun isSeasonItemVisible(state: LazyListState, index: Int): Boolean {
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= info.viewportStartOffset && (item.offset + item.size) <= info.viewportEndOffset
}

@Composable
private fun rememberEpisodeLine2(item: Item, watched: Boolean, remainingMs: Long?): String {
    val cachedInfo = LocalItemMediaInfo.current(item.id)
    val loadInfo = LocalLoadItemMediaInfo.current
    var loadedInfo by remember(item.id) { mutableStateOf<MediaInfo?>(null) }
    val needDuration = item.durationMs == null && cachedInfo?.durationMs == null && remainingMs == null && !watched
    LaunchedEffect(item.id, needDuration) {
        if (needDuration && loadedInfo == null) {
            loadedInfo = loadInfo(item)
        }
    }
    val durationMs = item.durationMs?.takeIf { it > 0L }
        ?: (loadedInfo ?: cachedInfo)?.durationMs?.takeIf { it > 0L }
    return when {
        !item.available -> stringResource(Res.string.client_item_unavailable)
        watched -> stringResource(Res.string.client_item_watched)
        remainingMs != null && remainingMs > 0L -> formatRemainingLabel(remainingMs)
        durationMs != null -> formatDurationLabel(durationMs).orEmpty()
        item.size > 0L -> formatSize(item.size)
        else -> ""
    }
}

@Composable
private fun SeriesEpisodeCard(
    item: Item,
    seriesName: String,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val progress = LocalCardProgress.current(item.id)
    val remainingMs = LocalCardRemainingMs.current(item.id)?.takeIf { it > 0L }
    val watched = LocalCardWatched.current(item.id)
    val numberedText = item.episode?.takeIf { it > 0 }?.let {
        stringResource(Res.string.client_episode_numbered, it.toString())
    }.orEmpty()
    val line1 = seriesEpisodeLine1(item, seriesName, numberedText)
    val line2 = rememberEpisodeLine2(item, watched, remainingMs)

    val loadPoster = LocalCardImage.current
    val loadBackdrop = LocalCardBackdrop.current
    val peekPoster = LocalPeekCardImage.current
    val peekBackdrop = LocalPeekCardBackdrop.current
    val widthPx = with(LocalDensity.current) { EPISODE_PICTURE_WIDTH.roundToPx() }
    val initialArt = remember(item.id, widthPx) {
        peekBackdrop(item, widthPx) ?: peekPoster(item, widthPx)
    }
    val art by produceState<ImageBitmap?>(initialArt, item.id, widthPx) {
        if (initialArt != null) {
            value = initialArt
            return@produceState
        }
        suspend fun fetch(): ImageBitmap? = loadBackdrop(item, widthPx) ?: loadPoster(item, widthPx)
        value = fetch()
        for (wait in POSTER_RETRY_MILLIS) {
            if (value != null) break
            delay(wait)
            value = fetch()
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val hoverScale = if (!isTv && !focused && hovered) 1.015f else 1f
    val baseTint = MaterialTheme.colorScheme.surfaceVariant
    val secondaryTint = MaterialTheme.colorScheme.secondary

    Column(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(EPISODE_ASPECT)
                .graphicsLayer { scaleX = hoverScale; scaleY = hoverScale }
                .cardFocusFrame(focused, isTv = isTv, shape = PictureShape)
                .clip(PictureShape)
                .background(Brush.linearGradient(listOf(secondaryTint, baseTint))),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = art
            val fade = Modifier.fadeInWhenLoaded(bmp != null, skipFade = initialArt != null)
            if (bmp != null) {
                Image(
                    bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(fade),
                )
            } else {
                Text(
                    item.episode?.takeIf { it > 0 }?.toString() ?: seriesName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
            if (!isTv && hovered) {
                Box(Modifier.fillMaxSize().background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)))
            }
            if (watched) {
                WatchedBadge(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    size = 22.dp,
                )
            }
            if (!watched && progress != null && progress > 0f) {
                MediaProgressBar(
                    progress = progress,
                    height = if (isTv) LookTokens.ProgressHeightTv else LookTokens.ProgressHeightDefault,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                breakableName(line1),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (line2.isNotEmpty()) {
                Text(
                    line2,
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    LaunchedEffect(focus) {
        if (focus) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
}

@Composable
private fun SeriesEpisodeListRow(
    item: Item,
    seriesName: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val progress = LocalCardProgress.current(item.id)
    val remainingMs = LocalCardRemainingMs.current(item.id)?.takeIf { it > 0L }
    val watched = LocalCardWatched.current(item.id)
    val numberedText = item.episode?.takeIf { it > 0 }?.let {
        stringResource(Res.string.client_episode_numbered, it.toString())
    }.orEmpty()
    val line1 = seriesEpisodeLine1(item, seriesName, numberedText)
    val line2 = rememberEpisodeLine2(item, watched, remainingMs)

    val loadPoster = LocalCardImage.current
    val loadBackdrop = LocalCardBackdrop.current
    val peekPoster = LocalPeekCardImage.current
    val peekBackdrop = LocalPeekCardBackdrop.current
    val thumbWidth = 120.dp
    val widthPx = with(LocalDensity.current) { thumbWidth.roundToPx() }
    val initialArt = remember(item.id, widthPx) {
        peekBackdrop(item, widthPx) ?: peekPoster(item, widthPx)
    }
    val art by produceState<ImageBitmap?>(initialArt, item.id, widthPx) {
        if (initialArt != null) {
            value = initialArt
            return@produceState
        }
        value = loadBackdrop(item, widthPx) ?: loadPoster(item, widthPx)
    }

    Row(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant, CardShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CardShape)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(thumbWidth)
                .aspectRatio(EPISODE_ASPECT)
                .clip(PictureShape)
                .background(MaterialTheme.colorScheme.secondary),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = art
            val fade = Modifier.fadeInWhenLoaded(bmp != null, skipFade = initialArt != null)
            if (bmp != null) {
                Image(
                    bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(fade),
                )
            } else {
                Text(
                    item.episode?.takeIf { it > 0 }?.toString() ?: seriesName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (watched) {
                WatchedBadge(
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                    size = 20.dp,
                )
            }
            if (!watched && progress != null && progress > 0f) {
                MediaProgressBar(
                    progress = progress,
                    height = LookTokens.ProgressHeightDefault,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                breakableName(line1),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (line2.isNotEmpty()) {
                Text(
                    line2,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
