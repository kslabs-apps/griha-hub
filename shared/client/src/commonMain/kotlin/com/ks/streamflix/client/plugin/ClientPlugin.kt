package com.ks.streamflix.client.plugin

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.ks.streamflix.client.PlayRequest
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.SongEntry
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.PlatformHost
import com.ks.streamflix.client.net.StreamflixClient

/**
 * A feature outside the apps' core (sign-in, browsing, playing). Each entry point passes the
 * plugins it includes; the core never knows which exist (specs/media-server-plan.md).
 */
interface ClientPlugin {
    val id: String
    fun install(context: ClientPluginContext)
}

/** A row on the home screen above the libraries. [refresh] is called whenever the home screen opens. */
interface HomeSection {
    /** Optional stable identifier (e.g. `"continue-watching"` for Home's spotlight card). */
    val id: String get() = ""

    suspend fun refresh(client: StreamflixClient)

    /** The items this section shows, in order (the home screen's first D-pad focus goes to the first card on screen). */
    val items: List<Item> get() = emptyList()

    /**
     * The section's rows. [focusId] is the card that should take the D-pad focus (null: none), and
     * [onFocused] is called when one of its cards gets the focus; pass both to [com.ks.streamflix.client.ui.ItemRow].
     */
    @Composable
    fun Content(open: (Item) -> Unit, focusId: Long?, onFocused: () -> Unit)
}

/** A button on an item's page, after Play. */
class ItemAction(
    val id: String,
    val label: @Composable () -> String,
    val isAvailable: () -> Boolean = { true },
    val run: suspend (client: StreamflixClient, item: Item) -> Unit,
)

/** Whether the viewer has watched an item, for the "Watched" box on its page. */
interface WatchedState {
    /** Null when the server keeps no such thing. */
    suspend fun isWatched(client: StreamflixClient, item: Item): Boolean?

    suspend fun set(client: StreamflixClient, item: Item, watched: Boolean)

    /** Refreshes cached watch state/progress for [libraryId] in one call (no-op by default). */
    suspend fun refreshLibrary(client: StreamflixClient, libraryId: Long) {}
}

/** Optional inline Audio / Subtitle pre-play dropdowns beside Play / Resume on Series & Detail screens. */
interface PrePlayTrackControls {
    /** Loads audio & subtitle options for [item] if not already loaded (reading saved [TrackMemory]). */
    suspend fun preload(client: StreamflixClient, item: Item)

    /** Renders compact inline Audio and Subtitle dropdown pickers. */
    @Composable
    fun Content(item: Item, modifier: androidx.compose.ui.Modifier, onFocusTaken: () -> Unit)
}

/** A part of an item's page under its title (details, tracks, a subtitle choice). [load] runs when the page opens. */
interface DetailSection {
    suspend fun load(client: StreamflixClient, item: Item)

    @Composable
    fun Content(item: Item)
}

/** Hears what the built-in player does. */
interface PlaybackListener {
    /** The player moved on to [item], the next episode. */
    suspend fun started(client: StreamflixClient, item: Item) {}
    suspend fun progress(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) {}
    suspend fun stopped(client: StreamflixClient, item: Item, positionMs: Long, durationMs: Long) {}
}

/**
 * A screen a plugin brings, on the app's back stack. The object lives as long as it is on the stack,
 * so what it loaded and where it was scrolled are still there on return.
 */
interface PluginPage {
    /** True for a page on the whole screen, without the app's margins. */
    val fullScreen: Boolean get() = false

    /** Called once, when the page is opened: start loading here. */
    fun onOpen(vm: AppViewModel) {}

    /** The app came back to the front with this page on screen. */
    fun onForeground(vm: AppViewModel) {}

    /** Back was pressed: true when the page used it itself (to close something it shows). */
    fun onBack(): Boolean = false

    @Composable
    fun Content(vm: AppViewModel, state: UiState)
}

/** Hears what happens to the saved servers (several servers, phase 2 train B). */
interface ServerListener {
    /** Another server is shown from now on: forget what is held in memory about the one before. */
    fun switched() {}

    /** What was handed outside the app without naming a server (before there were several) is [server]'s. */
    fun adopted(server: String) {}
}

class ClientPluginContext internal constructor(val host: PlatformHost) {
    internal val homeSections = mutableListOf<HomeSection>()
    internal val itemActions = mutableListOf<ItemAction>()
    internal var watched: WatchedState? = null
    internal var searchPage: (() -> PluginPage)? = null
    internal val playbackListeners = mutableListOf<PlaybackListener>()
    internal val resumeProviders = mutableListOf<suspend (StreamflixClient, Item) -> Long?>()
    internal val cardImages = mutableListOf<suspend (StreamflixClient, Item, Int) -> ImageBitmap?>()
    internal val cardBackdrops = mutableListOf<suspend (StreamflixClient, Item, Int) -> ImageBitmap?>()
    internal val cardLogos = mutableListOf<suspend (StreamflixClient, Item, Int) -> ImageBitmap?>()
    internal var cardProgress: ((Long) -> Float?)? = null
    internal var cardRemainingMs: ((Long) -> Long?)? = null
    internal var cardWatched: ((Long) -> Boolean)? = null
    internal var cardWatchProgress: ((Long) -> com.ks.streamflix.api.WatchProgress?)? = null
    internal var cardLibraryWatchedLoaded: ((Long) -> Boolean)? = null
    internal var itemDetailsProvider: ((Long) -> com.ks.streamflix.api.ItemDetails?)? = null
    internal var itemMediaInfoProvider: ((Long) -> com.ks.streamflix.api.MediaInfo?)? = null
    internal var itemDetailsLoader: (suspend (StreamflixClient, Item) -> com.ks.streamflix.api.ItemDetails?)? = null
    internal var itemMediaInfoLoader: (suspend (StreamflixClient, Item) -> com.ks.streamflix.api.MediaInfo?)? = null
    internal val detailSections = mutableListOf<DetailSection>()
    internal val playDecorators = mutableListOf<suspend (StreamflixClient, Item, PlayRequest) -> PlayRequest>()
    internal val settingsSections = mutableListOf<@Composable () -> Unit>()
    internal val playbackSettings = mutableListOf<@Composable () -> Unit>()
    internal val libraryPages = mutableListOf<(Library) -> PluginPage?>()
    internal val itemPages = mutableListOf<(Item, List<Item>) -> PluginPage?>()

    internal val signOutListeners = mutableListOf<(String?) -> Unit>()
    internal val serverListeners = mutableListOf<ServerListener>()
    internal val foregroundListeners = mutableListOf<() -> Unit>()
    internal val backgroundListeners = mutableListOf<() -> Unit>()
    internal val closeListeners = mutableListOf<() -> Unit>()
    internal var updatePopup: (@Composable () -> Unit)? = null

    internal val appListeners = mutableListOf<(AppViewModel) -> Unit>()
    internal val profileListeners = mutableListOf<suspend (Profile, String?) -> Unit>()
    internal val unpairListeners = mutableListOf<(String) -> Unit>()
    internal var localPlay: (suspend (Item, Long) -> PlayRequest?)? = null
    internal val seasonActions = mutableListOf<@Composable (List<Item>) -> Unit>()
    internal val albumActions = mutableListOf<@Composable (String, List<SongEntry>) -> Unit>()
    internal var offlineEntries = mutableListOf<@Composable () -> Unit>()
    internal var downloadsAvailable: (() -> Boolean)? = null
    internal var downloadsOpener: (() -> Unit)? = null
    internal var prePlayTrackControls: PrePlayTrackControls? = null

    /** The app's view model, as soon as there is one. */
    fun addAppListener(listener: (AppViewModel) -> Unit) { appListeners += listener }

    /** A viewing profile was chosen on the server, with the PIN it asked for (if any). */
    fun addProfileListener(listener: suspend (profile: Profile, pin: String?) -> Unit) { profileListeners += listener }

    /**
     * This device is no longer the server's (revoked, signed out or removed): the argument is that
     * server's ID. Unlike [addSignOutListener], not for a change of viewer.
     */
    fun addUnpairListener(listener: (serverId: String) -> Unit) { unpairListeners += listener }

    /** Next and Previous while a downloaded copy plays. */
    fun setLocalPlay(provider: suspend (item: Item, startMs: Long) -> PlayRequest?) { localPlay = provider }

    /** A button above a series' episodes, given the season shown. */
    fun addSeasonAction(content: @Composable (episodes: List<Item>) -> Unit) { seasonActions += content }

    /** A button on a song album's page. */
    fun addAlbumAction(content: @Composable (album: String, songs: List<SongEntry>) -> Unit) { albumActions += content }

    /** A way on, shown with "the server is offline" and while it is being looked for. */
    fun addOfflineEntry(content: @Composable () -> Unit) { offlineEntries += content }

    /** Exposes the Downloads destination to the wide/TV left navigation rail without coupling core to the plugin. */
    fun setDownloadsOpener(available: () -> Boolean, open: () -> Unit) {
        downloadsAvailable = available
        downloadsOpener = open
    }

    /** Exposes inline pre-play Audio / Subtitle dropdowns beside Play / Resume on Series & Detail screens. */
    fun setPrePlayTrackControls(controls: PrePlayTrackControls) { prePlayTrackControls = controls }

    fun addHomeSection(section: HomeSection) { homeSections += section }
    fun addItemAction(action: ItemAction) { itemActions += action }
    fun setWatchedState(state: WatchedState) { watched = state }
    /** The page the home screen’s Search button opens. */
    fun setSearchPage(page: () -> PluginPage) { searchPage = page }

    fun addPlaybackListener(listener: PlaybackListener) { playbackListeners += listener }

    /**
     * The app no longer uses what it did on a server (signed out, revoked, removed, another viewer,
     * or without several servers another one chosen): forget what was handed outside the app. The
     * argument is the saved server it is about, or null for everything (without several servers).
     */
    fun addSignOutListener(listener: (server: String?) -> Unit) { signOutListeners += listener }

    fun addServerListener(listener: ServerListener) { serverListeners += listener }

    /** Where to start an item (ms), for "Resume"; the first non-null answer wins. */
    fun addResumePosition(provider: suspend (StreamflixClient, Item) -> Long?) { resumeProviders += provider }

    /** The picture on an item's card, [width] pixels wide; the first non-null answer wins. */
    fun addCardImage(provider: suspend (client: StreamflixClient, item: Item, width: Int) -> ImageBitmap?) { cardImages += provider }

    /** The landscape still/backdrop on an episode card, [width] pixels wide; the first non-null answer wins. */
    fun addCardBackdrop(provider: suspend (client: StreamflixClient, item: Item, width: Int) -> ImageBitmap?) { cardBackdrops += provider }

    /** A transparent title logo for an item, [width] pixels wide; the first non-null answer wins. */
    fun addCardLogo(provider: suspend (client: StreamflixClient, item: Item, width: Int) -> ImageBitmap?) { cardLogos += provider }

    /** Cached per-item playback fraction (0f..1f) for card progress lines (no network call per card). */
    fun setCardProgressProvider(provider: (itemId: Long) -> Float?) { cardProgress = provider }

    /** Cached per-item remaining playback time in ms for card subtitles (no network call per card). */
    fun setCardRemainingMsProvider(provider: (itemId: Long) -> Long?) { cardRemainingMs = provider }

    /** Cached per-item watched flag for card checkmark badges (no network call per card). */
    fun setCardWatchedProvider(provider: (itemId: Long) -> Boolean) { cardWatched = provider }

    /** Real per-item [com.ks.streamflix.api.WatchProgress] (with `updatedAt` and `positionMs`) for R1. */
    fun setCardWatchProgressProvider(provider: (itemId: Long) -> com.ks.streamflix.api.WatchProgress?) { cardWatchProgress = provider }

    /** Reports whether a library's watch-state has arrived from the server (#13: hide counts until then). */
    fun setCardLibraryWatchedLoadedProvider(provider: (libraryId: Long) -> Boolean) { cardLibraryWatchedLoaded = provider }

    /** Cached [com.ks.streamflix.api.ItemDetails] for Film page hero metadata & description. */
    fun setItemDetailsProvider(provider: (itemId: Long) -> com.ks.streamflix.api.ItemDetails?) { itemDetailsProvider = provider }

    /** Cached [com.ks.streamflix.api.MediaInfo] for Film page meta line & chips above buttons. */
    fun setItemMediaInfoProvider(provider: (itemId: Long) -> com.ks.streamflix.api.MediaInfo?) { itemMediaInfoProvider = provider }

    /** On-demand LRU-cached loader for [com.ks.streamflix.api.ItemDetails] (e.g. TV wall selected bar). */
    fun setItemDetailsLoader(loader: suspend (client: StreamflixClient, item: Item) -> com.ks.streamflix.api.ItemDetails?) { itemDetailsLoader = loader }

    /** On-demand LRU-cached loader for [com.ks.streamflix.api.MediaInfo] (e.g. TV wall selected bar). */
    fun setItemMediaInfoLoader(loader: suspend (client: StreamflixClient, item: Item) -> com.ks.streamflix.api.MediaInfo?) { itemMediaInfoLoader = loader }

    fun addDetailSection(section: DetailSection) { detailSections += section }

    internal var showsVersion = false

    /** A Settings section names the app's version, so the screen does not name it again. */
    fun showsVersion() { showsVersion = true }

    /** A section of the Settings screen (app updates, for example). */
    fun addSettingsSection(content: @Composable () -> Unit) { settingsSections += content }

    /** Rows in Settings' Playback section (specs/settings-page.md), each a label and its drop-down. */
    fun addPlaybackSetting(content: @Composable () -> Unit) { playbackSettings += content }

    /** A page of the plugin's own for a library, instead of the core's grid; the first non-null answer wins. */
    fun addLibraryPage(provider: (Library) -> PluginPage?) { libraryPages += provider }

    /** A page of the plugin's own for an item, shown among the items listed with it; the first non-null answer wins. */
    fun addItemPage(provider: (item: Item, among: List<Item>) -> PluginPage?) { itemPages += provider }

    /** Changes what the built-in player is asked to play (for example adds the chosen subtitles). */
    fun addPlayDecorator(decorator: suspend (StreamflixClient, Item, PlayRequest) -> PlayRequest) { playDecorators += decorator }

    /** Invoked when the app comes back to the foreground (`SF-099`). */
    fun addForegroundListener(listener: () -> Unit) { foregroundListeners += listener }

    /** Invoked when the app moves to the background. */
    fun addBackgroundListener(listener: () -> Unit) { backgroundListeners += listener }

    /** Root overlay for the shared updater pop-up. */
    fun setUpdatePopup(content: @Composable () -> Unit) { updatePopup = content }

    /** Invoked when the owning [AppViewModel] is cleared (`SF-099`). */
    fun addCloseListener(listener: () -> Unit) { closeListeners += listener }
}

/** What the installed plugins added, for the core's screens. */
class InstalledPlugins(
    val homeSections: List<HomeSection>,
    val itemActions: List<ItemAction>,
    val watched: WatchedState?,
    val playbackListeners: List<PlaybackListener>,
    val resumeProviders: List<suspend (StreamflixClient, Item) -> Long?>,
    val cardImages: List<suspend (StreamflixClient, Item, Int) -> ImageBitmap?> = emptyList(),
    val detailSections: List<DetailSection> = emptyList(),
    val playDecorators: List<suspend (StreamflixClient, Item, PlayRequest) -> PlayRequest> = emptyList(),
    val settingsSections: List<@Composable () -> Unit> = emptyList(),
    val libraryPages: List<(Library) -> PluginPage?> = emptyList(),
    val itemPages: List<(Item, List<Item>) -> PluginPage?> = emptyList(),
    val signOutListeners: List<(String?) -> Unit> = emptyList(),
    val serverListeners: List<ServerListener> = emptyList(),
    val searchPage: (() -> PluginPage)? = null,
    val showsVersion: Boolean = false,
    val cardBackdrops: List<suspend (StreamflixClient, Item, Int) -> ImageBitmap?> = emptyList(),
    val cardProgress: ((Long) -> Float?)? = null,
    val cardWatched: ((Long) -> Boolean)? = null,
    val cardWatchProgress: ((Long) -> com.ks.streamflix.api.WatchProgress?)? = null,
    val cardLibraryWatchedLoaded: ((Long) -> Boolean)? = null,
    val cardRemainingMs: ((Long) -> Long?)? = null,
    val itemDetailsProvider: ((Long) -> com.ks.streamflix.api.ItemDetails?)? = null,
    val itemMediaInfoProvider: ((Long) -> com.ks.streamflix.api.MediaInfo?)? = null,
    val playbackSettings: List<@Composable () -> Unit> = emptyList(),
    val foregroundListeners: List<() -> Unit> = emptyList(),
    val backgroundListeners: List<() -> Unit> = emptyList(),
    val closeListeners: List<() -> Unit> = emptyList(),
    val updatePopup: (@Composable () -> Unit)? = null,
    val appListeners: List<(AppViewModel) -> Unit> = emptyList(),
    val profileListeners: List<suspend (Profile, String?) -> Unit> = emptyList(),
    val unpairListeners: List<(String) -> Unit> = emptyList(),
    val localPlay: (suspend (Item, Long) -> PlayRequest?)? = null,
    val seasonActions: List<@Composable (List<Item>) -> Unit> = emptyList(),
    val albumActions: List<@Composable (String, List<SongEntry>) -> Unit> = emptyList(),
    val offlineEntries: List<@Composable () -> Unit> = emptyList(),
    val cardLogos: List<suspend (StreamflixClient, Item, Int) -> ImageBitmap?> = emptyList(),
    val itemDetailsLoader: (suspend (StreamflixClient, Item) -> com.ks.streamflix.api.ItemDetails?)? = null,
    val itemMediaInfoLoader: (suspend (StreamflixClient, Item) -> com.ks.streamflix.api.MediaInfo?)? = null,
    val downloadsAvailable: (() -> Boolean)? = null,
    val downloadsOpener: (() -> Unit)? = null,
    val prePlayTrackControls: PrePlayTrackControls? = null,
) {
    companion object {
        fun install(plugins: List<ClientPlugin>, host: PlatformHost): InstalledPlugins {
            val ids = plugins.map { it.id }
            require(ids.size == ids.toSet().size) { "Two plugins have the same id: $ids" }
            val context = ClientPluginContext(host)
            plugins.forEach { it.install(context) }
            return InstalledPlugins(
                context.homeSections, context.itemActions, context.watched, context.playbackListeners, context.resumeProviders,
                context.cardImages, context.detailSections, context.playDecorators, context.settingsSections,
                context.libraryPages, context.itemPages, context.signOutListeners, context.serverListeners,
                context.searchPage, context.showsVersion, context.cardBackdrops, context.cardProgress, context.cardWatched, context.cardWatchProgress, context.cardLibraryWatchedLoaded, context.cardRemainingMs, context.itemDetailsProvider, context.itemMediaInfoProvider, context.playbackSettings,
                context.foregroundListeners, context.backgroundListeners, context.closeListeners, context.updatePopup,
                context.appListeners, context.profileListeners, context.unpairListeners, context.localPlay,
                context.seasonActions, context.albumActions, context.offlineEntries,
                context.cardLogos, context.itemDetailsLoader, context.itemMediaInfoLoader,
                context.downloadsAvailable, context.downloadsOpener, context.prePlayTrackControls,
            )
        }
    }
}
