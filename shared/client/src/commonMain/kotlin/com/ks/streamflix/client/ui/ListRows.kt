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
import com.ks.streamflix.client.resources.client_series_seasons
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


internal fun formatListDuration(durationMs: Long): String? {
    if (durationMs <= 0L) return null
    val totalMinutes = ((durationMs + 30_000L) / 60_000L).coerceAtLeast(1L)
    val h = totalMinutes / 60L
    val m = totalMinutes % 60L
    return when {
        h > 0L && m > 0L -> "$h h $m min"
        h > 0L -> "$h h"
        else -> "$m min"
    }
}

internal fun formatListRating(rating: Double): String? {
    if (!rating.isFinite() || rating <= 0.0) return null
    val tenths = kotlin.math.round(rating * 10.0).toInt()
    val whole = tenths / 10
    val frac = tenths % 10
    return "★ $whole.$frac"
}

@Composable
internal fun SeriesListRow(series: SeriesGroup, modifier: Modifier = Modifier, focus: Boolean = false, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    val episodeCount = series.episodes.size
    val seasonCount = remember(series.episodes) {
        series.episodes.mapNotNull { it.season?.takeIf { s -> s > 0 } }.distinct().size
    }
    val genres = remember(series.episodes) {
        series.episodes.firstNotNullOfOrNull { ep ->
            ep.genres?.map(String::trim)?.filter(String::isNotEmpty)?.take(2)?.takeIf { it.isNotEmpty() }
        }
    }
    val detail = buildList {
        if (seasonCount > 0) add(pluralStringResource(Res.plurals.client_series_seasons, seasonCount, seasonCount.toString()))
        if (episodeCount > 0) add(pluralStringResource(Res.plurals.client_series_episodes, episodeCount, episodeCount.toString()))
        genres?.let { add(it.joinToString(", ")) }
    }.joinToString(" · ")
    MediaListRow(
        picture = series.episodes.first(),
        initial = series.name,
        title = series.name,
        detail = detail,
        plotLine = null,
        thumbWidth = if (isTv) 36.dp else 56.dp,
        aspectRatio = POSTER_ASPECT,
        preferBackdrop = false,
        modifier = modifier,
        focus = focus,
        onFocused = onFocused,
        onClick = onClick,
    )
}

@Composable
internal fun ItemListRow(item: Item, modifier: Modifier = Modifier, focus: Boolean = false, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    val (thumbWidth, aspect) = when (item.kind) {
        ItemKind.MOVIE -> (if (isTv) 36.dp else 56.dp) to POSTER_ASPECT
        ItemKind.EPISODE -> (if (isTv) 96.dp else 128.dp) to EPISODE_ASPECT
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> (if (isTv) 54.dp else 64.dp) to SQUARE_ASPECT
    }
    val detail = if (!item.available) {
        stringResource(Res.string.client_item_unavailable)
    } else when (item.kind) {
        ItemKind.MOVIE -> buildList {
            item.year?.takeIf { it > 0 }?.let { add(it.toString()) }
            item.durationMs?.let { formatDurationLabel(it) }?.let(::add)
            item.rating?.let(::formatListRating)?.let(::add)
            item.genres?.map(String::trim)?.filter(String::isNotEmpty)?.take(2)?.takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
        }.joinToString(" · ")
        ItemKind.EPISODE -> buildList {
            item.year?.takeIf { it > 0 }?.let { add(it.toString()) }
            item.durationMs?.let { formatDurationLabel(it) }?.let(::add)
            item.rating?.let(::formatListRating)?.let(::add)
        }.joinToString(" · ")
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT ->
            listOfNotNull(subtitle(item).ifEmpty { null }, formatSize(item.size)).joinToString(" · ")
    }
    val plotLine = if (item.available && (item.kind == ItemKind.MOVIE || item.kind == ItemKind.EPISODE)) {
        item.plotLine?.replace(Regex("\\s+"), " ")?.trim()?.ifEmpty { null }
    } else {
        null
    }
    MediaListRow(
        picture = item,
        initial = item.series ?: item.title,
        title = displayTitle(item),
        detail = detail,
        plotLine = plotLine,
        thumbWidth = thumbWidth,
        aspectRatio = aspect,
        preferBackdrop = item.kind == ItemKind.EPISODE,
        modifier = modifier,
        focus = focus,
        onFocused = onFocused,
        onClick = onClick,
    )
}

@Composable
internal fun MediaListRow(
    picture: Item,
    initial: String,
    title: String,
    detail: String,
    thumbWidth: androidx.compose.ui.unit.Dp,
    aspectRatio: Float,
    preferBackdrop: Boolean,
    modifier: Modifier,
    focus: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    plotLine: String? = null,
) {
    val isTv = LocalIsTv.current
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .border(if (focused) 2.dp else 1.dp, if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant, CardShape)
            .clip(CardShape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (isTv) 10.dp else 12.dp, vertical = if (isTv) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 14.dp),
    ) {
        val loadPoster = LocalCardImage.current
        val loadBackdrop = LocalCardBackdrop.current
        val peekPoster = LocalPeekCardImage.current
        val peekBackdrop = LocalPeekCardBackdrop.current
        val widthPx = with(LocalDensity.current) { thumbWidth.roundToPx() }
        val initialPoster = remember(picture.id, preferBackdrop, widthPx) {
            if (preferBackdrop) peekBackdrop(picture, widthPx) ?: peekPoster(picture, widthPx) else peekPoster(picture, widthPx)
        }
        val poster by produceState<ImageBitmap?>(initialPoster, picture.id, preferBackdrop, widthPx) {
            if (initialPoster != null) {
                value = initialPoster
                return@produceState
            }
            suspend fun fetch(): ImageBitmap? =
                if (preferBackdrop) loadBackdrop(picture, widthPx) ?: loadPoster(picture, widthPx) else loadPoster(picture, widthPx)
            value = fetch()
            for (wait in POSTER_RETRY_MILLIS) { if (value != null) break; delay(wait); value = fetch() }
        }
        Box(
            Modifier.width(thumbWidth).aspectRatio(aspectRatio).clip(PictureShape).background(MaterialTheme.colorScheme.secondary),
            contentAlignment = Alignment.Center,
        ) {
            val image = poster
            val imgFade = Modifier.fadeInWhenLoaded(image != null, skipFade = initialPoster != null)
            if (image != null) {
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (picture.kind == ItemKind.DOCUMENT) Alignment.TopCenter else Alignment.Center,
                    modifier = Modifier.fillMaxSize().then(imgFade),
                )
            } else {
                Text(
                    initial.take(1).uppercase(),
                    style = if (isTv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (isTv) 1.dp else 3.dp)) {
            Text(
                breakableName(title),
                style = if (isTv) MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp) else MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = if (isTv) MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp) else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!plotLine.isNullOrBlank()) {
                Text(
                    plotLine,
                    style = if (isTv) MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp) else MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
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
internal fun ListRow(title: String, detail: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxWidth().focusRing().border(1.dp, MaterialTheme.colorScheme.outline, CardShape).clickable(onClick = onClick).padding(12.dp),
    ) {
        Text(title, fontWeight = FontWeight.Medium)
        detail?.let { Muted(it) }
    }
}
