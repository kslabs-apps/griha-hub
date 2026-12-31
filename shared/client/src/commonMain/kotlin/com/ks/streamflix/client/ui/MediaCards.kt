package com.ks.streamflix.client.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.MediaInfo
import androidx.compose.ui.unit.sp
import com.ks.streamflix.client.PlayRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.FlowRow
import com.ks.streamflix.client.playback.LocalPlayerJumps
import com.ks.streamflix.client.playback.PlayerJumps
import com.ks.streamflix.client.resources.client_search_title
import com.ks.streamflix.client.resources.client_series_episodes
import com.ks.streamflix.client.resources.client_series_season
import com.ks.streamflix.client.resources.client_library_unavailable
import com.ks.streamflix.client.resources.details_attribution_tmdb
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import com.ks.streamflix.api.PairingLink
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.ProfilesApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import com.ks.streamflix.client.plugin.ImageCache
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.ks.streamflix.client.resources.client_item_watched
import com.ks.streamflix.client.resources.client_item_next_episode
import com.ks.streamflix.client.resources.client_item_previous_episode
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ks.streamflix.api.Item
import com.ks.streamflix.client.breakableName
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.ProvideLanguage
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.allStringResources
import com.ks.streamflix.client.resources.client_connect_address
import com.ks.streamflix.client.resources.client_connect_address_hint
import com.ks.streamflix.client.resources.client_connect_found
import com.ks.streamflix.client.resources.client_connect_heading
import com.ks.streamflix.client.resources.client_connect_none
import com.ks.streamflix.client.resources.client_connect_purpose
import com.ks.streamflix.client.resources.client_connect_search_again
import com.ks.streamflix.client.resources.client_connect_searching
import com.ks.streamflix.client.resources.client_connect_needs_local_network
import com.ks.streamflix.client.resources.client_connect_find_servers
import com.ks.streamflix.client.resources.client_connect_submit
import com.ks.streamflix.client.resources.client_field_name
import com.ks.streamflix.client.resources.client_field_password
import com.ks.streamflix.client.resources.client_home_empty
import com.ks.streamflix.client.resources.client_home_my_media
import com.ks.streamflix.client.resources.client_home_heading
import com.ks.streamflix.client.resources.client_home_see_all
import com.ks.streamflix.client.resources.client_item_ends_at
import com.ks.streamflix.client.resources.client_item_left_hm
import com.ks.streamflix.client.resources.client_item_left_m
import com.ks.streamflix.client.resources.client_library_count
import com.ks.streamflix.client.resources.client_library_count_documents
import com.ks.streamflix.client.resources.client_library_count_music_videos
import com.ks.streamflix.client.resources.client_library_count_shows
import com.ks.streamflix.client.resources.client_photos_count
import com.ks.streamflix.client.resources.client_songs_count
import com.ks.streamflix.client.resources.client_library_kind_documents
import com.ks.streamflix.client.resources.client_library_kind_movies
import com.ks.streamflix.client.resources.client_library_kind_music_videos
import com.ks.streamflix.client.resources.client_library_kind_photos
import com.ks.streamflix.client.resources.client_library_kind_shows
import com.ks.streamflix.client.resources.client_library_kind_songs
import com.ks.streamflix.client.resources.client_episode_numbered
import com.ks.streamflix.client.resources.client_item_episode
import com.ks.streamflix.client.resources.client_item_open_file
import com.ks.streamflix.client.resources.client_item_play
import com.ks.streamflix.client.resources.client_item_resume
import com.ks.streamflix.client.resources.client_item_start_over
import com.ks.streamflix.client.resources.client_library_empty
import com.ks.streamflix.client.resources.client_library_sort_recent
import com.ks.streamflix.client.resources.client_library_sort_title
import com.ks.streamflix.client.resources.client_library_sort_unwatched
import com.ks.streamflix.client.resources.client_problems_list_title
import com.ks.streamflix.client.resources.client_problems_queued_offline
import com.ks.streamflix.client.resources.client_problems_report_title
import com.ks.streamflix.client.resources.client_problems_saved
import com.ks.streamflix.client.resources.client_settings_change_server
import com.ks.streamflix.client.resources.client_profiles_current
import com.ks.streamflix.client.resources.client_profiles_heading
import com.ks.streamflix.client.resources.client_profiles_locked
import com.ks.streamflix.client.resources.client_profiles_pin
import com.ks.streamflix.client.resources.client_profiles_submit
import com.ks.streamflix.client.resources.client_settings_language_system
import com.ks.streamflix.client.resources.client_settings_server_profile
import com.ks.streamflix.client.resources.client_profiles_watching
import com.ks.streamflix.client.resources.client_settings_device
import com.ks.streamflix.client.resources.client_settings_server
import com.ks.streamflix.client.resources.client_settings_sign_out
import com.ks.streamflix.client.resources.client_settings_user
import com.ks.streamflix.client.resources.client_settings_version
import com.ks.streamflix.client.resources.client_sign_in_heading
import com.ks.streamflix.client.resources.client_item_unavailable
import com.ks.streamflix.client.resources.client_item_drive_missing
import com.ks.streamflix.client.resources.client_pair_heading
import com.ks.streamflix.client.resources.client_pair_intro
import com.ks.streamflix.client.resources.client_pair_name
import com.ks.streamflix.client.resources.client_pair_pin
import com.ks.streamflix.client.resources.client_pair_submit
import com.ks.streamflix.client.resources.client_qr_address
import com.ks.streamflix.client.resources.client_qr_heading
import com.ks.streamflix.client.resources.client_qr_open
import com.ks.streamflix.client.resources.client_qr_paste
import com.ks.streamflix.client.resources.client_qr_paste_help
import com.ks.streamflix.client.resources.client_qr_server_id
import com.ks.streamflix.client.resources.client_qr_warning
import com.ks.streamflix.client.resources.common_cancel
import com.ks.streamflix.client.resources.common_remove
import com.ks.streamflix.client.resources.client_servers_add
import com.ks.streamflix.client.resources.client_servers_heading
import com.ks.streamflix.client.resources.client_server_offline
import com.ks.streamflix.client.resources.client_server_offline_yours
import com.ks.streamflix.client.resources.client_item_play_offline
import com.ks.streamflix.client.resources.client_servers_in_use
import com.ks.streamflix.client.resources.client_servers_use
import com.ks.streamflix.client.resources.client_servers_remove_help
import com.ks.streamflix.client.resources.client_servers_remove_question
import com.ks.streamflix.client.resources.client_servers_signed_out
import com.ks.streamflix.client.resources.client_sign_in_submit
import com.ks.streamflix.client.resources.common_back
import com.ks.streamflix.client.resources.client_settings_appearance
import com.ks.streamflix.client.resources.client_layout_grid
import com.ks.streamflix.client.resources.client_layout_list
import com.ks.streamflix.client.resources.client_layout_title
import com.ks.streamflix.client.resources.client_settings_playback
import com.ks.streamflix.client.resources.client_settings_rotation_follow
import com.ks.streamflix.client.resources.client_settings_rotation_hint
import com.ks.streamflix.client.resources.client_settings_rotation_landscape
import com.ks.streamflix.client.resources.client_settings_rotation_title
import com.ks.streamflix.client.resources.client_settings_rotation_upright
import com.ks.streamflix.client.settings.RotationChoices
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.resources.client_settings_theme_dark_desc
import com.ks.streamflix.client.resources.client_settings_theme_light_desc
import com.ks.streamflix.client.resources.client_settings_theme_system_desc
import com.ks.streamflix.client.resources.common_theme_dark
import com.ks.streamflix.client.resources.common_theme_light
import com.ks.streamflix.client.resources.common_theme_system
import com.ks.streamflix.client.resources.common_theme_title
import com.ks.streamflix.client.resources.common_language
import com.ks.streamflix.client.resources.common_language_english
import com.ks.streamflix.client.resources.common_language_hindi
import com.ks.streamflix.client.resources.common_language_system
import com.ks.streamflix.client.resources.client_server_looking
import com.ks.streamflix.client.resources.client_server_looking_yours
import com.ks.streamflix.client.resources.client_server_pair_again
import com.ks.streamflix.client.resources.client_server_identity_changed
import com.ks.streamflix.client.resources.client_server_unable
import com.ks.streamflix.client.resources.client_server_unable_yours
import com.ks.streamflix.client.resources.common_retry
import com.ks.streamflix.client.resources.common_settings
import com.ks.streamflix.client.settings.LanguageChoice
import com.ks.streamflix.client.settings.LayoutMode
import com.ks.utility.theme.ThemeMode
import com.ks.streamflix.client.settings.resolveLanguage
import org.jetbrains.compose.resources.stringResource


/** A card whose picture did not come is asked again after each of these waits (SF-095). */
internal val POSTER_RETRY_MILLIS = listOf(8_000L, 30_000L)

/** Poster cards (movies, series) use 2:3 portrait artwork; episode stills use 16:9; songs, photos and files use 1:1. */
internal val CARD_WIDTH = 152.dp
internal val TV_CARD_WIDTH = 112.dp
internal val EPISODE_CARD_WIDTH = 240.dp
internal val WIDE_CONTINUE_WIDTH_TV = 208.dp
internal val WIDE_CONTINUE_WIDTH = 224.dp
internal val MY_MEDIA_CARD_WIDTH = 148.dp
internal val MY_MEDIA_CARD_WIDTH_TV = 140.dp
internal const val POSTER_ASPECT = 2f / 3f
internal const val EPISODE_ASPECT = 16f / 9f
internal const val SQUARE_ASPECT = 1f
internal val CARD_PICTURE_WIDTH = 160.dp
internal val EPISODE_PICTURE_WIDTH = 240.dp
internal val PictureShape = RoundedCornerShape(12.dp)

/**
 * A horizontal row of item cards; [restoreId] gets the focus (back after returning to this screen),
 * and [onFocused] is called whenever one of its cards gets the focus.
 */
@Composable
fun ItemRow(items: List<Item>, restoreId: Long?, onFocused: () -> Unit = {}, open: (Item) -> Unit) {
    ItemRow(items = items, restoreId = restoreId, onFocused = onFocused, wideOnly = false, open = open)
}

@Composable
fun ItemRow(items: List<Item>, restoreId: Long?, onFocused: () -> Unit = {}, wideOnly: Boolean, open: (Item) -> Unit) {
    val isTv = LocalIsTv.current
    val homeInset = LocalHomeHorizontalInset.current
    val rowInset = if (isTv) 8.dp else 6.dp
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp),
        contentPadding = PaddingValues(horizontal = homeInset + rowInset, vertical = if (isTv) 8.dp else 6.dp),
    ) {
        items(items, key = { it.id }) { item ->
            val width = when {
                wideOnly -> if (isTv) WIDE_CONTINUE_WIDTH_TV else WIDE_CONTINUE_WIDTH
                item.kind == ItemKind.EPISODE -> EPISODE_CARD_WIDTH
                isTv -> TV_CARD_WIDTH
                else -> CARD_WIDTH
            }
            ItemCard(item, Modifier.width(width), focus = item.id == restoreId, onFocused = onFocused, forceWide = wideOnly) { open(item) }
        }
    }
}


private val RAW_SEASON_EPISODE_PATTERN = Regex("""(?i)^\s*s\d{1,3}[\s._-]*e\d{1,4}\s*$""")
private val RAW_EPISODE_NUMBER_PATTERN = Regex("""(?i)^\s*(episode|एपिसोड|ep\.?)\s*\d+\s*$""")

/** True when [raw] carries no custom/TMDB episode name beyond blank, `S#E#`, or `"Episode N"`. */
internal fun isGenericEpisodeName(raw: String?): Boolean {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    if (RAW_SEASON_EPISODE_PATTERN.matches(trimmed)) return true
    if (RAW_EPISODE_NUMBER_PATTERN.matches(trimmed)) return true
    return false
}

@Composable
internal fun formatRemainingLabel(remainingMs: Long): String {
    val totalMin = ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0L) stringResource(Res.string.client_item_left_hm, h.toString(), m.toString())
    else stringResource(Res.string.client_item_left_m, totalMin.toString())
}

@Composable
fun ItemCard(
    item: Item,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    onFocused: () -> Unit = {},
    forceWide: Boolean = false,
    compact: Boolean = false,
    inSeriesPage: Boolean = false,
    onClick: () -> Unit,
) {
    val aspect = if (forceWide) EPISODE_ASPECT else when (item.kind) {
        ItemKind.MOVIE -> POSTER_ASPECT
        ItemKind.EPISODE -> EPISODE_ASPECT
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> SQUARE_ASPECT
    }
    val cachedDetails = if (inSeriesPage && item.kind == ItemKind.EPISODE) LocalItemDetails.current(item.id) else null
    val cachedInfo = if (inSeriesPage && item.kind == ItemKind.EPISODE) LocalItemMediaInfo.current(item.id) else null
    var epDetails by remember(item.id, inSeriesPage) { mutableStateOf<ItemDetails?>(null) }
    var epInfo by remember(item.id, inSeriesPage) { mutableStateOf<MediaInfo?>(null) }
    var metaLoaded by remember(item.id, inSeriesPage) { mutableStateOf(cachedDetails != null && cachedInfo != null) }
    val shownDetails = epDetails ?: cachedDetails
    val shownInfo = epInfo ?: cachedInfo
    if (inSeriesPage && item.kind == ItemKind.EPISODE) {
        val loadDetails = LocalLoadItemDetails.current
        val loadInfo = LocalLoadItemMediaInfo.current
        LaunchedEffect(item.id, cachedDetails, cachedInfo) {
            if (shownDetails == null || shownInfo == null) {
                coroutineScope {
                    val detailsDeferred = if (shownDetails == null) async { loadDetails(item) } else null
                    val infoDeferred = if (shownInfo == null) async { loadInfo(item) } else null
                    if (detailsDeferred != null) epDetails = detailsDeferred.await()
                    if (infoDeferred != null) epInfo = infoDeferred.await()
                }
            }
            metaLoaded = true
        }
    }
    val remaining = LocalCardRemainingMs.current(item.id)?.takeIf { it > 0L }
    val detail = when {
        !item.available -> stringResource(Res.string.client_item_unavailable)
        inSeriesPage && item.kind == ItemKind.EPISODE -> {
            if (remaining != null) {
                formatRemainingLabel(remaining)
            } else {
                val parts = buildList {
                    shownInfo?.durationMs?.takeIf { it > 0L }?.let { formatDurationLabel(it) }?.let(::add)
                    shownDetails?.plot?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                }
                when {
                    parts.isNotEmpty() -> parts.joinToString(" · ")
                    !metaLoaded && shownDetails == null && shownInfo == null -> ""
                    else -> formatSize(item.size)
                }
            }
        }
        remaining != null -> {
            val left = formatRemainingLabel(remaining)
            val ep = if (item.kind == ItemKind.EPISODE && !item.series.isNullOrBlank()) "${item.series} · $left" else left
            ep
        }
        else -> subtitle(item)
    }
    // C6 / R9: an episode without a custom/TMDB name (including "Series S02E02") shows clean "Episode N" / "एपिसोड N".
    val cardTitle = if (item.kind == ItemKind.EPISODE) {
        val raw = item.displayTitle?.takeIf { it.isNotBlank() } ?: item.title
        val stripped = item.series?.takeIf { it.isNotBlank() }?.let { stripLeadingSeriesName(raw, it) } ?: raw
        if (item.episode != null && item.episode!! > 0 && (isGenericEpisodeName(raw) || isGenericEpisodeName(stripped))) {
            stringResource(Res.string.client_episode_numbered, item.episode.toString())
        } else {
            raw
        }
    } else {
        displayTitle(item)
    }
    // J2: films/items NEVER show an unwatched count badge.
    PosterCard(
        item, (item.series ?: item.title), cardTitle,
        detail,
        modifier, focus, onFocused,
        aspectRatio = aspect,
        preferBackdrop = forceWide || item.kind == ItemKind.EPISODE,
        forceWide = forceWide,
        unwatchedBadge = null,
        watchedOverride = null,
        compact = compact,
        onClick = onClick,
    )
}

/** Returns unwatched episode count for a Series card, or null while library progress is pending or when all are watched. */
internal fun seriesUnwatchedCount(
    episodes: List<Item>,
    libraryLoaded: Boolean,
    isWatched: (Long) -> Boolean,
): Int? {
    if (!libraryLoaded || episodes.isEmpty()) return null
    val count = episodes.count { !isWatched(it.id) }
    return count.takeIf { it > 0 }
}

/** A series: its first episode's poster, its name, episode count, and unwatched count badge (or tick when all watched). */
@Composable
internal fun SeriesCard(
    series: SeriesGroup,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    onFocused: () -> Unit = {},
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val count = series.episodes.size
    val isWatched = LocalCardWatched.current
    val libraryLoaded = series.episodes.firstOrNull()?.let { LocalLibraryWatchedLoaded.current(it.libraryId) } ?: true
    val unwatchedBadge by remember(series.episodes, libraryLoaded, isWatched) {
        derivedStateOf { seriesUnwatchedCount(series.episodes, libraryLoaded, isWatched) }
    }
    val allWatched = libraryLoaded && series.episodes.isNotEmpty() && unwatchedBadge == null
    PosterCard(
        series.episodes.first(), series.name, series.name,
        pluralStringResource(Res.plurals.client_series_episodes, count, count.toString()),
        modifier, focus, onFocused,
        aspectRatio = POSTER_ASPECT,
        preferBackdrop = false,
        forceWide = false,
        unwatchedBadge = unwatchedBadge,
        watchedOverride = if (libraryLoaded) allWatched else false,
        compact = compact,
        onClick = onClick,
    )
}

@Composable
internal fun SeriesRow(series: List<SeriesGroup>, restoreId: Long?, onFocused: () -> Unit, open: (SeriesGroup) -> Unit) {
    val isTv = LocalIsTv.current
    val homeInset = LocalHomeHorizontalInset.current
    val rowInset = if (isTv) 8.dp else 6.dp
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp),
        contentPadding = PaddingValues(horizontal = homeInset + rowInset, vertical = if (isTv) 8.dp else 6.dp),
    ) {
        items(series, key = { it.episodes.first().id }) { one ->
            SeriesCard(one, Modifier.width(if (isTv) TV_CARD_WIDTH else CARD_WIDTH), focus = one.episodes.first().id == restoreId, onFocused = onFocused) { open(one) }
        }
    }
}

private class CardArt(val bitmap: ImageBitmap, val isPosterFallback: Boolean)

@Composable
internal fun PosterCard(
    picture: Item,
    initial: String,
    title: String,
    detail: String,
    modifier: Modifier,
    focus: Boolean,
    onFocused: () -> Unit,
    aspectRatio: Float = POSTER_ASPECT,
    preferBackdrop: Boolean = false,
    forceWide: Boolean = false,
    unwatchedBadge: Int? = null,
    watchedOverride: Boolean? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    val progress = LocalCardProgress.current(picture.id)
    val watched = watchedOverride ?: LocalCardWatched.current(picture.id)
    val baseTint = MaterialTheme.colorScheme.surfaceVariant
    val secondaryTint = MaterialTheme.colorScheme.secondary
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val hoverScale = if (!isTv && !focused && hovered) 1.015f else 1f
    Column(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp),
    ) {
        // The poster (or episode still) from the metadata plugins, loaded at the card's size; the initial until then, or without one.
        val loadPoster = LocalCardImage.current
        val loadBackdrop = LocalCardBackdrop.current
        val peekPoster = LocalPeekCardImage.current
        val peekBackdrop = LocalPeekCardBackdrop.current
        val peekBlurred = LocalPeekCardBlurredImage.current
        val loadBlurred = LocalCardBlurredImage.current
        val isFrame = LocalCardImageIsFrame.current(picture)
        val widthPx = with(LocalDensity.current) { (if (preferBackdrop || forceWide) EPISODE_PICTURE_WIDTH else CARD_PICTURE_WIDTH).roundToPx() }
        val initialArt = remember(picture.id, preferBackdrop, forceWide, widthPx) {
            when {
                forceWide -> peekBackdrop(picture, widthPx)?.let { CardArt(it, isPosterFallback = false) }
                    ?: peekPoster(picture, widthPx)?.let { CardArt(it, isPosterFallback = true) }
                preferBackdrop -> (peekBackdrop(picture, widthPx) ?: peekPoster(picture, widthPx))?.let { CardArt(it, isPosterFallback = false) }
                else -> peekPoster(picture, widthPx)?.let { CardArt(it, isPosterFallback = false) }
            }
        }
        val cardArt by produceState<CardArt?>(initialArt, picture.id, preferBackdrop, forceWide, widthPx) {
            suspend fun fetch(): CardArt? = when {
                forceWide -> {
                    val bd = loadBackdrop(picture, widthPx)
                    if (bd != null) CardArt(bd, isPosterFallback = false)
                    else loadPoster(picture, widthPx)?.let { CardArt(it, isPosterFallback = true) }
                }
                preferBackdrop -> {
                    (loadBackdrop(picture, widthPx) ?: loadPoster(picture, widthPx))?.let { CardArt(it, isPosterFallback = false) }
                }
                else -> loadPoster(picture, widthPx)?.let { CardArt(it, isPosterFallback = false) }
            }
            if (initialArt != null && !initialArt.isPosterFallback) {
                value = initialArt
                return@produceState
            }
            value = fetch() ?: initialArt
            // Asked again: a first picture can take the server longer than a request waits (and a thumbnail not there once may be later).
            for (wait in POSTER_RETRY_MILLIS) { if (value != null) break; delay(wait); value = fetch() }
        }
        val bgBrush = if (cardArt?.isPosterFallback == true) {
            val darkCard = if (isDark) Color(0xFF0E1117) else Color(0xFF1A1F28)
            Brush.linearGradient(listOf(darkCard, darkCard))
        } else {
            Brush.linearGradient(listOf(secondaryTint, baseTint))
        }
        // F1: cardFocusFrame (scale + border) BEFORE clip so the enlarged ring is never clipped at the sides.
        val isPlaceholder = cardArt == null
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .graphicsLayer { scaleX = hoverScale; scaleY = hoverScale }
                .cardFocusFrame(focused, isTv = isTv, shape = PictureShape)
                .clip(PictureShape)
                .background(bgBrush)
                .then(
                    if (isPlaceholder) Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), PictureShape)
                        .testTag("poster-placeholder")
                    else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val art = cardArt
            val initialBlur = remember(picture.id, widthPx, art?.isPosterFallback, art?.bitmap) {
                if (art?.isPosterFallback == true) peekBlurred(picture, widthPx) else null
            }
            val blurred by produceState<ImageBitmap?>(initialBlur, picture.id, widthPx, art?.isPosterFallback, art?.bitmap) {
                value = if (art?.isPosterFallback == true) initialBlur ?: loadBlurred(picture, widthPx) else null
            }
            val imgFade = Modifier.fadeInWhenLoaded(art != null, skipFade = initialArt != null)
            if (art != null) {
                if (art.isPosterFallback) {
                    // C1 + J3: blurred ~24 px side fill behind dark scrim, sharp centered poster with Fit so heads are never cut off.
                    val sideBlur = blurred
                    if (sideBlur != null) {
                        Image(
                            sideBlur,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.fillMaxSize().then(imgFade).testTag("card-blurred-sides"),
                        )
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    }
                    Image(
                        art.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().then(imgFade),
                    )
                } else {
                    Image(
                        art.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        // B2: document previews show page 1 from the top instead of cropping the blank middle.
                        alignment = if (picture.kind == ItemKind.DOCUMENT) Alignment.TopCenter else Alignment.Center,
                        modifier = Modifier.fillMaxSize().then(imgFade),
                    )
                }
            } else {
                Text(initial.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f))
            }
            if (!isTv && hovered) {
                Box(Modifier.fillMaxSize().background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)))
            }
            // C7: overlay title only when artwork came from a video frame (`frame-posters`), never on a real poster.
            if (art != null && isFrame && !art.isPosterFallback) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .testTag("frame-title-overlay")
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                        .padding(
                            start = 8.dp,
                            end = 8.dp,
                            top = 20.dp,
                            bottom = if (progress != null && progress > 0f) 12.dp else 8.dp,
                        ),
                ) {
                    Text(
                        breakableName(title),
                        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                unwatchedBadge != null && unwatchedBadge > 0 -> UnwatchedCountBadge(
                    count = unwatchedBadge,
                    modifier = Modifier.align(Alignment.TopEnd).padding(if (compact) 6.dp else 8.dp),
                )
                watched -> WatchedBadge(
                    modifier = Modifier.align(Alignment.TopEnd).padding(if (compact) 6.dp else 8.dp),
                    size = if (compact) 20.dp else 24.dp,
                )
            }
            if (progress != null && progress > 0f) {
                MediaProgressBar(
                    progress = progress,
                    height = if (isTv) LookTokens.ProgressHeightTv else LookTokens.ProgressHeightDefault,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)) {
            // A clean title under the artwork without a forced blank second line; TV keeps 1 line so nothing clips.
            val titleStyle = if (compact) MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp) else MaterialTheme.typography.bodyMedium
            val detailStyle = if (compact) MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp) else MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp)
            Text(breakableName(title), style = titleStyle, fontWeight = FontWeight.Medium, maxLines = if (isTv) 1 else 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = detailStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    LaunchedEffect(focus) {
        if (focus) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
}
