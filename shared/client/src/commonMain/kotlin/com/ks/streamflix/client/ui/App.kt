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

/** Loads the picture for an item's card at a width in pixels (from the plugins); null shows the initial. */
val LocalCardImage = staticCompositionLocalOf<suspend (Item, Int) -> ImageBitmap?> { { _, _ -> null } }

/** Loads a 16:9 still/backdrop for an episode card at a width in pixels (from the plugins); null falls back to [LocalCardImage]. */
val LocalCardBackdrop = staticCompositionLocalOf<suspend (Item, Int) -> ImageBitmap?> { { _, _ -> null } }

/** Loads a profile's uploaded avatar picture; null renders the profile's preset/initials circle. */
val LocalProfileAvatar = staticCompositionLocalOf<suspend (Profile) -> ImageBitmap?> { { null } }

/**
 * What the player is asked to play, as it changes. A player that goes on while the app is hidden
 * (songs on the phone) reads it here: the screen is not drawn again until the app is back.
 */
val LocalPlayRequests = staticCompositionLocalOf<Flow<PlayRequest>?> { null }

/** Receives technical-only playback metrics from any platform player, scoped by the playing item's URL. */
val LocalPlaybackTelemetry = staticCompositionLocalOf<(com.ks.streamflix.client.problems.PlaybackTelemetry, String?) -> Unit> { { _, _ -> } }

/** Registers a live snapshot reader so opening Report a problem captures up-to-the-moment dropped frames. */
val LocalLiveTelemetryReader = staticCompositionLocalOf<((() -> com.ks.streamflix.client.problems.PlaybackTelemetry)?) -> Unit> { {} }

/** Marks which playing item URL is currently active for telemetry attribution. */
val LocalActiveTelemetryUrl = staticCompositionLocalOf<(String?) -> Unit> { {} }

/** The whole app, for every platform. [header] is shown above the screens (the desktop's server card). */
@Composable
fun StreamflixApp(vm: AppViewModel, header: @Composable () -> Unit = {}) {
    val state by vm.state.collectAsState()
    val host = vm.host
    ProvideLanguage(resolveLanguage(state.language, host.preferredLanguages)) {
        val cardImage: suspend (Item, Int) -> ImageBitmap? = { item, width ->
            val c = vm.client
            if (c == null) null else vm.plugins.cardImages.firstNotNullOfOrNull { runCatching { it(c, item, width) }.getOrNull() }
        }
        val cardBackdrop: suspend (Item, Int) -> ImageBitmap? = { item, width ->
            val c = vm.client
            if (c == null) null else vm.plugins.cardBackdrops.firstNotNullOfOrNull { runCatching { it(c, item, width) }.getOrNull() }
        }
        val peekCardImage: (Item, Int) -> ImageBitmap? = { item, width ->
            val c = vm.client
            if (c == null) null else ImageCache.peek("${c.cacheKey}|${item.id}|poster|$width")
        }
        val peekCardBackdrop: (Item, Int) -> ImageBitmap? = { item, width ->
            val c = vm.client
            if (c == null) null else ImageCache.peek("${c.cacheKey}|${item.id}|backdrop|$width")
        }
        val cardLogo: suspend (Item, Int) -> ImageBitmap? = { item, width ->
            val c = vm.client
            if (c == null) null else vm.plugins.cardLogos.firstNotNullOfOrNull { runCatching { it(c, item, width) }.getOrNull() }
        }
        val loadItemDetails: suspend (Item) -> ItemDetails? = { item ->
            val c = vm.client
            if (c == null) null else runCatching { vm.plugins.itemDetailsLoader?.invoke(c, item) }.getOrNull()
        }
        val loadItemMediaInfo: suspend (Item) -> MediaInfo? = { item ->
            val c = vm.client
            if (c == null) null else runCatching { vm.plugins.itemMediaInfoLoader?.invoke(c, item) }.getOrNull()
        }
        val profileAvatar: suspend (Profile) -> ImageBitmap? = { profile ->
            val c = vm.client
            val av = profile.avatar
            if (c == null || av == null || av.startsWith("preset:")) null
            else ImageCache.get("${c.cacheKey}|avatar|${profile.id}|$av") {
                c.profileAvatar(profile.id, av)?.let { decodeImageBitmap(it) }
            }
        }
        CompositionLocalProvider(
            LocalCardImage provides cardImage,
            LocalCardBackdrop provides cardBackdrop,
            LocalPeekCardImage provides peekCardImage,
            LocalPeekCardBackdrop provides peekCardBackdrop,
            LocalCardLogo provides cardLogo,
            LocalCardProgress provides { id -> vm.plugins.cardProgress?.invoke(id) },
            LocalCardRemainingMs provides { id -> vm.plugins.cardRemainingMs?.invoke(id) },
            LocalCardWatched provides { id -> vm.plugins.cardWatched?.invoke(id) == true },
            LocalItemDetails provides { id -> vm.plugins.itemDetailsProvider?.invoke(id) },
            LocalItemMediaInfo provides { id -> vm.plugins.itemMediaInfoProvider?.invoke(id) },
            LocalLoadItemDetails provides loadItemDetails,
            LocalLoadItemMediaInfo provides loadItemMediaInfo,
            LocalProfileAvatar provides profileAvatar,
            LocalIsTv provides host.isTv,
            LocalAppLanguage provides resolveLanguage(state.language, host.preferredLanguages),
        ) {
        StreamflixTheme(host.isTv, state.theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                vm.plugins.updatePopup?.invoke()
                val screen = state.screen
                if (screen is Screen.Playing) {
                    // A new request (another episode, or the conversion after a failure) gets a new player,
                    // unless the host’s player stays and opens it itself.
                    key(if (host.keepsPlayer) Unit else screen.request) {
                        val jumps = PlayerJumps { to, p, d, watched -> vm.skipTo(screen.item, to, p, d, watched) }
                        val requests = remember(vm) { vm.state.mapNotNull { (it.screen as? Screen.Playing)?.request }.distinctUntilChanged() }
                        CompositionLocalProvider(
                            LocalPlayerJumps provides jumps,
                            LocalPlayRequests provides requests,
                            LocalPlaybackTelemetry provides vm::recordPlaybackTelemetry,
                            LocalLiveTelemetryReader provides vm::setLiveTelemetryReader,
                            LocalActiveTelemetryUrl provides vm::setActiveTelemetryUrl,
                        ) {
                            host.Player(
                                screen.request,
                                onProgress = { p, d -> vm.playbackProgress(screen.item, p, d) },
                                onExit = { p, d -> vm.playbackStopped(screen.item, p, d) },
                                onFailure = { problem, p -> vm.playbackFailed(screen.item, p, problem) },
                                onNext = { d, viewer -> vm.playNext(screen.item, d, viewer) },
                            )
                        }
                    }
                    return@Surface
                }
                if (screen is Screen.Page && screen.page.fullScreen) {
                    key(screen.page) { screen.page.Content(vm, state) }
                    return@Surface
                }
                if (screen is Screen.Photo) {
                    PhotoScreen(vm, screen)
                    return@Surface
                }
                // Overscan-safe margins on a TV: 48 dp sideways, 27 dp top and bottom.
                val padding = if (host.isTv) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)
                if (screen is Screen.Detail) {
                    DetailScreen(vm, state, screen.item, contentPadding = padding) {
                        header()
                        ServerSearch(vm, state)
                    }
                    return@Surface
                }
                if (screen is Screen.Home) {
                    val layoutDir = LocalLayoutDirection.current
                    val hInset = padding.calculateLeftPadding(layoutDir)
                    val topPad = padding.calculateTopPadding()
                    val bottomPad = padding.calculateBottomPadding()
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxWidth().padding(start = hInset, end = hInset, top = topPad)) {
                            header()
                            ServerSearch(vm, state)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            HomeScreen(vm, state, contentPadding = PaddingValues(start = hInset, end = hInset, top = 8.dp, bottom = bottomPad))
                        }
                    }
                    return@Surface
                }
                Column(Modifier.fillMaxSize().padding(padding)) {
                    header()
                    ServerSearch(vm, state)
                    when (screen) {
                        Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        Screen.Connect -> ConnectScreen(vm, state)
                        Screen.SignIn -> SignInScreen(vm, state)
                        Screen.Pair -> PairScreen(vm, state)
                        is Screen.PairLink -> PairLinkScreen(vm, state, screen.link)
                        Screen.Profiles -> {
                            val canEditRemotely = state.activeProfile?.owner == true && !state.connectedRemotely && vm.client?.isDevice == true
                            ProfilesScreen(
                                vm,
                                state,
                                onSaveProfile = if (canEditRemotely) vm::saveProfile else null,
                                onPickPhoto = if (canEditRemotely) host.pickProfilePhoto else null,
                            )
                        }
                        Screen.Home -> HomeScreen(vm, state)
                        is Screen.LibraryPage -> LibraryScreen(vm, state, screen)
                        is Screen.Series -> SeriesScreen(vm, state, screen)
                        is Screen.Detail -> DetailScreen(vm, state, screen.item)
                        is Screen.Document -> DocumentScreen(vm, state, screen)
                        Screen.Settings -> SettingsScreen(vm, state)
                        Screen.ReportProblem -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BackRow(vm, "")
                            com.ks.streamflix.client.problems.ReportProblemForm(
                                isTv = host.isTv,
                                onSubmit = vm::submitProblem,
                                onCancel = vm::back,
                            )
                        }
                        Screen.ProblemsList -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BackRow(vm, "")
                            com.ks.streamflix.client.problems.ProblemsListPage(
                                entries = state.problemEntries,
                                enabled = state.problemJournalEnabled,
                                usedBytes = state.problemJournalBytes,
                                onToggleEnabled = vm::toggleProblemJournal,
                                onDeleteOne = vm::deleteProblem,
                                onDeleteAll = vm::deleteAllProblems,
                            )
                        }
                        Screen.Servers -> ServersScreen(vm, state)
                        is Screen.Page -> key(screen.page) { screen.page.Content(vm, state) }
                        is Screen.Playing, is Screen.Photo -> Unit
                    }
                }
            }
        }
        }
    }
}

// Screens move the focus only on a TV, where the remote needs a starting point.

// ---- Connect and sign in ------------------------------------------------------------------------

@Composable
internal fun ConnectScreen(vm: AppViewModel, state: UiState) {
    var address by rememberSaveable { mutableStateOf("") }
    val first = remember { FocusRequester() }
    // Always scrolls (specs/responsive-ui.md): a low window, a large font or the explanation of the
    // local network question must never push the address field or Connect out of reach.
    val scroll = rememberScrollState()
    // SF-065: keep compact spacing so the Connect button fits cleanly without scrolling at 125% / 150% in small desktop windows.
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(Res.string.client_connect_heading), Modifier.weight(1f), maxLines = 1)
            TextButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) {
                Text(stringResource(Res.string.common_settings))
            }
        }
        // What this app is for (specs/names.md); the server app, which has no pairing, says its own in its window.
        if (vm.host.pairing != null || vm.host.isTv) Muted(stringResource(Res.string.client_connect_purpose))
        when {
            state.found.isNotEmpty() -> Muted(stringResource(Res.string.client_connect_found))
            state.searching -> Muted(stringResource(Res.string.client_connect_searching))
            state.searchNeedsAsking -> Muted(stringResource(Res.string.client_connect_needs_local_network))
            else -> Muted(stringResource(Res.string.client_connect_none))
        }
        state.found.forEachIndexed { i, server ->
            ListRow(server.name, server.address, Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier)) { vm.connect(server.address) }
        }
        OutlinedButton(onClick = { vm.discover(userAsked = true) }, modifier = Modifier.focusRing(PillShape), enabled = !state.searching) {
            Text(stringResource(if (state.searchNeedsAsking) Res.string.client_connect_find_servers else Res.string.client_connect_search_again))
        }
        OutlinedTextField(
            value = address, onValueChange = { address = it },
            label = { Text(stringResource(Res.string.client_connect_address)) },
            placeholder = { Text(stringResource(Res.string.client_connect_address_hint, "192.168.1.20:8742")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.connect(address) }),
            modifier = Modifier.fillMaxWidth().then(if (state.found.isEmpty()) Modifier.focusRequester(first) else Modifier),
        )
        ErrorText(state.error)
        PrimaryButton(stringResource(Res.string.client_connect_submit), busy = state.busy) { vm.connect(address) }
        if (vm.pairsByLink) PasteLink(vm)
        // A window has no Back key: from the saved servers, a way back to them.
        if (vm.keepsSeveralServers && !vm.host.isTv && vm.client != null) {
            TextButton(onClick = { vm.back() }, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_back)) }
        }
    }
    LaunchedEffect(state.found.isEmpty()) { if (vm.host.focusesFirstField) runCatching { first.requestFocus() } }
}

@Composable
private fun PairScreen(vm: AppViewModel, state: UiState) {
    var pin by remember { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(vm.deviceName) }
    val first = remember { FocusRequester() }
    // Scrolls: a phone held sideways is too low for all of it, and Change server is at the end.
    Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(Res.string.client_pair_heading, state.serverName ?: state.server.orEmpty()))
        Text(stringResource(Res.string.client_pair_intro))
        // Above the fields, where the keyboard that opens on a TV does not cover it.
        ErrorText(state.error)
        OutlinedTextField(
            name, { name = it.take(64) }, label = { Text(stringResource(Res.string.client_pair_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().leaveWithUpDown(),
        )
        OutlinedTextField(
            pin, { v -> pin = v.filter { it in '0'..'9' }.take(4) }, label = { Text(stringResource(Res.string.client_pair_pin)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.pair(pin, name) }),
            modifier = Modifier.fillMaxWidth().focusRequester(first).leaveWithUpDown(),
        )
        PrimaryButton(stringResource(Res.string.client_pair_submit), busy = state.busy) { vm.pair(pin, name) }
        if (vm.pairsByLink) PasteLink(vm)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_settings_change_server)) }
            TextButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_settings)) }
        }
    }
    LaunchedEffect(Unit) { if (vm.host.focusesFirstField) runCatching { first.requestFocus() } }
}

/** The field for a pairing link copied from the server's dashboard (phase 2, train B). */
@Composable
private fun PasteLink(vm: AppViewModel) {
    // Not saved with the screen's state: the link holds a secret.
    var link by remember { mutableStateOf("") }
    Spacer(Modifier.height(8.dp))
    Muted(stringResource(Res.string.client_qr_paste_help))
    OutlinedTextField(
        link, { link = it }, label = { Text(stringResource(Res.string.client_qr_paste)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { vm.openPairingLink(link) }),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(onClick = { vm.openPairingLink(link) }, modifier = Modifier.focusRing(PillShape), enabled = link.isNotBlank()) {
        Text(stringResource(Res.string.client_qr_open))
    }
}

/** Confirms pairing with the server a QR code or link names; nothing is sent before. */
@Composable
private fun PairLinkScreen(vm: AppViewModel, state: UiState, link: PairingLink) {
    var name by rememberSaveable { mutableStateOf(vm.deviceName) }
    Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(Res.string.client_qr_heading))
        Text(stringResource(Res.string.client_qr_warning))
        Muted(stringResource(Res.string.client_qr_address, link.addresses.joinToString(", ")))
        Muted(stringResource(Res.string.client_qr_server_id, link.serverId.take(16)))
        ErrorText(state.error)
        OutlinedTextField(
            name, { name = it.take(64) }, label = { Text(stringResource(Res.string.client_pair_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.pairByLink(name) }),
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(stringResource(Res.string.client_pair_submit), busy = state.busy) { vm.pairByLink(name) }
        TextButton(onClick = { vm.back() }, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_cancel)) }
    }
}

/** Up and Down on a remote leave a one-line text field, which would otherwise keep them. */
@Composable
private fun Modifier.leaveWithUpDown(): Modifier {
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { e ->
        val to = when (e.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> null
        }
        to != null && e.type == KeyEventType.KeyDown && focus.moveFocus(to)
    }
}

/** Circular profile picture loaded from the server, or colored initials when using a preset or default. */
@Composable
internal fun ProfileAvatar(profile: Profile, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val loader = LocalProfileAvatar.current
    val av = profile.avatar
    val bitmap by produceState<ImageBitmap?>(null, profile.id, av) {
        value = if (av != null && !av.startsWith("preset:")) loader(profile) else null
    }
    // The colour stays with the main name; the initials follow the name shown in the app's language (specs/settings-page.md).
    val rgb = ProfilesApi.avatarColor(av, profile.id, profile.name)
    val bg = Color(0xFF000000L or rgb.toLong())
    val shown = profile.shownName(LocalAppLanguage.current)
    val initials = remember(shown) { avatarInitials(shown) }
    Box(
        modifier.size(size).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            val textStyle = when {
                // Large circles: the initials grow with the circle, not with the text size.
                size >= 72.dp -> with(LocalDensity.current) { MaterialTheme.typography.headlineMedium.copy(fontSize = (size * 0.34f).toSp(), lineHeight = (size * 0.45f).toSp()) }
                size >= 40.dp -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.labelSmall
            }
            Text(initials, style = textStyle, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
        }
    }
}

/**
 * One letter for a one-word name, the first and last word's first letters otherwise; "?" for a blank name. A Devanagari name gets its
 * first letter only, with its vowel sign (आरव शाह: आ), since two such letters read as a word.
 */
internal fun avatarInitials(name: String): String {
    val parts = name.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 || parts[0][0] in '\u0900'..'\u097F' -> parts[0].firstLetter().uppercase()
        else -> (parts.first().firstLetter() + parts.last().firstLetter()).uppercase()
    }
}

/** The first letter as it is seen: a Devanagari consonant keeps its vowel sign or virama (आ, कि), and a surrogate pair stays whole. */
private fun String.firstLetter(): String {
    if (isEmpty()) return this
    var end = if (this[0].isHighSurrogate() && length > 1) 2 else 1
    while (end < length && (this[end].category == CharCategory.NON_SPACING_MARK || this[end].category == CharCategory.COMBINING_SPACING_MARK)) end++
    return substring(0, end)
}

@Composable
internal fun ProfilePin(vm: AppViewModel, state: UiState, profile: Profile) {
    var pin by remember(profile.id) { mutableStateOf("") }
    val first = remember { FocusRequester() }
    Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BackRow(vm, "")
            ProfileAvatar(profile, 44.dp)
            Heading(profile.shownName(LocalAppLanguage.current), maxLines = 1)
        }
        // Above the field, where the keyboard that opens on a TV does not cover it.
        ErrorText(state.error)
        OutlinedTextField(
            pin, { v -> pin = v.filter { it in '0'..'9' }.take(ProfilesApi.PIN_MAX) },
            label = { Text(stringResource(Res.string.client_profiles_pin)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.enterPin(pin) }),
            modifier = Modifier.fillMaxWidth().focusRequester(first).leaveWithUpDown(),
        )
        PrimaryButton(stringResource(Res.string.client_profiles_submit), busy = state.busy) { vm.enterPin(pin) }
    }
    LaunchedEffect(profile.id) { if (vm.host.focusesFirstField) runCatching { first.requestFocus() } }
}

@Composable
private fun SignInScreen(vm: AppViewModel, state: UiState) {
    var name by rememberSaveable { mutableStateOf(state.user.orEmpty()) }
    var password by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(Res.string.client_sign_in_heading, state.serverName ?: state.server.orEmpty()))
        OutlinedTextField(
            name, { name = it }, label = { Text(stringResource(Res.string.client_field_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().focusRequester(first),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text(stringResource(Res.string.client_field_password)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.signIn(name, password) }),
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(state.error)
        PrimaryButton(stringResource(Res.string.client_sign_in_submit), busy = state.busy) { vm.signIn(name, password) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_settings_change_server)) }
            TextButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_settings)) }
        }
    }
    LaunchedEffect(Unit) { if (vm.host.focusesFirstField) runCatching { first.requestFocus() } }
}

// ---- Browsing -----------------------------------------------------------------------------------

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
    val initialRow = when {
        sectionsLoaded < vm.plugins.homeSections.size -> null
        state.rows.isNotEmpty() -> MY_MEDIA_ROW
        vm.plugins.homeSections.any { it.items.isNotEmpty() } -> vm.plugins.homeSections.indexOfFirst { it.items.isNotEmpty() }.toLong()
        else -> null
    }
    val initialCard = when {
        initialRow == null -> null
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
    val onFocused = { focusTaken = true }
    val list = rememberLazyListState()
    // Back on this screen, the row left behind is scrolled to: a row off screen cannot take the focus.
    LaunchedEffect(state.rows.size, sectionsLoaded, state.link) {
        if (!vm.host.isTv || focusTaken || state.link != ServerLink.OK || lastRow == null) return@LaunchedEffect
        val myMediaOffset = if (state.rows.isNotEmpty()) 1 else 0
        val sections = vm.plugins.homeSections.size
        // Items before the library rows: the heading, My Media (when libraries exist), and the plugin sections.
        val index = when {
            lastRow == MY_MEDIA_ROW -> 1
            lastRow < LIBRARY_ROWS -> 1 + myMediaOffset + lastRow.toInt()
            else -> {
                val at = state.rows.indexOfFirst { LIBRARY_ROWS + it.library.id == lastRow }
                if (at < 0) return@LaunchedEffect
                1 + myMediaOffset + sections + at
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
    val bottomPad = contentPadding.calculateBottomPadding()
    val rowInset = if (vm.host.isTv) 8.dp else 6.dp
    CompositionLocalProvider(LocalHomeHorizontalInset provides horizontalInset) {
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
                        if (vm.plugins.searchPage != null) {
                            OutlinedButton(onClick = vm::openSearch, modifier = Modifier.padding(end = 8.dp).focusRing(PillShape)) { Text(stringResource(Res.string.client_search_title)) }
                        }
                        OutlinedButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_settings)) }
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
                                    if (vm.plugins.searchPage != null) {
                                        val searchLabel = stringResource(Res.string.client_search_title)
                                        OutlinedButton(
                                            onClick = vm::openSearch,
                                            modifier = Modifier.size(48.dp).semantics { contentDescription = searchLabel }.focusRing(PillShape),
                                            contentPadding = PaddingValues(0.dp),
                                        ) {
                                            SearchMagnifierIcon(tint = MaterialTheme.colorScheme.onSurface, size = 20.dp)
                                        }
                                    }
                                    val settingsLabel = stringResource(Res.string.common_settings)
                                    OutlinedButton(
                                        onClick = vm::openSettings,
                                        modifier = Modifier.size(48.dp).semantics { contentDescription = settingsLabel }.focusRing(PillShape),
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        SettingsGearIcon(tint = MaterialTheme.colorScheme.onSurface, size = 20.dp)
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
            section.Content(open = { open(i.toLong(), it) }, focusId = restoreIn(i.toLong()), onFocused = onFocused)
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
                    SeriesRow(groupSeries(row.items).take(30), restoreIn(rowKey), onFocused) { series ->
                        vm.rememberFocus("home", series.episodes.first().id)
                        vm.rememberFocus(HOME_ROW, rowKey)
                        vm.openSeries(row.library, series.name)
                    }
                } else if (row.items.any { it.kind == ItemKind.EPISODE }) {
                    val entries = libraryEntries(row.library.kind, row.items, LibrarySort.TITLE) { false }.take(30)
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
    }
}

/** Which home row a card was opened from: My Media, plugins' sections by index, libraries after [LIBRARY_ROWS]. */
private const val HOME_ROW = "home-row"
private const val MY_MEDIA_ROW = -1L
private const val LIBRARY_ROWS = 1_000_000L
/** In place of an item's ID: the row's "See all" had the focus. */
private const val SEE_ALL = -1L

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

private enum class LibrarySort { TITLE, RECENT, UNWATCHED }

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
private fun libraryEntries(kind: LibraryKind, items: List<Item>, sort: LibrarySort, isWatched: (Long) -> Boolean): List<LibraryEntry> {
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
private fun WallChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
internal fun LibraryScreen(vm: AppViewModel, state: UiState, screen: Screen.LibraryPage) {
    val key = "library-${screen.library.id}"
    var layoutSwitched by remember { mutableStateOf(false) }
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    WallChoiceChip(stringResource(Res.string.client_library_sort_title), sort == LibrarySort.TITLE) { layoutSwitched = true; sort = LibrarySort.TITLE }
                    WallChoiceChip(stringResource(Res.string.client_library_sort_recent), sort == LibrarySort.RECENT) { layoutSwitched = true; sort = LibrarySort.RECENT }
                    WallChoiceChip(stringResource(Res.string.client_library_sort_unwatched), sort == LibrarySort.UNWATCHED) { layoutSwitched = true; sort = LibrarySort.UNWATCHED }
                }
                Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    WallChoiceChip(stringResource(Res.string.client_layout_grid), state.layout == LayoutMode.Grid) { layoutSwitched = true; vm.chooseLayout(LayoutMode.Grid) }
                    WallChoiceChip(stringResource(Res.string.client_layout_list), state.layout == LayoutMode.List) { layoutSwitched = true; vm.chooseLayout(LayoutMode.List) }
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
                        m?.durationMs?.takeIf { it > 0L }?.let { add(formatTime(it)) }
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
                    .height(26.dp)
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
            LazyColumn(state = listState, modifier = Modifier.testTag("libraryList"), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 4.dp, vertical = 4.dp)) {
                items(entries, key = { it.focusId }) { entry ->
                    when (entry) {
                        is LibraryEntry.Series -> SeriesListRow(entry.group, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId }) {
                            vm.rememberFocus(key, entry.focusId); vm.openSeries(screen.library, entry.group.name)
                        }
                        is LibraryEntry.Single -> ItemListRow(entry.item, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId }) {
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
                modifier = Modifier.testTag("libraryGrid"),
                horizontalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 8.dp else 20.dp),
                contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 6.dp, vertical = if (vm.host.isTv) 4.dp else 6.dp),
            ) {
                items(entries, key = { it.focusId }) { entry ->
                    when (entry) {
                        is LibraryEntry.Series -> SeriesCard(entry.group, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId }, compact = vm.host.isTv) {
                            vm.rememberFocus(key, entry.focusId); vm.openSeries(screen.library, entry.group.name)
                        }
                        is LibraryEntry.Single -> ItemCard(entry.item, focus = entry.focusId == restore, onFocused = { focusedEntryId = entry.focusId }, compact = vm.host.isTv) {
                            vm.rememberFocus(key, entry.focusId); vm.openItem(entry.item)
                        }
                    }
                }
            }
        }
        ErrorText(state.error)
    }
}

/** One series: its episodes broken out by season, with season tabs when there is more than one season. */
@Composable
internal fun SeriesScreen(vm: AppViewModel, state: UiState, screen: Screen.Series) {
    val key = "series-${screen.library.id}-${screen.name}"
    var headerSwitched by remember { mutableStateOf(false) }
    var userMoved by remember(key) { mutableStateOf(false) }
    val episodes = groupSeries(state.libraryItems.filter { it.libraryId == screen.library.id }).firstOrNull { it.name == screen.name }?.episodes.orEmpty()
    val bySeason = remember(episodes) {
        episodes.groupBy { it.season ?: 0 }.entries.sortedBy { it.key }
    }
    val rememberedSeason = remember(episodes, state.lastFocused[key]) {
        val lastId = state.lastFocused[key]
        episodes.firstOrNull { it.id == lastId }?.let { it.season ?: 0 } ?: bySeason.firstOrNull()?.key
    }
    var selectedSeason by remember(screen.library.id, screen.name, bySeason.map { it.key }) { mutableStateOf(rememberedSeason) }
    val activeSeason = bySeason.firstOrNull { it.key == selectedSeason } ?: bySeason.firstOrNull()
    val visibleEpisodes = activeSeason?.value.orEmpty()

    Column(
        modifier = Modifier.onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown && ev.key in setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Tab)) {
                userMoved = true
            }
            false
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRowWithActions(vm, screen.name) {
            LayoutSwitcher(state.layout) { headerSwitched = true; vm.chooseLayout(it) }
        }
        if (bySeason.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 6.dp, vertical = 2.dp)) {
                items(bySeason, key = { it.key }) { (season, inSeason) ->
                    val label = if (season > 0) "${stringResource(Res.string.client_series_season, season.toString())} (${inSeason.size})" else "(${inSeason.size})"
                    ChoiceButton(label, season == activeSeason?.key) {
                        headerSwitched = true
                        selectedSeason = season
                    }
                }
            }
        } else if (activeSeason != null && activeSeason.key > 0) {
            Text(
                "${stringResource(Res.string.client_series_season, activeSeason.key.toString())} (${activeSeason.value.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = if (vm.host.isTv) 8.dp else 6.dp),
            )
        }
        if (visibleEpisodes.isNotEmpty()) vm.plugins.seasonActions.forEach { it(visibleEpisodes) }
        if (episodes.isEmpty() && !state.busy) Muted(stringResource(Res.string.client_library_empty))
        // The remote starts on the episode last opened, else the first one (unless the user just switched layout/season or moved focus).
        val focused = if (vm.host.isTv && !headerSwitched && !userMoved) {
            state.lastFocused[key]?.takeIf { id -> visibleEpisodes.any { it.id == id } } ?: visibleEpisodes.firstOrNull()?.id
        } else null
        if (state.layout == LayoutMode.List) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 4.dp, vertical = 4.dp)) {
                items(visibleEpisodes, key = { it.id }) { item ->
                    ItemListRow(item, focus = item.id == focused) { vm.rememberFocus(key, item.id); vm.openItem(item) }
                }
            }
        } else {
            LazyVerticalGrid(GridCells.Adaptive(EPISODE_CARD_WIDTH), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = if (vm.host.isTv) 8.dp else 6.dp, vertical = if (vm.host.isTv) 8.dp else 6.dp)) {
                items(visibleEpisodes, key = { it.id }) { item ->
                    ItemCard(item, focus = item.id == focused, inSeriesPage = true) { vm.rememberFocus(key, item.id); vm.openItem(item) }
                }
            }
        }
        ErrorText(state.error)
    }
}

@Composable
internal fun DetailScreen(
    vm: AppViewModel,
    state: UiState,
    item: Item,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    topBar: @Composable () -> Unit = {},
) {
    val play = remember { FocusRequester() }
    // Previous or Next was used: the remote stays on that button while the next page loads.
    var stepping by remember { mutableStateOf(false) }
    var userMoved by remember(item.id) { mutableStateOf(false) }
    var playPlaced by remember(item.id) { mutableStateOf(false) }
    var playFocused by remember(item.id) { mutableStateOf(false) }
    val loadPoster = LocalCardImage.current
    val loadBackdrop = LocalCardBackdrop.current
    val peekPoster = LocalPeekCardImage.current
    val peekBackdrop = LocalPeekCardBackdrop.current
    val progress = LocalCardProgress.current(item.id)
    val posterWidthPx = with(LocalDensity.current) { (if (vm.host.isTv) 280.dp else 200.dp).roundToPx() }
    val backdropWidthPx = with(LocalDensity.current) { 640.dp.roundToPx() }
    val initialArtwork = remember(item.id, posterWidthPx) {
        if (item.kind == ItemKind.EPISODE) peekBackdrop(item, posterWidthPx) ?: peekPoster(item, posterWidthPx)
        else peekPoster(item, posterWidthPx)
    }
    val artwork by produceState<ImageBitmap?>(initialArtwork, item.id, posterWidthPx) {
        val exactCached = if (item.kind == ItemKind.EPISODE) peekBackdrop(item, posterWidthPx) else initialArtwork
        if (exactCached != null) {
            value = exactCached
            return@produceState
        }
        value = if (item.kind == ItemKind.EPISODE) loadBackdrop(item, posterWidthPx) ?: loadPoster(item, posterWidthPx) ?: initialArtwork
        else loadPoster(item, posterWidthPx)
    }
    // F4: prefer the wide backdrop for the full-bleed background wash; fall back to artwork if none.
    val initialWideBackdrop = remember(item.id, backdropWidthPx) {
        peekBackdrop(item, backdropWidthPx)
    }
    val wideBackdrop by produceState<ImageBitmap?>(initialWideBackdrop, item.id, backdropWidthPx) {
        value = initialWideBackdrop ?: loadBackdrop(item, backdropWidthPx)
    }
    val info = LocalItemMediaInfo.current(item.id)
    val metaDetails = LocalItemDetails.current(item.id)
    val loadLogo = LocalCardLogo.current
    val cleanTitle = metaDetails?.title?.takeIf { it.isNotBlank() } ?: displayTitle(item)
    val logoWidthPx = with(LocalDensity.current) { 480.dp.roundToPx() }
    val logoBitmap by produceState<ImageBitmap?>(null, item.id, metaDetails?.images, metaDetails?.hasLogo) {
        value = if (metaDetails != null && !metaDetails.hasLogo && ImageKind.LOGO !in metaDetails.images) {
            null
        } else {
            loadLogo(item, logoWidthPx)
        }
    }
    val clockNow = LocalClockMillis.current()
    val bgColor = MaterialTheme.colorScheme.background
    val isDark = bgColor.luminance() < 0.5f
    val detailsBody: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 14.dp else 10.dp)) {
            val logo = logoBitmap
            val showLogo = logo != null && (isDark || !remember(logo) { isLogoTooBrightForLight(logo) })
            key("metaHeader") {
                if (showLogo) {
                    // J4: frameless title logo (no border, no box background).
                    Image(
                        bitmap = logo,
                        contentDescription = cleanTitle,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier
                            .heightIn(max = if (vm.host.isTv) 84.dp else 64.dp)
                            .widthIn(max = 360.dp),
                    )
                    if (item.kind == ItemKind.EPISODE) {
                        val episodeTitle = metaDetails?.title?.takeIf { it.isNotBlank() && !it.equals(item.series, ignoreCase = true) }
                            ?: item.title.takeIf { it.isNotBlank() && !it.equals(item.series, ignoreCase = true) }
                        if (episodeTitle != null) {
                            Text(
                                episodeTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    Text(
                        cleanTitle,
                        style = if (vm.host.isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                // Single meta line: year/episode · length · Ends at HH:mm · ★ rating
                val durationMs = info?.durationMs?.takeIf { it > 0L }
                val remainingMs = durationMs?.let { (it - (state.resumeMs ?: 0L)).coerceAtLeast(0L) }
                val is24Hour = rememberIs24HourFormat()
                val endsLabel = remainingMs?.let { stringResource(Res.string.client_item_ends_at, formatClockHHmm(clockNow + it, is24Hour)) }
                val ratingText = metaDetails?.rating?.let { ((it * 10).toInt() / 10.0).toString() }
                val genresLabel = metaDetails?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                val headMeta = buildList {
                    when {
                        // B5(a): never show "Season 0, episode 0" when season and episode are both missing.
                        item.kind == ItemKind.EPISODE && item.season != null && item.episode != null ->
                            add(stringResource(Res.string.client_item_episode, item.season.toString(), item.episode.toString()))
                        item.kind == ItemKind.EPISODE && (item.season != null || item.episode != null) ->
                            episodeLabel(item.season, item.episode)?.let(::add)
                        item.year != null -> add(item.year.toString())
                    }
                    durationMs?.let { add(formatTime(it)) }
                    endsLabel?.let(::add)
                }
                if (headMeta.isNotEmpty() || ratingText != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (headMeta.isNotEmpty()) {
                            Text(headMeta.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (ratingText != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (headMeta.isNotEmpty()) Text("·", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("★", style = MaterialTheme.typography.bodyMedium, color = StarGold)
                                Text(ratingText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                if (genresLabel != null) {
                    Text(genresLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Quality word chips (4K Ultra HD, HDR, Dolby Atmos) above action buttons!
                val qualityChips = info?.let { com.ks.streamflix.client.qualityLabels(it) }.orEmpty()
                if (qualityChips.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        qualityChips.forEach { label -> QualityChip(label) }
                    }
                }
                if (!item.available) Text(stringResource(Res.string.client_item_drive_missing), color = MaterialTheme.colorScheme.error)
            }
            // Play and Resume come first; calm tonal secondary buttons wrap neatly. Zero Delete controls.
            key("actions") {
                FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val resume = state.resumeMs
                val primaryLabel = when {
                    item.kind == ItemKind.DOCUMENT -> stringResource(Res.string.client_item_open_file)
                    resume != null -> stringResource(Res.string.client_item_resume, formatTime(resume))
                    else -> stringResource(Res.string.client_item_play)
                }
                val primaryStart = if (item.kind != ItemKind.DOCUMENT && resume != null) resume else 0L
                key("primary") {
                    PrimaryButton(
                        primaryLabel,
                        Modifier
                            .focusRequester(play)
                            .onGloballyPositioned { playPlaced = true }
                            .onFocusChanged { playFocused = it.isFocused },
                        enabled = !state.offline,
                    ) { vm.play(item, primaryStart) }
                }
                if (item.kind != ItemKind.DOCUMENT && resume != null) {
                    key("startOver") {
                        TonalActionButton(onClick = { vm.play(item, 0) }, enabled = !state.offline) { Text(stringResource(Res.string.client_item_start_over)) }
                    }
                }
                LaunchedEffect(item.id, playPlaced, state.resumeMs, state.offline, showLogo, metaDetails != null, info != null) {
                    if (vm.host.isTv && !stepping && !userMoved && !state.offline && playPlaced && !playFocused) {
                        withFrameNanos { }
                        if (!stepping && !userMoved && !playFocused) {
                            runCatching { play.requestFocus() }
                        }
                    }
                }
                if (state.offline) Muted(stringResource(Res.string.client_item_play_offline))
                // B5(a): hide dead Previous/Next episode buttons when an episode has no numbering and no neighbors.
                if (item.kind == ItemKind.EPISODE && (item.season != null || item.episode != null || state.previousEpisode != null || state.nextEpisode != null)) {
                    key("episodeSteps") {
                        EpisodeStep(stringResource(Res.string.client_item_previous_episode), state.previousEpisode) { stepping = true; vm.openEpisode(it) }
                        EpisodeStep(stringResource(Res.string.client_item_next_episode), state.nextEpisode) { stepping = true; vm.openEpisode(it) }
                    }
                }
                if (item.kind != ItemKind.DOCUMENT) state.watched?.let { watched ->
                    key("watched") {
                        TonalActionButton(
                            onClick = { vm.setWatched(item, !watched) },
                            modifier = Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(watched) },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WatchedCheckIcon(checked = watched, tint = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(Res.string.client_item_watched))
                            }
                        }
                    }
                }
                vm.plugins.itemActions.forEachIndexed { i, action ->
                    if (action.isAvailable()) TonalActionButton(onClick = { vm.runAction(i, item) }) { Text(action.label()) }
                }
            }
            }
            // Description right under action buttons when cached in hero details
            metaDetails?.plot?.let { plot ->
                Text(plot, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f), modifier = Modifier.widthIn(max = 720.dp))
            }
            vm.plugins.detailSections.forEach { it.Content(item) }
            // Technical container/size/filename info kept in small print at the end (no live blur, zero Delete).
            Text(
                buildString {
                    append(item.container.uppercase())
                    append(" · ")
                    append(formatSize(item.size))
                    if (item.title.isNotBlank()) {
                        append(" · ")
                        append(item.title)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ErrorText(state.error)
            if (metaDetails != null && "tmdb" in metaDetails.sources) {
                Text(
                    stringResource(Res.string.details_attribution_tmdb),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val posterBox: @Composable (Modifier) -> Unit = { m ->
        val aspect = when (item.kind) {
            ItemKind.EPISODE -> EPISODE_ASPECT
            ItemKind.MOVIE -> POSTER_ASPECT
            else -> SQUARE_ASPECT
        }
        Box(
            m
                .aspectRatio(aspect)
                .clip(PictureShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), PictureShape),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = artwork
            val posterFade = Modifier.fadeInWhenLoaded(bitmap != null, skipFade = initialArtwork != null)
            if (bitmap != null) {
                Image(
                    bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (item.kind == ItemKind.DOCUMENT) Alignment.TopCenter else Alignment.Center,
                    modifier = Modifier.fillMaxSize().then(posterFade),
                )
            } else {
                Text((item.series ?: item.title).take(1).uppercase(), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (progress != null && progress > 0f) {
                MediaProgressBar(
                    progress = progress,
                    height = if (vm.host.isTv) LookTokens.ProgressHeightTv else LookTokens.ProgressHeightDefault,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key in setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Tab)) {
                    userMoved = true
                }
                false
            },
    ) {
        // F2/F3/F4: edge-to-edge full-bleed wide backdrop (poster only if no backdrop) with ONE smooth
        // vertical fade + ONE gentle left readability veil (zero vertical stripes, zero live blur).
        val bgImage = wideBackdrop ?: artwork
        val backdropFade = Modifier.fadeInWhenLoaded(bgImage != null, skipFade = (initialWideBackdrop ?: initialArtwork) != null)
        bgImage?.let { bmp ->
            Box(Modifier.fillMaxWidth().height(if (vm.host.isTv) 480.dp else 360.dp).align(Alignment.TopCenter)) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (isDark) 0.28f else 0.10f).then(backdropFade),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to bgColor.copy(alpha = 0.25f),
                            0.55f to bgColor.copy(alpha = 0.72f),
                            1f to bgColor,
                        ),
                    ),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to bgColor.copy(alpha = 0.50f),
                            0.65f to Color.Transparent,
                        ),
                    ),
                )
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 20.dp else 14.dp),
        ) {
            topBar()
            // A movie's title is the heading below; the bar names the series only for an episode (SF-032).
            BackRow(vm, if (item.kind == ItemKind.EPISODE) item.series ?: item.title else "")
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 680.dp * maxOf(1f, LocalDensity.current.fontScale)
                if (wide) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (vm.host.isTv) 32.dp else 24.dp), verticalAlignment = Alignment.Top) {
                        posterBox(Modifier.width(if (vm.host.isTv) 256.dp else 196.dp))
                        Column(Modifier.weight(1f).widthIn(max = 860.dp)) { detailsBody() }
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        posterBox(Modifier.width(if (item.kind == ItemKind.EPISODE) 260.dp else 160.dp))
                        detailsBody()
                    }
                }
            }
        }
    }
}

/** "Previous episode" or "Next episode": dimmed, and doing nothing, where there is none (it keeps its place for a remote). */
@Composable
private fun EpisodeStep(label: String, episode: Item?, open: (Item) -> Unit) {
    TonalActionButton(onClick = { episode?.let(open) }, modifier = Modifier.alpha(if (episode == null) 0.4f else 1f)) { Text(label) }
}

/** Empty space under the last section of a long page, so its end clears the window edge even when the window's measured height is off. */
internal val SCROLL_END_ROOM = 96.dp

@Composable
internal fun SettingsScreen(vm: AppViewModel, state: UiState) {
    // The D-pad focus starts on the Language drop-down. Choosing a language rebuilds the screen in it (ProvideLanguage), so this also
    // brings the focus back to that drop-down.
    val chosen = remember { FocusRequester() }
    val scroll = rememberScrollState()
    // SF-047: the menu's "Check for updates" shows App updates, the last section, whatever the window size; the result appears there a moment later.
    LaunchedEffect(state.settingsToUpdates) {
        if (state.settingsToUpdates > 0) kotlinx.coroutines.withTimeoutOrNull(20_000) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    }
    val language = LocalAppLanguage.current
    val maxWidth = if (vm.host.isTv) 720.dp else 640.dp
    Box(Modifier.fillMaxWidth().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = maxWidth).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            BackRow(vm, stringResource(Res.string.common_settings))
            val languageName = stringResource(if (resolveLanguage(LanguageChoice.System, vm.host.preferredLanguages) == "hi") Res.string.common_language_hindi else Res.string.common_language_english)
            SettingsSection(stringResource(Res.string.client_settings_appearance)) {
                SettingsRows(listOf(
                    "language" to {
                        SettingRow(stringResource(Res.string.common_language)) {
                            SettingDropDown(
                                state.language,
                                listOf(
                                    DropDownOption(LanguageChoice.System, stringResource(Res.string.client_settings_language_system, languageName)),
                                    DropDownOption(LanguageChoice.English, stringResource(Res.string.common_language_english)),
                                    DropDownOption(LanguageChoice.Hindi, stringResource(Res.string.common_language_hindi)),
                                ),
                                vm::chooseLanguage, "settingLanguage", focus = chosen,
                            )
                        }
                    },
                    "theme" to {
                        SettingRow(stringResource(Res.string.common_theme_title)) {
                            SettingDropDown(
                                state.theme,
                                listOf(
                                    DropDownOption(
                                        ThemeMode.SYSTEM,
                                        stringResource(Res.string.common_theme_system),
                                        leading = { ThemeSwatch(ThemeMode.SYSTEM) },
                                        supporting = stringResource(Res.string.client_settings_theme_system_desc),
                                    ),
                                    DropDownOption(
                                        ThemeMode.LIGHT,
                                        stringResource(Res.string.common_theme_light),
                                        leading = { ThemeSwatch(ThemeMode.LIGHT) },
                                        supporting = stringResource(Res.string.client_settings_theme_light_desc),
                                    ),
                                    DropDownOption(
                                        ThemeMode.DARK,
                                        stringResource(Res.string.common_theme_dark),
                                        leading = { ThemeSwatch(ThemeMode.DARK) },
                                        supporting = stringResource(Res.string.client_settings_theme_dark_desc),
                                    ),
                                ),
                                vm::chooseTheme, "settingTheme",
                                buttonMinWidth = 176.dp,
                                menuMinWidth = 280.dp,
                            )
                        }
                    },
                    "layout" to {
                        SettingRow(stringResource(Res.string.client_layout_title)) {
                            SettingDropDown(
                                state.layout,
                                listOf(
                                    DropDownOption(LayoutMode.Grid, stringResource(Res.string.client_layout_grid)),
                                    DropDownOption(LayoutMode.List, stringResource(Res.string.client_layout_list)),
                                ),
                                vm::chooseLayout, "settingLayout",
                            )
                        }
                    },
                ))
            }
            if (state.server != null || vm.client != null || state.profile != null || state.user != null) {
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SettingsSection(stringResource(Res.string.client_settings_server_profile)) {
                    val profileRow: Pair<String, @Composable () -> Unit>? = if (state.profile != null) "profile" to { ProfileDropDown(vm, state) } else null
                    SettingsRows(listOfNotNull(
                        profileRow,
                        "about" to {
                            Muted(stringResource(Res.string.client_settings_server, state.serverName?.let { "$it (${state.server})" } ?: state.server.orEmpty()))
                            state.user?.let { Muted(stringResource(Res.string.client_settings_user, it)) }
                            state.profile?.let { name ->
                                state.device?.let { Muted(stringResource(Res.string.client_settings_device, it)) }
                                Muted(stringResource(Res.string.client_profiles_watching, state.activeProfile?.shownName(language) ?: name))
                            }
                        },
                        "actions" to {
                            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp)) {
                                    Text(stringResource(if (vm.keepsSeveralServers) Res.string.client_servers_heading else Res.string.client_settings_change_server))
                                }
                                OutlinedButton(onClick = vm::signOut, modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp)) {
                                    Text(stringResource(Res.string.client_settings_sign_out))
                                }
                            }
                        },
                    ))
                }
            }
            if (vm.plugins.playbackSettings.isNotEmpty() || vm.host.turnsWithPhone) {
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SettingsSection(stringResource(Res.string.client_settings_playback)) {
                    val rotation: Pair<String, @Composable () -> Unit>? = if (vm.host.turnsWithPhone) "rotation" to { ScreenRotationSetting(vm.host.settings) } else null
                    SettingsRows(vm.plugins.playbackSettings.mapIndexed { i, row -> "plugin$i" to row } + listOfNotNull(rotation))
                }
            }
            // Once: the app updates section says it where there is one.
            if (!vm.plugins.showsVersion) Muted(stringResource(Res.string.client_settings_version, vm.host.appVersion))
            // G3 problem journal: "Report a problem" and separate "Problems and ideas" page in Settings.
            if (vm.client != null) {
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SettingsSection(stringResource(Res.string.client_problems_report_title)) {
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = vm::openReportProblem, modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp)) {
                            Text(stringResource(Res.string.client_problems_report_title))
                        }
                        OutlinedButton(onClick = vm::openProblemsList, modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp)) {
                            Text(stringResource(Res.string.client_problems_list_title))
                        }
                    }
                    state.problemStatusKey?.let { key ->
                        val statusMsg = when (key) {
                            "client.problems.saved" -> stringResource(Res.string.client_problems_saved)
                            else -> stringResource(Res.string.client_problems_queued_offline)
                        }
                        Text(statusMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            CompositionLocalProvider(com.ks.streamflix.client.plugin.LocalDevUpdateChecked provides state.devUpdateChecked) {
                vm.plugins.settingsSections.forEach { section ->
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    section()
                }
            }
            // SF-049: room under the last section so the end can always be scrolled clear of the bottom edge.
            Spacer(Modifier.height(SCROLL_END_ROOM))
        }
    }
    LaunchedEffect(Unit) {
        vm.refreshDeviceName()
        if (vm.host.isTv) focusWhenPlaced(chosen)
    }
}

/** Settings, Playback, Screen rotation (phone only): three choices, remembered per OS user, with the hint that the rotate button works while the system's auto-rotate is off. */
@Composable
private fun ScreenRotationSetting(settings: com.ks.streamflix.client.settings.SettingsStore) {
    var chosen by remember { mutableStateOf(RotationChoices.of(settings.getString(SettingKeys.SCREEN_ROTATION))) }
    SettingRow(stringResource(Res.string.client_settings_rotation_title)) {
        SettingDropDown(
            chosen,
            listOf(
                DropDownOption(RotationChoices.FOLLOW, stringResource(Res.string.client_settings_rotation_follow)),
                DropDownOption(RotationChoices.LANDSCAPE, stringResource(Res.string.client_settings_rotation_landscape)),
                DropDownOption(RotationChoices.UPRIGHT, stringResource(Res.string.client_settings_rotation_upright)),
            ),
            { id -> chosen = id; settings.putString(SettingKeys.SCREEN_ROTATION, id) }, "settingRotation",
        )
    }
    Muted(stringResource(Res.string.client_settings_rotation_hint))
}

// ---- Several servers (phase 2, train B) ----------------------------------------------------------

/** The saved servers: choose one to switch to it, remove one, or add another. */
@Composable
private fun ServersScreen(vm: AppViewModel, state: UiState) {
    val removing = state.removing
    if (removing != null) return RemoveServer(vm, removing)
    // The focus returns to where it was, else starts on the server in use.
    val focused = state.serverFocus?.takeIf { key -> key == ADD_SERVER || state.servers.any { it.key == key } }
        ?: (state.servers.firstOrNull { it.current } ?: state.servers.firstOrNull())?.key ?: ADD_SERVER
    Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackRow(vm, stringResource(Res.string.client_servers_heading))
        state.servers.forEach { server ->
            key(server.key) {
                val row = remember { FocusRequester() }
                val remove = remember { FocusRequester() }
                val status = when {
                    !server.signedIn -> stringResource(Res.string.client_servers_signed_out)
                    server.current -> stringResource(Res.string.client_servers_in_use)
                    else -> null
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ListRow(server.name, listOfNotNull(server.address, status).joinToString(" · "), Modifier.weight(1f).focusRequester(row)) {
                        vm.switchServer(server.key)
                    }
                    if (!server.current) {
                        OutlinedButton(onClick = { vm.switchServer(server.key) }, modifier = Modifier.focusRing(PillShape)) {
                            Text(stringResource(Res.string.client_servers_use))
                        }
                    }
                    OutlinedButton(onClick = { vm.askRemoveServer(server.key) }, modifier = Modifier.focusRequester(remove).focusRing(PillShape)) {
                        Text(stringResource(Res.string.common_remove))
                    }
                }
                if (vm.host.isTv && server.key == focused) {
                    LaunchedEffect(Unit) { runCatching { (if (state.focusRemove) remove else row).requestFocus() } }
                }
            }
        }
        val add = remember { FocusRequester() }
        OutlinedButton(onClick = vm::addServer, modifier = Modifier.focusRequester(add).focusRing(PillShape)) {
            Text(stringResource(Res.string.client_servers_add))
        }
        if (vm.host.isTv && focused == ADD_SERVER) LaunchedEffect(Unit) { runCatching { add.requestFocus() } }
        ErrorText(state.error)
    }
}

@Composable
private fun RemoveServer(vm: AppViewModel, server: ServerRow) {
    val cancel = remember { FocusRequester() }
    Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(Res.string.client_servers_remove_question, server.name))
        Muted(server.address)
        Text(stringResource(Res.string.client_servers_remove_help))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The focus starts on the harmless one.
            OutlinedButton(onClick = vm::keepServer, modifier = Modifier.focusRequester(cancel).focusRing(PillShape)) { Text(stringResource(Res.string.common_cancel)) }
            OutlinedButton(onClick = vm::removeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_remove)) }
        }
    }
    LaunchedEffect(server.key) { if (vm.host.isTv) runCatching { cancel.requestFocus() } }
}

// ---- Parts --------------------------------------------------------------------------------------

/**
 * One of several choices (language, subtitles). The same button whether chosen or not, only its
 * colours change, so the D-pad focus stays on it when it is chosen.
 */
@Composable
fun ChoiceButton(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground,
    )
    Button(
        onClick = onClick, colors = colors, modifier = modifier.focusRing(PillShape),
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) { Text(label) }
}

/** A card whose picture did not come is asked again after each of these waits (SF-095). */
private val POSTER_RETRY_MILLIS = listOf(8_000L, 30_000L)

/** Poster cards (movies, series) use 2:3 portrait artwork; episode stills use 16:9; songs, photos and files use 1:1. */
internal val CARD_WIDTH = 152.dp
internal val TV_CARD_WIDTH = 112.dp
internal val EPISODE_CARD_WIDTH = 240.dp
internal val WIDE_CONTINUE_WIDTH_TV = 208.dp
internal val WIDE_CONTINUE_WIDTH = 224.dp
internal val MY_MEDIA_CARD_WIDTH = 148.dp
internal val MY_MEDIA_CARD_WIDTH_TV = 140.dp
private const val POSTER_ASPECT = 2f / 3f
private const val EPISODE_ASPECT = 16f / 9f
private const val SQUARE_ASPECT = 1f
private val CARD_PICTURE_WIDTH = 160.dp
private val EPISODE_PICTURE_WIDTH = 240.dp
private val PictureShape = RoundedCornerShape(12.dp)

@Composable
private fun MyMediaRow(rows: List<LibraryRow>, restoreId: Long?, onFocused: () -> Unit, open: (Library) -> Unit) {
    val isTv = LocalIsTv.current
    val homeInset = LocalHomeHorizontalInset.current
    val rowInset = if (isTv) 8.dp else 6.dp
    val cardWidth = if (isTv) MY_MEDIA_CARD_WIDTH_TV else MY_MEDIA_CARD_WIDTH
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = homeInset + rowInset, vertical = if (isTv) 8.dp else 6.dp),
    ) {
        items(rows, key = { it.library.id }) { row ->
            MyMediaCard(row, Modifier.width(cardWidth), focus = row.library.id == restoreId, onFocused = onFocused) { open(row.library) }
        }
    }
}

/** One library in "My Media": frameless 16:9 artwork with clean title underneath (soft gradient tile when no preview). */
@Composable
private fun MyMediaCard(row: LibraryRow, modifier: Modifier = Modifier, focus: Boolean = false, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val title = libraryTitle(row.library)
    val kindLabel = libraryKindLabel(row.library.kind)
    val preview = row.items.firstOrNull { it.kind != ItemKind.DOCUMENT }
    val baseTint = MaterialTheme.colorScheme.surfaceVariant
    val secondaryTint = MaterialTheme.colorScheme.secondary
    val isTv = LocalIsTv.current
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
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val loadPoster = LocalCardImage.current
        val loadBackdrop = LocalCardBackdrop.current
        val peekPoster = LocalPeekCardImage.current
        val peekBackdrop = LocalPeekCardBackdrop.current
        val widthPx = with(LocalDensity.current) { EPISODE_PICTURE_WIDTH.roundToPx() }
        val initialImage = remember(preview?.id, widthPx) {
            preview?.let { peekBackdrop(it, widthPx) ?: peekPoster(it, widthPx) }
        }
        val image by produceState<ImageBitmap?>(initialImage, preview?.id, widthPx) {
            value = initialImage
            if (preview != null && initialImage == null) {
                value = loadBackdrop(preview, widthPx) ?: loadPoster(preview, widthPx)
            }
        }
        // F1: cardFocusFrame (scale + border) BEFORE clip so the enlarged ring is never clipped at the sides.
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
            val bitmap = image
            val imgFade = Modifier.fadeInWhenLoaded(bitmap != null, skipFade = initialImage != null)
            if (bitmap != null) Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(imgFade))
            else Text(title.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f))
            if (!isTv && hovered) {
                Box(Modifier.fillMaxSize().background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!kindLabel.equals(title, ignoreCase = true)) {
                Text(kindLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun formatRemainingLabel(remainingMs: Long): String {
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
                    shownInfo?.durationMs?.takeIf { it > 0L }?.let { add(formatTime(it)) }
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
    // J2: films/items NEVER show an unwatched count badge.
    PosterCard(
        item, (item.series ?: item.title), displayTitle(item),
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

/** A series: its first episode's poster, its name, episode count, and unwatched count badge (or tick when all watched). */
@Composable
private fun SeriesCard(
    series: SeriesGroup,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    onFocused: () -> Unit = {},
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val count = series.episodes.size
    val isWatched = LocalCardWatched.current
    val unwatched = series.episodes.count { !isWatched(it.id) }
    val allWatched = series.episodes.isNotEmpty() && unwatched == 0
    PosterCard(
        series.episodes.first(), series.name, series.name,
        pluralStringResource(Res.plurals.client_series_episodes, count, count.toString()),
        modifier, focus, onFocused,
        aspectRatio = POSTER_ASPECT,
        preferBackdrop = false,
        forceWide = false,
        unwatchedBadge = unwatched.takeIf { it > 0 },
        watchedOverride = allWatched,
        compact = compact,
        onClick = onClick,
    )
}

@Composable
private fun SeriesRow(series: List<SeriesGroup>, restoreId: Long?, onFocused: () -> Unit, open: (SeriesGroup) -> Unit) {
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
private fun PosterCard(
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
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .graphicsLayer { scaleX = hoverScale; scaleY = hoverScale }
                .cardFocusFrame(focused, isTv = isTv, shape = PictureShape)
                .clip(PictureShape)
                .background(bgBrush),
            contentAlignment = Alignment.Center,
        ) {
            val art = cardArt
            val imgFade = Modifier.fadeInWhenLoaded(art != null, skipFade = initialArt != null)
            if (art != null) {
                if (art.isPosterFallback) {
                    // J3: poster fallback inside a 16:9 Continue watching card uses Fit so heads are never cut off.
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
            val titleStyle = if (compact) MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp) else MaterialTheme.typography.bodyMedium
            val detailStyle = if (compact) MaterialTheme.typography.labelSmall.copy(lineHeight = 13.sp) else MaterialTheme.typography.bodySmall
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

@Composable
private fun LayoutSwitcher(current: LayoutMode, onChoose: (LayoutMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceButton(stringResource(Res.string.client_layout_grid), current == LayoutMode.Grid) { onChoose(LayoutMode.Grid) }
        ChoiceButton(stringResource(Res.string.client_layout_list), current == LayoutMode.List) { onChoose(LayoutMode.List) }
    }
}

@Composable
private fun BackRowWithActions(vm: AppViewModel, title: String, actions: @Composable () -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 600.dp * maxOf(1f, LocalDensity.current.fontScale)
        if (narrow) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BackRow(vm, title)
                actions()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { vm.back() }, modifier = Modifier.focusRing(PillShape)) { Text("← " + stringResource(Res.string.common_back)) }
                    if (title.isNotEmpty()) Heading(title, maxLines = 1)
                }
                actions()
            }
        }
    }
}

@Composable
private fun SeriesListRow(series: SeriesGroup, modifier: Modifier = Modifier, focus: Boolean = false, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val count = series.episodes.size
    MediaListRow(
        picture = series.episodes.first(),
        initial = series.name,
        title = series.name,
        detail = pluralStringResource(Res.plurals.client_series_episodes, count, count.toString()),
        thumbWidth = 56.dp,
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
    val (thumbWidth, aspect) = when (item.kind) {
        ItemKind.MOVIE -> 56.dp to POSTER_ASPECT
        ItemKind.EPISODE -> 128.dp to EPISODE_ASPECT
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> 64.dp to SQUARE_ASPECT
    }
    val detail = if (!item.available) {
        stringResource(Res.string.client_item_unavailable)
    } else when (item.kind) {
        ItemKind.MOVIE -> listOfNotNull(item.year?.toString(), item.container.uppercase(), formatSize(item.size)).joinToString(" · ")
        ItemKind.EPISODE -> listOfNotNull(item.container.uppercase(), formatSize(item.size)).joinToString(" · ")
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT ->
            listOfNotNull(subtitle(item).ifEmpty { null }, formatSize(item.size)).joinToString(" · ")
    }
    MediaListRow(
        picture = item,
        initial = item.series ?: item.title,
        title = displayTitle(item),
        detail = detail,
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
private fun MediaListRow(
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
) {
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
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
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
                Text(initial.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(breakableName(title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
internal fun BackRow(vm: AppViewModel, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { vm.back() }, modifier = Modifier.heightIn(min = 48.dp).focusRing(PillShape)) { Text("← " + stringResource(Res.string.common_back)) }
        if (title.isNotEmpty()) Heading(title)
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun PrimaryButton(text: String, modifier: Modifier = Modifier, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val base = if (LocalIsTv.current) modifier else modifier.heightIn(min = 48.dp)
    Button(onClick = onClick, enabled = enabled && !busy, modifier = base.focusRing(PillShape), colors = ButtonDefaults.buttonColors()) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(text)
    }
}

/**
 * The search for the server (specs/reconnect.md): which one is being looked for, and once it was
 * not found, that with "Pair again with PIN".
 */
@Composable
internal fun ServerSearch(vm: AppViewModel, state: UiState) {
    if (state.link == ServerLink.OK && state.offline) {
        Column(Modifier.widthIn(max = 520.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val name = state.serverName
            Text(
                if (name.isNullOrBlank()) stringResource(Res.string.client_server_offline_yours) else stringResource(Res.string.client_server_offline, name),
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) {
                Text(stringResource(if (vm.keepsSeveralServers) Res.string.client_servers_heading else Res.string.client_settings_change_server))
            }
            vm.plugins.offlineEntries.forEach { it() }
        }
        return
    }
    if (state.link == ServerLink.OK) return
    Column(Modifier.widthIn(max = 520.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        vm.plugins.offlineEntries.forEach { it() }
        val name = state.serverName
        if (state.link == ServerLink.SEARCHING) {
            Muted(if (name.isNullOrBlank()) stringResource(Res.string.client_server_looking_yours) else stringResource(Res.string.client_server_looking, name))
        } else {
            val text = if (state.identityChanged) stringResource(Res.string.client_server_identity_changed) else if (name.isNullOrBlank()) stringResource(Res.string.client_server_unable_yours, state.server.orEmpty()) else stringResource(Res.string.client_server_unable, name, state.server.orEmpty())
            Text(text, color = MaterialTheme.colorScheme.error)
            if (state.identityChanged) {
                val again = remember { FocusRequester() }
                OutlinedButton(onClick = vm::pairAgain, modifier = Modifier.focusRequester(again).focusRing(PillShape)) { Text(stringResource(Res.string.client_server_pair_again)) }
                if (vm.host.isTv) LaunchedEffect(state.link, state.identityChanged) { runCatching { again.requestFocus() } }
            } else {
                val retry = remember { FocusRequester() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = vm::retry, modifier = Modifier.focusRequester(retry).focusRing(PillShape)) { Text(stringResource(Res.string.common_retry)) }
                    OutlinedButton(onClick = vm::pairAgain, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_server_pair_again)) }
                }
                if (vm.host.isTv) LaunchedEffect(state.link, state.identityChanged) { runCatching { retry.requestFocus() } }
            }
        }
        // The loading screen has no other way on.
        if (state.screen == Screen.Loading) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_settings_change_server)) }
            TextButton(onClick = vm::openSettings, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_settings)) }
        }
        }
    }
}

/** An error from a language-file key (a server error code or `client.*`). */
@Composable
fun ErrorText(code: String?) {
    // A server not found is told at the top, with "Pair again with PIN".
    if (code == null || code == "client.server.unable") return
    val resource = Res.allStringResources[resourceName(code)] ?: Res.allStringResources["common_error_generic"]
    Text(resource?.let { stringResource(it) } ?: code, color = MaterialTheme.colorScheme.error)
}

/** `client.error.noPlayer` → `client_error_no_player`, as the language tool names Android resources. */
fun resourceName(key: String): String = buildString {
    key.forEach { c ->
        when {
            c == '.' -> append('_')
            c.isUpperCase() -> append('_').append(c.lowercaseChar())
            else -> append(c)
        }
    }
}

/** `S4 E4`, `S4` or `E4`; null when the file gives neither (it is then shown by its title alone, never as "S0 E0"). */
fun episodeLabel(season: Int?, episode: Int?): String? = listOfNotNull(season?.let { "S$it" }, episode?.let { "E$it" }).joinToString(" ").ifEmpty { null }

fun displayTitle(item: Item): String {
    val shown = item.displayTitle?.takeIf { it.isNotBlank() } ?: item.title
    return when (item.kind) {
        ItemKind.MOVIE -> shown
        ItemKind.EPISODE -> episodeLabel(item.season, item.episode)?.let { "$it · $shown" } ?: shown
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> shown
    }
}

private fun subtitle(item: Item): String = when (item.kind) {
    ItemKind.MOVIE -> item.year?.toString() ?: item.container.uppercase()
    ItemKind.EPISODE -> item.series.orEmpty()
    ItemKind.PHOTO, ItemKind.SONG, ItemKind.DOCUMENT -> item.container.uppercase()
    ItemKind.VIDEO, ItemKind.MUSIC_VIDEO -> "▶ " + item.container.uppercase()
}

/** `1:02:03` or `2:03`. */
fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}" else "$m:${s.toString().padStart(2, '0')}"
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "${(bytes * 10 / (1L shl 30)) / 10.0} GB"
    bytes >= 1L shl 20 -> "${bytes / (1L shl 20)} MB"
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B" // SF-074: a small file is not "0 KB"
}


@Composable
internal fun libraryKindLabel(kind: LibraryKind): String = stringResource(
    when (kind) {
        LibraryKind.MOVIES -> Res.string.client_library_kind_movies
        LibraryKind.SHOWS -> Res.string.client_library_kind_shows
        LibraryKind.PHOTOS -> Res.string.client_library_kind_photos
        LibraryKind.SONGS -> Res.string.client_library_kind_songs
        LibraryKind.MUSIC_VIDEOS -> Res.string.client_library_kind_music_videos
        LibraryKind.DOCUMENTS -> Res.string.client_library_kind_documents
    },
)

/**
 * A library's title on the screen: the name the owner gave it on the server dashboard (shown as typed), else the default
 * name of its kind in the app's language: Movies, Series, Songs, Music Videos, Photos, Documents & Files (owner, 2026-12-14;
 * SF-028 for the language). Display only: the kind and the ID do not change.
 */
/** Returns true when a title logo's opaque pixels are too bright to read comfortably on a light theme background. */
internal fun isLogoTooBrightForLight(bitmap: ImageBitmap): Boolean {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return false
    return try {
        val stepX = maxOf(1, w / 256)
        val stepY = maxOf(1, h / 256)
        val row = IntArray(w)
        var opaqueCount = 0L
        var luminanceSum = 0.0
        var y = 0
        while (y < h) {
            bitmap.readPixels(buffer = row, startX = 0, startY = y, width = w, height = 1)
            var x = 0
            while (x < w) {
                val px = row[x]
                val alpha = (px ushr 24) and 0xFF
                if (alpha >= 64) {
                    val r = ((px ushr 16) and 0xFF) / 255f
                    val g = ((px ushr 8) and 0xFF) / 255f
                    val b = (px and 0xFF) / 255f
                    luminanceSum += (0.2126f * r + 0.7152f * g + 0.0722f * b)
                    opaqueCount++
                }
                x += stepX
            }
            y += stepY
        }
        opaqueCount > 0L && (luminanceSum / opaqueCount) > 0.78
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: UnsupportedOperationException) {
        false
    }
}

@Composable
internal fun libraryCountLabel(kind: LibraryKind, count: Int): String = pluralStringResource(
    when (kind) {
        LibraryKind.MOVIES -> Res.plurals.client_library_count
        LibraryKind.SHOWS -> Res.plurals.client_library_count_shows
        LibraryKind.PHOTOS -> Res.plurals.client_photos_count
        LibraryKind.SONGS -> Res.plurals.client_songs_count
        LibraryKind.MUSIC_VIDEOS -> Res.plurals.client_library_count_music_videos
        LibraryKind.DOCUMENTS -> Res.plurals.client_library_count_documents
    },
    count,
    count.toString(),
)

@Composable
internal fun libraryTitle(library: Library): String =
    library.displayName?.takeIf { it.isNotBlank() } ?: libraryKindLabel(library.kind)
