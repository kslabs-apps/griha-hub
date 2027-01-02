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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import com.ks.streamflix.client.resources.client_duration_h
import com.ks.streamflix.client.resources.client_duration_hm
import com.ks.streamflix.client.resources.client_duration_m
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
            LocalCardProgress provides remember(vm) { { id -> vm.plugins.cardProgress?.invoke(id) } },
            LocalCardRemainingMs provides remember(vm) { { id -> vm.plugins.cardRemainingMs?.invoke(id) } },
            LocalCardWatched provides remember(vm) { { id -> vm.plugins.cardWatched?.invoke(id) == true } },
            LocalCardWatchProgress provides remember(vm) { { id -> vm.plugins.cardWatchProgress?.invoke(id) } },
            LocalLibraryWatchedLoaded provides remember(vm) { { libId -> vm.plugins.cardLibraryWatchedLoaded?.invoke(libId) ?: true } },
            LocalCardImageIsFrame provides { item ->
                val c = vm.client
                c != null && ImageCache.isFrameSource("${c.cacheKey}|${item.id}")
            },
            LocalCardBlurredImage provides { item, width ->
                val c = vm.client
                if (c == null) null else ImageCache.peek("${c.cacheKey}|${item.id}|poster|$width|blur24")
            },
            LocalPeekCardBlurredImage provides { item, width ->
                val c = vm.client
                if (c == null) null else ImageCache.peek("${c.cacheKey}|${item.id}|poster|$width|blur24")
            },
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
                val stateHolder = rememberSaveableStateHolder()
                val stateKeysToRemove by vm.stateKeysToRemove.collectAsState()
                LaunchedEffect(stateKeysToRemove) {
                    if (stateKeysToRemove.isNotEmpty()) {
                        stateKeysToRemove.forEach { stateHolder.removeState(it) }
                        vm.acknowledgeRemovedStateKeys(stateKeysToRemove)
                    }
                }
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
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val showRail = shouldShowNavRail(maxWidth, host.isTv, screen)
                CompositionLocalProvider(LocalNavRailVisible provides showRail) {
                Row(Modifier.fillMaxSize()) {
                if (showRail) {
                    SlimNavRail(vm, state)
                }
                Box(Modifier.weight(1f).fillMaxSize()) {
                stateHolder.SaveableStateProvider(vm.currentSavedStateKey()) {
                // Overscan-safe margins on a TV: 48 dp sideways, 27 dp top and bottom (rail handles left overscan when shown).
                val padding = if (host.isTv) {
                    PaddingValues(start = if (showRail) 20.dp else 48.dp, end = 48.dp, top = 27.dp, bottom = 27.dp)
                } else {
                    PaddingValues(16.dp)
                }
                if (screen is Screen.Detail) {
                    DetailScreen(vm, state, screen.item, contentPadding = padding) {
                        header()
                        ServerSearch(vm, state)
                    }
                    return@SaveableStateProvider
                }
                if (screen is Screen.Series) {
                    SeriesScreen(
                        vm,
                        state,
                        screen,
                        contentPadding = padding,
                        topBar = {
                            header()
                            ServerSearch(vm, state)
                        },
                    )
                    return@SaveableStateProvider
                }
                if (screen is Screen.Home) {
                    val layoutDir = LocalLayoutDirection.current
                    val hInset = padding.calculateLeftPadding(layoutDir)
                    val endInset = padding.calculateRightPadding(layoutDir)
                    val topPad = padding.calculateTopPadding()
                    val bottomPad = padding.calculateBottomPadding()
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxWidth().padding(start = hInset, end = endInset, top = topPad)) {
                            header()
                            ServerSearch(vm, state)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            HomeScreen(vm, state, contentPadding = PaddingValues(start = hInset, end = endInset, top = 8.dp, bottom = bottomPad))
                        }
                    }
                    return@SaveableStateProvider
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
                val titleMinHeight = if (vm.host.isTv) 84.dp else 64.dp
                Box(Modifier.heightIn(min = titleMinHeight), contentAlignment = Alignment.BottomStart) {
                    if (showLogo) {
                        // J4: frameless title logo (no border, no box background).
                        if (item.kind == ItemKind.EPISODE) {
                            val episodeTitle = metaDetails?.title?.takeIf { it.isNotBlank() && !it.equals(item.series, ignoreCase = true) }
                                ?: item.title.takeIf { it.isNotBlank() && !it.equals(item.series, ignoreCase = true) }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Image(
                                    bitmap = logo,
                                    contentDescription = cleanTitle,
                                    contentScale = ContentScale.Fit,
                                    alignment = Alignment.CenterStart,
                                    modifier = Modifier
                                        .heightIn(max = if (vm.host.isTv) 52.dp else 36.dp)
                                        .widthIn(max = 360.dp),
                                )
                                if (episodeTitle != null) {
                                    Text(
                                        episodeTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        } else {
                            Image(
                                bitmap = logo,
                                contentDescription = cleanTitle,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                modifier = Modifier
                                    .heightIn(max = titleMinHeight)
                                    .widthIn(max = 360.dp),
                            )
                        }
                    } else {
                        Text(
                            cleanTitle,
                            style = if (vm.host.isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                // Single meta line: year/episode · length · Ends at HH:mm · ★ rating
                val durationMs = (info?.durationMs ?: item.durationMs)?.takeIf { it > 0L }
                val remainingMs = durationMs?.let { (it - (state.resumeMs ?: 0L)).coerceAtLeast(0L) }
                val is24Hour = rememberIs24HourFormat()
                val endsLabel = remainingMs?.let { stringResource(Res.string.client_item_ends_at, formatClockHHmm(clockNow + it, is24Hour)) }
                val ratingText = metaDetails?.rating?.let { ((it * 10).toInt() / 10.0).toString() }
                val headMeta = buildList {
                    when {
                        // B5(a): never show "Season 0, episode 0" when season and episode are both missing.
                        item.kind == ItemKind.EPISODE && item.season != null && item.episode != null ->
                            add(stringResource(Res.string.client_item_episode, item.season.toString(), item.episode.toString()))
                        item.kind == ItemKind.EPISODE && (item.season != null || item.episode != null) ->
                            episodeLabel(item.season, item.episode)?.let(::add)
                        item.year != null -> add(item.year.toString())
                    }
                    durationMs?.let { formatDurationLabel(it) }?.let(::add)
                    endsLabel?.let(::add)
                }
                if (item.kind != ItemKind.DOCUMENT || headMeta.isNotEmpty() || ratingText != null) {
                    FlowRow(
                        modifier = Modifier.heightIn(min = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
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
                if (!item.available) Text(stringResource(Res.string.client_item_drive_missing), color = MaterialTheme.colorScheme.error)
            }
            val genresLabel = metaDetails?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", ")
            val qualityChips = info?.let { com.ks.streamflix.client.qualityLabels(it) }.orEmpty()
            val prePlayTracks = vm.plugins.prePlayTrackControls
            val showInlineTracks = prePlayTracks != null && item.kind != ItemKind.DOCUMENT && hasTracks(item.kind)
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
                if (showInlineTracks && prePlayTracks != null) {
                    LaunchedEffect(item.id, vm.client?.serverKey) {
                        vm.client?.let { c -> runCatching { prePlayTracks.preload(c, item) } }
                    }
                    prePlayTracks.Content(item, Modifier) { userMoved = true }
                }
                vm.plugins.itemActions.forEachIndexed { i, action ->
                    if (action.isAvailable()) TonalActionButton(onClick = { vm.runAction(i, item) }) { Text(action.label()) }
                }
            }
            }
            // Genres, quality chips, and description stay below the buttons so late loads never shift button positions.
            if (genresLabel != null) {
                Text(genresLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (qualityChips.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    qualityChips.forEach { label -> QualityChip(label) }
                }
            }
            // Description right under action buttons when cached in hero details
            metaDetails?.plot?.let { plot ->
                Text(plot, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f), modifier = Modifier.widthIn(max = 720.dp))
            }
            CompositionLocalProvider(com.ks.streamflix.client.plugin.LocalInlinePrePlayTracks provides showInlineTracks) {
                vm.plugins.detailSections.forEach { it.Content(item) }
            }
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
            Row(
                modifier = Modifier.testTag("tmdbAttribution").padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TmdbAttributionBadge()
                Muted(stringResource(Res.string.details_attribution_tmdb))
            }
            // Spec 96 §2 offline local issue ledger: works 100% offline, even before pairing.
            vm.host.ledger?.let { ledger ->
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                com.ks.streamflix.client.ledger.LocalLedgerSection(ledger = ledger, isTv = vm.host.isTv)
            }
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
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val container = when {
        focused && isTv -> if (isDark) CinemaAccentDark else CinemaAccentLight
        selected -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.18f else 0.12f)
        else -> MaterialTheme.colorScheme.background
    }
    val content = when {
        focused && isTv -> if (isDark) Color(0xFF0A1018) else Color.White
        else -> MaterialTheme.colorScheme.onBackground
    }
    val borderColor = when {
        focused && isTv -> if (isDark) Color.White else Color(0xFF0F172A)
        focused -> MaterialTheme.colorScheme.primary
        selected -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.outline
    }
    val borderWidth = if (focused) 2.dp else 1.dp
    val scale = if (focused && isTv && !LocalReducedMotion.current) 1.04f else 1f
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = PillShape,
        border = androidx.compose.foundation.BorderStroke(borderWidth, borderColor),
    ) { Text(label) }
}


@Composable
internal fun LayoutSwitcher(current: LayoutMode, onChoose: (LayoutMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceButton(stringResource(Res.string.client_layout_grid), current == LayoutMode.Grid) { onChoose(LayoutMode.Grid) }
        ChoiceButton(stringResource(Res.string.client_layout_list), current == LayoutMode.List) { onChoose(LayoutMode.List) }
    }
}

@Composable
internal fun BackRowWithActions(vm: AppViewModel, title: String, actions: @Composable () -> Unit) {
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
internal fun BackRow(vm: AppViewModel, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { vm.back() }, modifier = Modifier.heightIn(min = 48.dp).focusRing(PillShape)) { Text("← " + stringResource(Res.string.common_back)) }
        if (title.isNotEmpty()) Heading(title)
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val scale = if (focused && isTv && !LocalReducedMotion.current) 1.06f else 1f
    val container = if (focused) {
        if (isDark) CinemaAccentDark else CinemaAccentLight
    } else {
        MaterialTheme.colorScheme.primary
    }
    val content = if (focused) {
        if (isDark) Color(0xFF0A1018) else Color.White
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val border = if (focused) {
        androidx.compose.foundation.BorderStroke(if (isTv) 3.dp else 2.dp, if (isDark) Color.White else Color(0xFF0F172A))
    } else null
    val base = if (isTv) modifier else modifier.heightIn(min = 48.dp)
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = base
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = PillShape,
        border = border,
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(text, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium)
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

internal fun subtitle(item: Item): String = when (item.kind) {
    ItemKind.MOVIE -> item.year?.toString() ?: item.container.uppercase()
    ItemKind.EPISODE -> item.series.orEmpty()
    ItemKind.PHOTO, ItemKind.SONG, ItemKind.DOCUMENT -> item.container.uppercase()
    ItemKind.VIDEO, ItemKind.MUSIC_VIDEO -> "▶ " + item.container.uppercase()
}

/** Unified localized media length label (`3 h 50 min`, `2 h`, `45 min`; Hindi equivalents). */
@Composable
internal fun formatDurationLabel(durationMs: Long): String? {
    if (durationMs <= 0L) return null
    val totalMinutes = ((durationMs + 30_000L) / 60_000L).coerceAtLeast(1L)
    val h = totalMinutes / 60L
    val m = totalMinutes % 60L
    return when {
        h > 0L && m > 0L -> stringResource(Res.string.client_duration_hm, h.toString(), m.toString())
        h > 0L -> stringResource(Res.string.client_duration_h, h.toString())
        else -> stringResource(Res.string.client_duration_m, m.toString())
    }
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
