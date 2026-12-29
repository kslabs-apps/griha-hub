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
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.ks.streamflix.client.resources.client_wall_position_of_total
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


internal enum class LibrarySort { TITLE, RECENT, UNWATCHED }

internal sealed interface LibraryEntry {
    val focusId: Long
    data class Single(val item: Item) : LibraryEntry { override val focusId: Long get() = item.id }
    data class Series(val group: SeriesGroup) : LibraryEntry { override val focusId: Long get() = group.episodes.first().id }
}

/**
 * Builds the sorted display entries for a library:
 * - `SHOWS`: groups every item into a [LibraryEntry.Series].
 * - `MOVIES` (or any library containing `ItemKind.EPISODE` items, B5c): groups episodes into
 *   [LibraryEntry.Series] cards alongside single movie cards.
 */
internal fun libraryEntries(kind: LibraryKind, items: List<Item>, sort: LibrarySort, isWatched: (Long) -> Boolean): List<LibraryEntry> {
    val raw: List<LibraryEntry> = when {
        kind == LibraryKind.SHOWS -> groupSeries(items).map { LibraryEntry.Series(it) }
        items.any { it.kind == ItemKind.EPISODE } -> {
            val (episodes, singles) = items.partition { it.kind == ItemKind.EPISODE }
            singles.map { LibraryEntry.Single(it) } + groupSeries(episodes).map { LibraryEntry.Series(it) }
        }
        else -> items.map { LibraryEntry.Single(it) }
    }
    fun titleOf(e: LibraryEntry) = when (e) {
        is LibraryEntry.Single -> displayTitle(e.item)
        is LibraryEntry.Series -> e.group.name
    }
    fun recentIdOf(e: LibraryEntry) = when (e) {
        is LibraryEntry.Single -> e.item.id
        is LibraryEntry.Series -> e.group.episodes.maxOf { it.id }
    }
    fun unwatchedOf(e: LibraryEntry) = when (e) {
        is LibraryEntry.Single -> !isWatched(e.item.id)
        is LibraryEntry.Series -> e.group.episodes.any { !isWatched(it.id) }
    }
    return when (sort) {
        LibrarySort.TITLE -> raw.sortedBy { titleOf(it).lowercase() }
        LibrarySort.RECENT -> raw.sortedByDescending(::recentIdOf)
        LibrarySort.UNWATCHED -> raw.filter(::unwatchedOf).sortedBy { titleOf(it).lowercase() }
    }
}

@Composable
internal fun WallChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    )
    Button(
        onClick = onClick,
        colors = colors,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.height(32.dp).focusRing(PillShape),
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
internal fun wallPositionLabel(position: Int, total: Int): String =
    stringResource(Res.string.client_wall_position_of_total, position.toString(), total.toString())

@Composable
internal fun LibraryScreen(vm: AppViewModel, state: UiState, screen: Screen.LibraryPage) {
    val key = "library-${screen.library.id}"
    var layoutSwitched by remember { mutableStateOf(false) }
    var cardHasFocus by remember { mutableStateOf(false) }
    var sort by remember(screen.library.id) { mutableStateOf(LibrarySort.TITLE) }
    val isWatched = LocalCardWatched.current
    val entries = remember(screen.library.kind, state.libraryItems, sort, isWatched) {
        libraryEntries(screen.library.kind, state.libraryItems, sort, isWatched)
    }
    val entryIds = remember(entries) { entries.map { it.focusId } }
    val libTitle = libraryTitle(screen.library)
    val countSuffix = if (entries.isNotEmpty()) " · " + libraryCountLabel(screen.library.kind, entries.size) else ""
    // B1: on TV, fall back to the first entry on first visit (matching SeriesScreen).
    val restore = if (vm.host.isTv && !layoutSwitched) {
        state.lastFocused[key]?.takeIf { it in entryIds } ?: entryIds.firstOrNull()
    } else null
    var focusedEntryId by remember(screen.library.id, entryIds) {
        mutableStateOf(restore ?: entryIds.firstOrNull())
    }
    val focusedIndex = remember(entryIds, focusedEntryId) {
        focusedEntryId?.let { entryIds.indexOf(it) }?.takeIf { it >= 0 } ?: -1
    }
    val focusedEntry = remember(entries, focusedEntryId) {
        entries.firstOrNull { it.focusId == focusedEntryId } ?: entries.firstOrNull()
    }
    val cachedDetailsProvider = LocalItemDetails.current
    val cachedInfoProvider = LocalItemMediaInfo.current
    val loadItemDetails = LocalLoadItemDetails.current
    val loadItemMediaInfo = LocalLoadItemMediaInfo.current
    var selectedDetails by remember { mutableStateOf<ItemDetails?>(null) }
    var selectedInfo by remember { mutableStateOf<MediaInfo?>(null) }
    if (vm.host.isTv) {
        val targetItem = when (val fe = focusedEntry) {
            is LibraryEntry.Single -> fe.item
            is LibraryEntry.Series -> fe.group.episodes.firstOrNull()
            null -> null
        }
        LaunchedEffect(targetItem?.id) {
            if (targetItem == null) {
                selectedDetails = null
                selectedInfo = null
                return@LaunchedEffect
            }
            val immediateDetails = cachedDetailsProvider(targetItem.id)
            val immediateInfo = cachedInfoProvider(targetItem.id)
            selectedDetails = immediateDetails
            selectedInfo = immediateInfo
            delay(120L)
            val loadedDetails = immediateDetails ?: loadItemDetails(targetItem)
            val loadedInfo = immediateInfo ?: loadItemMediaInfo(targetItem)
            selectedDetails = loadedDetails
            selectedInfo = loadedInfo
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 4.dp else 12.dp)) {
        if (vm.host.isTv) {
            // J1: TV hides the Back button (remote Back works everywhere) and puts heading + count beside compact chips in one row.
            Row(
                Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    libTitle + countSuffix,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) cardHasFocus = false },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WallChoiceChip(stringResource(Res.string.client_library_sort_title), sort == LibrarySort.TITLE) { layoutSwitched = true; sort = LibrarySort.TITLE }
                    WallChoiceChip(stringResource(Res.string.client_library_sort_recent), sort == LibrarySort.RECENT) { layoutSwitched = true; sort = LibrarySort.RECENT }
                    WallChoiceChip(stringResource(Res.string.client_library_sort_unwatched), sort == LibrarySort.UNWATCHED) { layoutSwitched = true; sort = LibrarySort.UNWATCHED }
                    Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    WallChoiceChip(stringResource(Res.string.client_layout_grid), state.layout == LayoutMode.Grid) { layoutSwitched = true; vm.chooseLayout(LayoutMode.Grid) }
                    WallChoiceChip(stringResource(Res.string.client_layout_list), state.layout == LayoutMode.List) { layoutSwitched = true; vm.chooseLayout(LayoutMode.List) }
                }
                if (cardHasFocus && entries.isNotEmpty() && focusedIndex >= 0) {
                    Text(
                        text = wallPositionLabel(focusedIndex + 1, entries.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier
                            .testTag("wallPositionIndicator")
                            .clearAndSetSemantics {},
                    )
                }
            }
            // Fixed-height single-line selected-item bar: focusing cards updates text immediately without shifting the wall Y position.
            val selectedBarText = when (val fe = focusedEntry) {
                is LibraryEntry.Single -> {
                    val item = fe.item
                    val d = selectedDetails?.takeIf { it.itemId == item.id }
                    val m = selectedInfo?.takeIf { it.itemId == item.id }
                    val parts = buildList {
                        add(d?.title?.takeIf { it.isNotBlank() } ?: displayTitle(item))
                        item.year?.let { add(it.toString()) }
                        m?.durationMs?.takeIf { it > 0L }?.let { formatDurationLabel(it) }?.let(::add)
                        d?.rating?.let { add("★ ${(it * 10).toInt() / 10.0}") }
                        d?.genres?.takeIf { it.isNotEmpty() }?.take(3)?.let { add(it.joinToString(", ")) }
                        m?.let { com.ks.streamflix.client.qualityLabels(it).firstOrNull() }?.let(::add)
                    }
                    parts.joinToString(" · ")
                }
                is LibraryEntry.Series -> {
                    val firstEp = fe.group.episodes.firstOrNull()
                    val d = firstEp?.let { ep -> selectedDetails?.takeIf { it.itemId == ep.id } }
                    val epCount = fe.group.episodes.size
                    val parts = buildList {
                        add(fe.group.name)
                        add(pluralStringResource(Res.plurals.client_series_episodes, epCount, epCount.toString()))
                        fe.group.episodes.firstNotNullOfOrNull { it.year }?.let { add(it.toString()) }
                        d?.rating?.let { add("★ ${(it * 10).toInt() / 10.0}") }
                        d?.genres?.takeIf { it.isNotEmpty() }?.take(3)?.let { add(it.joinToString(", ")) }
                    }
                    parts.joinToString(" · ")
                }
                null -> ""
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .padding(horizontal = 8.dp)
                    .testTag("wallSelectedBar"),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = selectedBarText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            BackRowWithActions(vm, libTitle + countSuffix) {
                androidx.compose.foundation.layout.BoxWithConstraints {
                    val wide = maxWidth >= 520.dp * maxOf(1f, LocalDensity.current.fontScale)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            ChoiceButton(stringResource(Res.string.client_library_sort_title), sort == LibrarySort.TITLE) { layoutSwitched = true; sort = LibrarySort.TITLE }
                            ChoiceButton(stringResource(Res.string.client_library_sort_recent), sort == LibrarySort.RECENT) { layoutSwitched = true; sort = LibrarySort.RECENT }
                            ChoiceButton(stringResource(Res.string.client_library_sort_unwatched), sort == LibrarySort.UNWATCHED) { layoutSwitched = true; sort = LibrarySort.UNWATCHED }
                        }
                        if (wide) Box(Modifier.width(1.dp).height(24.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        LayoutSwitcher(state.layout) { layoutSwitched = true; vm.chooseLayout(it) }
                    }
                }
            }
        }
        if (entries.isEmpty() && !state.busy) Muted(stringResource(Res.string.client_library_empty))
        // SF-083: the list opens at the item last opened (a phone has no focus to restore, but the place is kept too); further down than
        // the first screen that item is not composed, so nothing could take the focus.
        val placed = if (layoutSwitched) null else state.lastFocused[key]
        val restoreIndex = remember(entryIds, placed) {
            if (placed == null) 0 else entryIds.indexOf(placed).coerceAtLeast(0)
        }
        // SF-095: the list comes back exactly where it was left (the first item in view and how far into it), not with the item opened at the top.
        val place = remember(key, layoutSwitched) { if (layoutSwitched) null else vm.scrollPlace(key) }
        val listState = rememberLazyListState(place?.first ?: restoreIndex, place?.second ?: 0)
        val gridState = rememberLazyGridState(place?.first ?: restoreIndex, place?.second ?: 0)
        val loaded = entries.isNotEmpty()
        LaunchedEffect(loaded, state.layout) {
            if (!loaded) return@LaunchedEffect
            // The items come after the screen: the place is set again once they are there, then followed.
            val index = place?.first ?: restoreIndex
            val offset = place?.second ?: 0
            if (index > 0 || offset > 0) { if (state.layout == LayoutMode.List) listState.scrollToItem(index, offset) else gridState.scrollToItem(index, offset) }
            if (state.layout == LayoutMode.List) snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collect { vm.rememberScroll(key, it.first, it.second) }
            else snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }.collect { vm.rememberScroll(key, it.first, it.second) }
        }
        // Smooth: prefetch next 1–2 rows (7..14 posters) early while scrolling on the TV grid.
        val loadPosterPrefetch = LocalCardImage.current
        val prefetchWidthPx = with(LocalDensity.current) { CARD_PICTURE_WIDTH.roundToPx() }
        if (vm.host.isTv && state.layout == LayoutMode.Grid) {
            LaunchedEffect(entries, state.layout, loadPosterPrefetch, prefetchWidthPx) {
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                    .distinctUntilChanged()
                    .collectLatest { last ->
                        if (last == null || entries.isEmpty()) return@collectLatest
                        val from = last + 1
                        val to = minOf(entries.lastIndex, last + 14)
                        if (from > to) return@collectLatest
                        withContext(Dispatchers.IO) {
                            (from..to).map { idx ->
                                val item = when (val e = entries[idx]) {
                                    is LibraryEntry.Single -> e.item
                                    is LibraryEntry.Series -> e.group.episodes.first()
                                }
                                launch { runCatching { loadPosterPrefetch(item, prefetchWidthPx) } }
                            }.joinAll()
                        }
                    }
            }
        }
        if (state.layout == LayoutMode.List) {
            LazyColumn(
                state = listState,
                modifier = Modifier.testTag("libraryList").onFocusChanged { if (!it.hasFocus) cardHasFocus = false },
                verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 4.dp else 10.dp),
                contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 4.dp, vertical = if (vm.host.isTv) 2.dp else 4.dp),
            ) {
                items(entries, key = { it.focusId }) { entry ->
                    when (entry) {
                        is LibraryEntry.Series -> SeriesListRow(entry.group, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId; cardHasFocus = true }) {
                            vm.rememberFocus(key, entry.focusId); vm.openSeries(screen.library, entry.group.name)
                        }
                        is LibraryEntry.Single -> ItemListRow(entry.item, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId; cardHasFocus = true }) {
                            vm.rememberFocus(key, entry.focusId); vm.openItem(entry.item)
                        }
                    }
                }
            }
        } else {
            val gridColumns = if (vm.host.isTv) GridCells.Fixed(7) else GridCells.Adaptive(CARD_WIDTH)
            LazyVerticalGrid(
                gridColumns,
                state = gridState,
                modifier = Modifier.testTag("libraryGrid").onFocusChanged { if (!it.hasFocus) cardHasFocus = false },
                horizontalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 8.dp else 20.dp),
                contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 6.dp, vertical = if (vm.host.isTv) 4.dp else 6.dp),
            ) {
                items(entries, key = { it.focusId }) { entry ->
                    when (entry) {
                        is LibraryEntry.Series -> SeriesCard(entry.group, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId; cardHasFocus = true }, compact = vm.host.isTv) {
                            vm.rememberFocus(key, entry.focusId); vm.openSeries(screen.library, entry.group.name)
                        }
                        is LibraryEntry.Single -> ItemCard(entry.item, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId; cardHasFocus = true }, compact = vm.host.isTv) {
                            vm.rememberFocus(key, entry.focusId); vm.openItem(entry.item)
                        }
                    }
                }
            }
        }
        ErrorText(state.error)
    }
}
