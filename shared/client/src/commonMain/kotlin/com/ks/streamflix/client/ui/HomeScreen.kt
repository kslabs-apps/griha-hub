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
import androidx.compose.foundation.layout.fillMaxHeight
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
import com.ks.streamflix.client.resources.client_home_recently_added_films
import com.ks.streamflix.client.resources.client_home_recently_added_series
import com.ks.streamflix.client.resources.client_home_heading
import com.ks.streamflix.client.resources.client_home_see_all
import com.ks.streamflix.client.resources.client_continue_heading
import com.ks.streamflix.client.resources.client_spotlight_details
import com.ks.streamflix.client.resources.client_spotlight_resume
import com.ks.streamflix.client.qualityLabels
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



@Composable
internal fun HomeScreen(
    vm: AppViewModel,
    state: UiState,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    topBar: @Composable () -> Unit = {},
) {
    // Focus returns to the last opened item; the first time, it starts on the first card on screen
    // (the plugins' sections come first, then the libraries). Once a card has the focus, the screen
    // never moves it by itself: rows that load later must not take it, or OK opens another film
    // than the one shown focused. (Only with a remote: on a phone, focus would only show rings.)
    // The first card is known only once every section has loaded (the libraries often arrive first).
    var focusTaken by remember { mutableStateOf(false) }
    var sectionsLoaded by remember(state.homeVersion) { mutableStateOf(0) }
    val continueSection = vm.plugins.homeSections.firstOrNull { it.id == "continue-watching" }
    val spotlightItem = remember(continueSection?.items) {
        shouldShowContinueSpotlight(continueSection?.items.orEmpty())
    }
    val navRailVisible = LocalNavRailVisible.current
    val initialRow = when {
        sectionsLoaded < vm.plugins.homeSections.size -> null
        spotlightItem != null -> SPOTLIGHT_ROW
        state.rows.isNotEmpty() -> MY_MEDIA_ROW
        vm.plugins.homeSections.any { it.items.isNotEmpty() } -> vm.plugins.homeSections.indexOfFirst { it.items.isNotEmpty() }.toLong()
        else -> null
    }
    val initialCard = when {
        initialRow == null -> null
        initialRow == SPOTLIGHT_ROW -> spotlightItem?.id
        initialRow == MY_MEDIA_ROW -> state.rows.firstOrNull()?.library?.id
        else -> vm.plugins.homeSections[initialRow.toInt()].items.firstOrNull()?.id
    }
    // An item can be in two rows (Continue watching and its library), so the row is remembered too.
    val lastRow = state.lastFocused[HOME_ROW]
    fun restoreIn(row: Long): Long? = when {
        !vm.host.isTv || focusTaken || state.link != ServerLink.OK -> null
        lastRow != null -> if (lastRow == row) state.lastFocused["home"] else null
        else -> if (initialRow == row) initialCard else null
    }
    fun open(row: Long, item: Item) {
        vm.rememberFocus("home", item.id)
        vm.rememberFocus(HOME_ROW, row)
        vm.openItem(item)
    }
    val recent = remember(state.rows) { recentlyAddedHomeRows(state.rows) }
    val onFocused = { focusTaken = true }
    val list = rememberLazyListState()
    // Back on this screen, the row left behind is scrolled to: a row off screen cannot take the focus.
    LaunchedEffect(state.rows.size, sectionsLoaded, state.link, recent.recentFilms.isNotEmpty(), recent.recentSeries.isNotEmpty(), spotlightItem?.id) {
        if (!vm.host.isTv || focusTaken || state.link != ServerLink.OK || lastRow == null) return@LaunchedEffect
        val spotlightOffset = if (spotlightItem != null) 1 else 0
        val myMediaOffset = if (state.rows.isNotEmpty()) 1 else 0
        val sections = vm.plugins.homeSections.size
        val recentFilmsOffset = if (recent.recentFilms.isNotEmpty()) 1 else 0
        val recentSeriesOffset = if (recent.recentSeries.isNotEmpty()) 1 else 0
        // Items before the library rows: heading, Spotlight, My Media, plugin sections, Recently added rows.
        val index = when {
            lastRow == SPOTLIGHT_ROW -> {
                if (spotlightItem == null) return@LaunchedEffect
                1
            }
            lastRow == MY_MEDIA_ROW -> 1 + spotlightOffset
            lastRow == RECENT_FILMS_ROW -> {
                if (recent.recentFilms.isEmpty()) return@LaunchedEffect
                1 + spotlightOffset + myMediaOffset + sections
            }
            lastRow == RECENT_SERIES_ROW -> {
                if (recent.recentSeries.isEmpty()) return@LaunchedEffect
                1 + spotlightOffset + myMediaOffset + sections + recentFilmsOffset
            }
            lastRow in 0L until LIBRARY_ROWS -> 1 + spotlightOffset + myMediaOffset + lastRow.toInt()
            else -> {
                val at = state.rows.indexOfFirst { LIBRARY_ROWS + it.library.id == lastRow }
                if (at < 0) return@LaunchedEffect
                1 + spotlightOffset + myMediaOffset + sections + recentFilmsOffset + recentSeriesOffset + at
            }
        }
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
    }
    val clockSource = LocalClockMillis.current
    var clockNow by remember { mutableStateOf(clockSource()) }
    if (vm.host.isTv) {
        LaunchedEffect(clockSource) {
            while (true) {
                clockNow = clockSource()
                delay(30_000L)
            }
        }
    }
    val is24Hour = rememberIs24HourFormat()
    val layoutDir = LocalLayoutDirection.current
    val horizontalInset = contentPadding.calculateLeftPadding(layoutDir)
    val topPad = contentPadding.calculateTopPadding()
    val bottomPad = maxOf(contentPadding.calculateBottomPadding(), 56.dp)
    val rowInset = if (vm.host.isTv) 8.dp else 6.dp
    val backgroundColor = MaterialTheme.colorScheme.background
    CompositionLocalProvider(LocalHomeHorizontalInset provides horizontalInset) {
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 10.dp else 18.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = horizontalInset)) {
                topBar()
                // A narrow screen (a phone) puts the buttons under the name: beside it the name was squeezed to one letter per line (SF-030).
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = rowInset)) {
                    // Large text needs the room too: at font scale 2 the buttons alone fill 600 dp.
                    val narrow = maxWidth < 720.dp * maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
                    val buttons: @Composable () -> Unit = {
                        state.profile?.let { name ->
                            val active = state.activeProfile ?: Profile(0L, name)
                            OutlinedButton(onClick = vm::switchProfile, modifier = Modifier.padding(end = 8.dp).focusRing(PillShape)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ProfileAvatar(active, 24.dp)
                                    Text(stringResource(Res.string.client_profiles_current, active.shownName(LocalAppLanguage.current)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (!navRailVisible && vm.plugins.searchPage != null) {
                            OutlinedButton(onClick = vm::openSearch, modifier = Modifier.padding(end = 8.dp).focusRing(PillShape)) { Text(stringResource(Res.string.client_search_title)) }
                        }
                        if (!navRailVisible) {
                            OutlinedButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_settings)) }
                        }
                        if (vm.host.isTv) {
                            Spacer(Modifier.width(14.dp))
                            Text(
                                formatClockHHmm(clockNow, is24Hour),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val homeHeading = if (state.serverName.isNullOrBlank() || state.serverName == "Home") stringResource(Res.string.client_home_heading) else state.serverName
                    if (narrow) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Heading(homeHeading, maxLines = 1)
                            if (!vm.host.isTv) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    state.profile?.let { name ->
                                        val active = state.activeProfile ?: Profile(0L, name)
                                        OutlinedButton(
                                            onClick = vm::switchProfile,
                                            modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp).focusRing(PillShape),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                ProfileAvatar(active, 24.dp)
                                                Text(
                                                    stringResource(Res.string.client_profiles_current, active.shownName(LocalAppLanguage.current)),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (!navRailVisible && vm.plugins.searchPage != null) {
                                        val searchLabel = stringResource(Res.string.client_search_title)
                                        OutlinedButton(
                                            onClick = vm::openSearch,
                                            modifier = Modifier.size(48.dp).semantics { contentDescription = searchLabel }.focusRing(PillShape),
                                            contentPadding = PaddingValues(0.dp),
                                        ) {
                                            SearchMagnifierIcon(tint = MaterialTheme.colorScheme.onSurface, size = 20.dp)
                                        }
                                    }
                                    if (!navRailVisible) {
                                        val settingsLabel = stringResource(Res.string.common_settings)
                                        OutlinedButton(
                                            onClick = vm::openSettings,
                                            modifier = Modifier.size(48.dp).semantics { contentDescription = settingsLabel }.focusRing(PillShape),
                                            contentPadding = PaddingValues(0.dp),
                                        ) {
                                            SettingsGearIcon(tint = MaterialTheme.colorScheme.onSurface, size = 20.dp)
                                        }
                                    }
                                }
                            } else {
                                FlowRow(verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { buttons() }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Heading(homeHeading, Modifier.weight(1f), maxLines = 1)
                            buttons()
                        }
                    }
                }
            }
        }
        if (spotlightItem != null) {
            item(key = "continue-spotlight") {
                Box(Modifier.padding(horizontal = horizontalInset + rowInset)) {
                    ContinueWatchingSpotlight(
                        item = spotlightItem,
                        isTv = vm.host.isTv,
                        focusResume = restoreIn(SPOTLIGHT_ROW) == spotlightItem.id,
                        onFocused = onFocused,
                        onResume = { posMs ->
                            vm.rememberFocus("home", spotlightItem.id)
                            vm.rememberFocus(HOME_ROW, SPOTLIGHT_ROW)
                            vm.play(spotlightItem, posMs)
                        },
                        onDetails = { open(SPOTLIGHT_ROW, spotlightItem) },
                    )
                }
            }
        }
        if (state.rows.isNotEmpty()) {
            item(key = "my-media") {
                Column(verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 6.dp else 8.dp)) {
                    Text(
                        stringResource(Res.string.client_home_my_media),
                        style = if (vm.host.isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = horizontalInset + rowInset, end = horizontalInset),
                    )
                    MyMediaRow(state.rows, restoreIn(MY_MEDIA_ROW), onFocused) { library ->
                        vm.rememberFocus("home", library.id)
                        vm.rememberFocus(HOME_ROW, MY_MEDIA_ROW)
                        vm.openLibrary(library)
                    }
                }
            }
        }
        items(vm.plugins.homeSections.size) { i ->
            val section = vm.plugins.homeSections[i]
            LaunchedEffect(state.homeVersion) {
                vm.client?.let { runCatching { section.refresh(it) } }
                sectionsLoaded++
            }
            CompositionLocalProvider(LocalContinueSpotlightActive provides (spotlightItem != null && section.id == "continue-watching")) {
                section.Content(open = { open(i.toLong(), it) }, focusId = restoreIn(i.toLong()), onFocused = onFocused)
            }
        }
        if (recent.recentFilms.isNotEmpty()) {
            item(key = "recent-films") {
                Column(verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 6.dp else 8.dp)) {
                    Text(
                        stringResource(Res.string.client_home_recently_added_films),
                        style = if (vm.host.isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = horizontalInset + rowInset, end = horizontalInset),
                    )
                    ItemRow(recent.recentFilms, restoreIn(RECENT_FILMS_ROW), onFocused) { open(RECENT_FILMS_ROW, it) }
                }
            }
        }
        if (recent.recentSeries.isNotEmpty()) {
            item(key = "recent-series") {
                val isTv = LocalIsTv.current
                Column(verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 6.dp else 8.dp)) {
                    Text(
                        stringResource(Res.string.client_home_recently_added_series),
                        style = if (vm.host.isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = horizontalInset + rowInset, end = horizontalInset),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp),
                        contentPadding = PaddingValues(horizontal = horizontalInset + rowInset, vertical = if (isTv) 8.dp else 6.dp),
                    ) {
                        items(recent.recentSeries, key = { (_, group) -> group.episodes.first().id }) { (library, series) ->
                            SeriesCard(
                                series,
                                Modifier.width(if (isTv) TV_CARD_WIDTH else CARD_WIDTH),
                                focus = series.episodes.first().id == restoreIn(RECENT_SERIES_ROW),
                                onFocused = onFocused,
                            ) {
                                vm.rememberFocus("home", series.episodes.first().id)
                                vm.rememberFocus(HOME_ROW, RECENT_SERIES_ROW)
                                vm.openSeries(library, series.name)
                            }
                        }
                    }
                }
            }
        }
        // While the server is searched for, or was given up, the top of the screen says so.
        if (state.rows.isEmpty() && !state.busy && state.link == ServerLink.OK) item {
            Box(Modifier.padding(horizontal = horizontalInset + rowInset)) {
                // Nothing could be read (the server is off, or the network is): offered again, still paired.
                if (state.error != null) {
                    val retry = remember { FocusRequester() }
                    if (vm.host.isTv) LaunchedEffect(Unit) { runCatching { retry.requestFocus() } }
                    OutlinedButton(onClick = vm::retry, modifier = Modifier.focusRequester(retry).focusRing(PillShape)) { Text(stringResource(Res.string.common_retry)) }
                } else Muted(stringResource(Res.string.client_home_empty))
            }
        }
        items(state.rows, key = { it.library.id }) { row ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val rowKey = LIBRARY_ROWS + row.library.id
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = horizontalInset + rowInset, end = horizontalInset)) {
                    Text(
                        libraryTitle(row.library),
                        style = if (vm.host.isTv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    val seeAll = remember { FocusRequester() }
                    if (restoreIn(rowKey) == SEE_ALL) LaunchedEffect(Unit) { runCatching { seeAll.requestFocus() } }
                    TextButton(
                        onClick = {
                            vm.rememberFocus("home", SEE_ALL)
                            vm.rememberFocus(HOME_ROW, rowKey)
                            vm.openLibrary(row.library)
                        },
                        modifier = Modifier.focusRequester(seeAll).onFocusChanged { if (it.isFocused) onFocused() }.focusRing(PillShape),
                    ) {
                        Text(stringResource(Res.string.client_home_see_all))
                    }
                }
                if (row.items.isEmpty()) {
                    Box(Modifier.padding(horizontal = horizontalInset + rowInset)) {
                        Muted(stringResource(if (row.unavailable > 0) Res.string.client_library_unavailable else Res.string.client_library_empty))
                    }
                }
                if (row.library.kind == LibraryKind.SHOWS) {
                    val seriesGroups = remember(row.items) { groupSeries(row.items).take(30) }
                    SeriesRow(seriesGroups, restoreIn(rowKey), onFocused) { series ->
                        vm.rememberFocus("home", series.episodes.first().id)
                        vm.rememberFocus(HOME_ROW, rowKey)
                        vm.openSeries(row.library, series.name)
                    }
                } else if (row.items.any { it.kind == ItemKind.EPISODE }) {
                    val entries = remember(row.library.kind, row.items) {
                        libraryEntries(row.library.kind, row.items, LibrarySort.TITLE) { false }.take(30)
                    }
                    val isTv = LocalIsTv.current
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 12.dp),
                        contentPadding = PaddingValues(horizontal = horizontalInset + rowInset, vertical = if (isTv) 8.dp else 6.dp),
                    ) {
                        items(entries, key = { it.focusId }) { entry ->
                            when (entry) {
                                is LibraryEntry.Series -> SeriesCard(
                                    entry.group,
                                    Modifier.width(if (isTv) TV_CARD_WIDTH else CARD_WIDTH),
                                    focus = entry.focusId == restoreIn(rowKey),
                                    onFocused = onFocused,
                                ) {
                                    vm.rememberFocus("home", entry.focusId)
                                    vm.rememberFocus(HOME_ROW, rowKey)
                                    vm.openSeries(row.library, entry.group.name)
                                }
                                is LibraryEntry.Single -> {
                                    val width = if (entry.item.kind == ItemKind.EPISODE) EPISODE_CARD_WIDTH else if (isTv) TV_CARD_WIDTH else CARD_WIDTH
                                    ItemCard(
                                        entry.item,
                                        Modifier.width(width),
                                        focus = entry.focusId == restoreIn(rowKey),
                                        onFocused = onFocused,
                                    ) { open(rowKey, entry.item) }
                                }
                            }
                        }
                    }
                } else {
                    ItemRow(row.items.take(30), restoreIn(rowKey), onFocused) { open(rowKey, it) }
                }
            }
        }
        item {
            Box(Modifier.padding(horizontal = horizontalInset + rowInset)) {
                ErrorText(state.error)
            }
        }
    }
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(48.dp)
            .testTag("home-bottom-fade")
            .background(Brush.verticalGradient(listOf(Color.Transparent, backgroundColor))),
    )
    }
    }
}

internal data class RecentlyAddedRows(
    val recentFilms: List<Item> = emptyList(),
    val recentSeries: List<Pair<Library, SeriesGroup>> = emptyList(),
)

/**
 * Pure helper computing Home's "Recently added" rows (#12):
 * - Films: empty if total movies across `MOVIES` rows <= 12, else newest 12 by `item.id`.
 * - Series: empty if total grouped series across `SHOWS` and any `ItemKind.EPISODE` items <= 12,
 *   else newest 12 by `episodes.maxOf { it.id }`.
 */
internal fun recentlyAddedHomeRows(rows: List<LibraryRow>): RecentlyAddedRows {
    val allMovies = rows
        .filter { it.library.kind == LibraryKind.MOVIES }
        .flatMap { row -> row.items.filter { it.kind == ItemKind.MOVIE } }
    val recentFilms = if (allMovies.size > 12) allMovies.sortedByDescending { it.id }.take(12) else emptyList()

    val allSeries = buildList<Pair<Library, SeriesGroup>> {
        for (row in rows) {
            when {
                row.library.kind == LibraryKind.SHOWS -> groupSeries(row.items).forEach { add(row.library to it) }
                row.items.any { it.kind == ItemKind.EPISODE } -> {
                    groupSeries(row.items.filter { it.kind == ItemKind.EPISODE }).forEach { add(row.library to it) }
                }
            }
        }
    }
    val recentSeries = if (allSeries.size > 12) {
        allSeries.sortedByDescending { (_, group) -> group.episodes.maxOf { it.id } }.take(12)
    } else {
        emptyList()
    }
    return RecentlyAddedRows(recentFilms = recentFilms, recentSeries = recentSeries)
}

/** True when [HomeScreen] is rendering the compact Continue-Watching Spotlight card above My Media. */
internal val LocalContinueSpotlightActive = staticCompositionLocalOf { false }

/** Picks the active Continue Watching item for the Spotlight card (first available item, else null). */
internal fun shouldShowContinueSpotlight(items: List<Item>): Item? =
    items.firstOrNull { it.available }

/**
 * Pure helper deriving compact MediaInfo badges strictly from real [MediaInfo] / [Item] fields.
 * Zero invented values.
 */
internal fun spotlightMediaBadges(item: Item, info: MediaInfo?): List<String> = buildList {
    if (info != null) {
        addAll(qualityLabels(info))
        info.video?.codec?.trim()?.takeIf { it.isNotEmpty() }?.let { codec ->
            add(codec.uppercase())
        }
    }
    item.container.trim().takeIf { it.isNotEmpty() }?.let { ext ->
        val label = ext.uppercase()
        if (label !in this) add(label)
    }
}.distinct().take(4)

/** Compact tonal Continue-Watching Spotlight (~150-180dp tall) keeping My Media & rows visible above the fold. */
@Composable
internal fun ContinueWatchingSpotlight(
    item: Item,
    isTv: Boolean,
    focusResume: Boolean = false,
    onFocused: () -> Unit = {},
    onResume: (positionMs: Long) -> Unit,
    onDetails: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) CinemaAccentDark else CinemaAccentLight
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val progress = LocalCardProgress.current(item.id)
    val remainingMs = LocalCardRemainingMs.current(item.id)?.takeIf { it > 0L }
    val watchProgress = LocalCardWatchProgress.current(item.id)
    val resumeMs = watchProgress?.takeIf { !it.watched && it.positionMs > 0L }?.positionMs ?: 0L
    val cachedInfo = LocalItemMediaInfo.current(item.id)
    val loadInfo = LocalLoadItemMediaInfo.current
    var loadedInfo by remember(item.id) { mutableStateOf<MediaInfo?>(null) }
    LaunchedEffect(item.id, cachedInfo) {
        if (cachedInfo == null && loadedInfo == null) {
            loadedInfo = loadInfo(item)
        }
    }
    val mediaInfo = loadedInfo ?: cachedInfo
    val badges = remember(item.id, item.container, mediaInfo) { spotlightMediaBadges(item, mediaInfo) }

    val loadBackdrop = LocalCardBackdrop.current
    val loadPoster = LocalCardImage.current
    val peekBackdrop = LocalPeekCardBackdrop.current
    val peekPoster = LocalPeekCardImage.current
    val artWidthPx = with(LocalDensity.current) { 420.dp.roundToPx() }
    val initialArt = remember(item.id, artWidthPx) {
        peekBackdrop(item, artWidthPx) ?: peekPoster(item, artWidthPx)
    }
    val artwork by produceState<ImageBitmap?>(initialArt, item.id, artWidthPx) {
        value = initialArt ?: loadBackdrop(item, artWidthPx) ?: loadPoster(item, artWidthPx)
    }

    val title = if (item.kind == ItemKind.EPISODE) {
        val raw = item.displayTitle?.takeIf { it.isNotBlank() } ?: item.title
        val ep = episodeLabel(item.season, item.episode)
        val seriesName = item.series?.takeIf { it.isNotBlank() }
        when {
            seriesName != null && ep != null -> "$seriesName · $ep"
            seriesName != null -> seriesName
            else -> raw
        }
    } else {
        displayTitle(item)
    }
    val metaLine = buildList {
        if (item.kind == ItemKind.EPISODE) {
            val epTitle = item.displayTitle?.takeIf { it.isNotBlank() } ?: item.title
            if (!isGenericEpisodeName(epTitle)) add(epTitle)
        } else {
            item.year?.takeIf { it > 0 }?.toString()?.let(::add)
        }
        remainingMs?.let { add(formatRemainingLabel(it)) }
    }.joinToString(" · ")

    val resumeRequester = remember(item.id) { FocusRequester() }
    val cardShape = RoundedCornerShape(14.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (isTv) 148.dp else 156.dp)
            .clip(cardShape)
            .background(surfaceColor)
            .border(1.dp, borderColor, cardShape)
            .testTag("continue-spotlight-card"),
    ) {
        val bmp = artwork
        if (bmp != null) {
            Box(Modifier.matchParentSize()) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .fillMaxHeight()
                        .align(Alignment.CenterEnd)
                        .alpha(if (isDark) 0.42f else 0.24f),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to surfaceColor,
                                0.42f to surfaceColor,
                                0.78f to surfaceColor.copy(alpha = 0.45f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isTv) 20.dp else 18.dp,
                    end = if (isTv) 20.dp else 18.dp,
                    top = if (isTv) 14.dp else 16.dp,
                    bottom = if (progress != null && progress > 0f) 18.dp else if (isTv) 14.dp else 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 6.dp else 8.dp),
        ) {
            Text(
                stringResource(Res.string.client_continue_heading),
                style = MaterialTheme.typography.labelMedium.copy(lineHeight = 17.sp),
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                breakableName(title),
                style = if (isTv) MaterialTheme.typography.titleLarge.copy(lineHeight = 30.sp) else MaterialTheme.typography.headlineSmall.copy(lineHeight = 33.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 560.dp),
            )
            if (metaLine.isNotEmpty() || badges.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (metaLine.isNotEmpty()) {
                        Text(
                            metaLine,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    badges.forEach { badge -> QualityChip(badge) }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(
                    stringResource(Res.string.client_spotlight_resume),
                    modifier = Modifier
                        .focusRequester(resumeRequester)
                        .onFocusChanged { if (it.isFocused) onFocused() }
                        .testTag("spotlight-resume"),
                    onClick = { onResume(resumeMs) },
                )
                TonalActionButton(
                    onClick = onDetails,
                    modifier = Modifier
                        .onFocusChanged { if (it.isFocused) onFocused() }
                        .testTag("spotlight-details"),
                ) {
                    Text(stringResource(Res.string.client_spotlight_details))
                }
            }
        }
        if (progress != null && progress > 0f) {
            MediaProgressBar(
                progress = progress,
                height = if (isTv) LookTokens.ProgressHeightTv else LookTokens.ProgressHeightDefault,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    LaunchedEffect(focusResume) {
        if (focusResume) {
            withFrameNanos { }
            runCatching { resumeRequester.requestFocus() }
        }
    }
}

/** Which home row a card was opened from: Spotlight, My Media, Recently added, plugins' sections by index, libraries after [LIBRARY_ROWS]. */
internal const val HOME_ROW = "home-row"
internal const val SPOTLIGHT_ROW = -4L
internal const val MY_MEDIA_ROW = -1L
internal const val RECENT_FILMS_ROW = -2L
internal const val RECENT_SERIES_ROW = -3L
internal const val LIBRARY_ROWS = 1_000_000L
/** In place of an item's ID: the row's "See all" had the focus. */
internal const val SEE_ALL = -1L
