package com.ks.streamflix.plugins.tmdb

import com.ks.streamflix.server.plugin.StoredSetting
import com.ks.streamflix.server.plugin.StoredData
import com.ks.streamflix.secrets.ProtectedSecrets
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.TmdbApi
import com.ks.streamflix.api.TmdbSettings
import com.ks.streamflix.api.TmdbSettingsUpdate
import com.ks.streamflix.server.details.CachedItemMeta
import com.ks.streamflix.server.details.CertificationLookup
import com.ks.streamflix.server.details.MetadataProvider
import com.ks.streamflix.server.details.PartialDetails
import com.ks.streamflix.server.details.normalizePlotLine
import org.slf4j.LoggerFactory
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.domain.NameParser
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.lang.Language
import com.ks.streamflix.server.lang.Strings
import com.ks.streamflix.server.plugin.LANG_COOKIE
import com.ks.streamflix.server.plugin.ClearableData
import com.ks.streamflix.server.plugin.Clearing
import com.ks.streamflix.server.plugin.DashboardNotice
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.host
import io.ktor.server.request.receive
import com.ks.streamflix.server.http.postedForm
import com.ks.streamflix.server.http.withCsrf
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import com.ks.streamflix.secrets.PlainCopy
import com.ks.streamflix.secrets.SecretUnavailableException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Duration
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Plugin `tmdb`: details and posters from The Movie Database, with the owner's own free API key.
 * Off until the owner turns it on; then only titles and years are sent to TMDB, nothing about the
 * owner. Local files (`local-metadata`) win over it. Clients show TMDB's attribution notice.
 * A series' audio languages, read on this computer, and the year its folder names choose between
 * series of one name ([pickShow]). The owner can say which title a film or series is: a TMDB id in
 * a folder or file name (`Name [tmdbid-12345]`), or the "Fix match" page, which wins over it.
 */
class TmdbPlugin(
    private val apiBase: String = DEFAULT_API_BASE,
    private val imageBase: String = "https://image.tmdb.org/t/p",
    private val fallbackApiBase: String? = if (apiBase == DEFAULT_API_BASE) FALLBACK_API_BASE else null,
    private val builtInApiKey: String? = loadBuiltInKey(),
    private val fileDurationMs: suspend (Path) -> Long? = ffmpegDurationMs(Ffmpeg.locate()),
    private val audioLanguages: suspend (Path) -> List<String> = ffmpegLanguages(Ffmpeg.locate()),
) : ServerPlugin {
    override val id = "tmdb"

    @Serializable
    private data class Settings(
        val enabled: Boolean = false,
        val apiKey: String? = null,
        val language: String = "en-US",
        val userDisabled: Boolean = false,
    )

    private fun isActive(s: Settings): Boolean = when {
        s.apiKey != null -> s.enabled
        !builtInApiKey.isNullOrBlank() -> !s.userDisabled
        else -> false
    }

    private fun effectiveKey(s: Settings): String? =
        if (!isActive(s)) null else (s.apiKey ?: builtInApiKey?.takeIf { it.isNotBlank() })

    @Serializable
    private data class Found(
        val details: PartialDetails? = null,
        val poster: String? = null,
        val backdrop: String? = null,
        val logo: String? = null,
        val unsure: Boolean = false,
        val shortLived: Boolean = false,
        val matcherVersion: Int = 0,
    ) {
        val isEmpty: Boolean get() = details == null && poster == null && backdrop == null && logo == null
    }

    @Serializable
    private data class SeasonEpisode(
        val episodeNumber: Int,
        val name: String? = null,
        val overview: String? = null,
        val stillPath: String? = null,
        val voteAverage: Double? = null,
    )

    @Serializable
    private data class CachedSeason(val episodes: List<SeasonEpisode> = emptyList())

    private data class FetchOutcome(val found: Found, val cacheable: Boolean = true)

    private class RateLimitedException(val backoffMs: Long) : java.io.IOException("TMDB HTTP 429 (retry after ${backoffMs}ms)")

    /** The titles the owner chose on the "Fix match" page: [Title.key] to TMDB id. */
    @Serializable
    private data class Matches(val ids: Map<String, Long> = emptyMap())

    private val KEEP_MILLIS = 180L * 24 * 60 * 60 * 1000
    private val MISS_KEEP_MILLIS = 24L * 60 * 60 * 1000

    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<FetchOutcome?>>()
    private val inFlightShows = ConcurrentHashMap<String, CompletableDeferred<Pair<JsonObject?, Boolean>>>()
    private val inFlightSeasons = ConcurrentHashMap<String, CompletableDeferred<Pair<CachedSeason?, Boolean>>>()
    private val inFlightSeries = ConcurrentHashMap<String, CompletableDeferred<Pair<JsonObject?, Boolean>>>()
    private val fetchSlots = Semaphore(3)
    private val matchesLock = Mutex()
    private val foregroundWaiting = AtomicInteger(0)
    private val backoffUntilMs = AtomicLong(0L)
    private val rateLimitFailures = AtomicInteger(0)
    private val genreCache = ConcurrentHashMap<Pair<String, String>, Map<Int, String>>()
    private val showCache = ConcurrentHashMap<String, JsonObject>()
    private val seasonCache = object : java.util.LinkedHashMap<String, CachedSeason>(200, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSeason>?): Boolean = size > 200
    }
    private val resolvedShowIds = ConcurrentHashMap<String, Long>()
    private val unsureSeriesUntil = ConcurrentHashMap<String, Long>()
    private val missingSeasonUntil = ConcurrentHashMap<String, Long>()
    private val seasonMissingRefetchAt = ConcurrentHashMap<String, Long>()
    private val seasonRefreshLock = Any()
    private val titleCache = ConcurrentHashMap<String, String>()
    private val metaCache = ConcurrentHashMap<String, CachedItemMeta>()
    private val emptyMeta = CachedItemMeta()
    private val unsureTitles = ConcurrentHashMap<String, Boolean>()
    @Volatile private var lastSettings: Settings? = null
    @Volatile private var lastMatches: Matches? = null

    private fun settingsIn(file: Path) = runCatching { ApiV1.json.decodeFromString<Settings>(file.readText()) }.getOrNull()

    private fun write(file: Path, s: Settings) {
        file.writeText(ApiV1.json.encodeToString(s))
        runCatching { Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
    }

    /** The API key is also kept in the system's secure store (specs/secure-storage.md). */
    private fun apiKey(dir: Path, secrets: ProtectedSecrets?): ProtectedSecrets.Secret? {
        val settingsFile = dir.resolve("settings.json")
        return secrets?.secret("the TMDB key", dir.resolve("api-key.sealed"), object : PlainCopy {
            override fun read() = settingsIn(settingsFile)?.apiKey?.toByteArray()
            override fun write(value: ByteArray?) = write(settingsFile, (settingsIn(settingsFile) ?: Settings()).copy(apiKey = value?.decodeToString()))
        })
    }

    // The key is only in an encrypted backup; that one fails rather than leave a stored key out.
    override fun storedData(dir: Path, secrets: ProtectedSecrets?) = StoredData(
        settings = listOf(
            StoredSetting("settings.json") { all ->
                settingsIn(dir.resolve("settings.json"))?.let { found ->
                    val key = if (!all) null else apiKey(dir, secrets)?.read()?.decodeToString() ?: settingsIn(dir.resolve("settings.json"))?.apiKey
                    ApiV1.json.encodeToString(found.copy(apiKey = key)).toByteArray()
                }
            },
            StoredSetting(MATCHES) { dir.resolve(MATCHES).takeIf { it.isRegularFile() }?.let(Files::readAllBytes) },
        ),
        replaced = listOf("api-key.sealed", "cache"),
    )

    override fun install(context: PluginContext) {
        val dir = context.dataDir
        Files.createDirectories(dir.resolve("cache"))
        val settingsFile = dir.resolve("settings.json")
        fun file() = settingsIn(settingsFile) ?: Settings()
        fun write(s: Settings) = write(settingsFile, s)
        val key = apiKey(dir, context.core.secrets)
        val core = context.core
        val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val libraryQueue = Channel<Long>(Channel.UNLIMITED)
        val queuedLibraries = ConcurrentHashMap.newKeySet<Long>()

        fun enqueueLibrary(libraryId: Long) {
            if (queuedLibraries.add(libraryId)) {
                libraryQueue.trySend(libraryId)
            }
        }

        fun load(): Settings {
            val loaded = if (key == null) {
                file()
            } else {
                // Unavailable: no key for this run, and the stored one is left alone.
                val found = try {
                    key.read()?.decodeToString()
                } catch (_: SecretUnavailableException) {
                    null
                }
                file().copy(apiKey = found)
            }
            lastSettings = loaded
            return loaded
        }

        fun enqueueAllMediaLibraries() {
            val s = load()
            if (effectiveKey(s) == null) return
            prefetchScope.launch {
                runCatching {
                    core.libraries.libraries()
                        .filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }
                        .forEach { enqueueLibrary(it.id) }
                }
            }
        }

        fun save(s: Settings) {
            write(s)
            val loaded = load()
            clearEmptyCache(dir)
            unsureTitles.clear()
            resolvedShowIds.clear()
            unsureSeriesUntil.clear()
            missingSeasonUntil.clear()
            seasonMissingRefetchAt.clear()
            titleCache.entries.removeIf { it.value.isEmpty() }
            metaCache.entries.removeIf { it.value === emptyMeta }
            if (effectiveKey(loaded) != null) {
                enqueueAllMediaLibraries()
            }
        }

        // Moved into the store at the start, not at the first look-up.
        load()
        lastMatches = matches(dir)

        suspend fun prefetchOne(item: Item, file: Path, title: Title, cacheKey: String): Boolean {
            val cacheFile = dir.resolve("cache/${sha(cacheKey)}.json")
            val cachedFound = cached(cacheFile)
            val found = if (cachedFound != null) {
                rememberFound(title.key, cacheKey, cachedFound)
                cachedFound
            } else {
                waitWhileBusy(core)
                val outcome = lookupOutcome(item, file, lastSettings ?: load(), dir, core, foreground = false)
                if (outcome == null || !outcome.cacheable) return false
                outcome.found
            }
            found.poster?.let { p ->
                waitWhileBusy(core)
                download(p, "w780", dir)
            }
            found.backdrop?.let { p ->
                waitWhileBusy(core)
                download(p, "w1280", dir)
            }
            found.logo?.let { p ->
                waitWhileBusy(core)
                download(p, "w500", dir)
            }
            return true
        }

        // Single polite background prefetch worker: yields to foreground lookups, streaming, and HTTP 429 backoff.
        prefetchScope.launch {
            for (libraryId in libraryQueue) {
                queuedLibraries.remove(libraryId)
                val settings = lastSettings ?: load()
                if (effectiveKey(settings) == null) continue
                val items = runCatching { core.libraries.items(libraryId) }.getOrNull() ?: continue
                val seen = HashSet<String>()
                val retryLater = mutableListOf<Triple<Item, Path, Triple<Title, String, Unit>>>()
                for (item in items) {
                    if (!coroutineContext.isActive) break
                    if (!item.available || (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE)) continue
                    val file = runCatching { core.libraries.fileOf(item.id) }.getOrNull() ?: continue
                    val segments = file.map { it.toString() }
                    val title = Title.of(item, segments) ?: continue
                    val activeSettings = lastSettings ?: load()
                    if (effectiveKey(activeSettings) == null) break
                    val id = (lastMatches ?: matches(dir)).ids[title.key] ?: NameParser.tmdbId(segments)
                    val cacheKey = cacheQuery(item, title, activeSettings, id) ?: continue
                    if (!seen.add(cacheKey)) continue
                    if (!prefetchOne(item, file, title, cacheKey)) {
                        retryLater += Triple(item, file, Triple(title, cacheKey, Unit))
                    }
                }
                for ((item, file, meta) in retryLater) {
                    if (!coroutineContext.isActive) break
                    val activeSettings = lastSettings ?: load()
                    if (effectiveKey(activeSettings) == null) break
                    prefetchOne(item, file, meta.first, meta.second)
                }
            }
        }

        core.libraries.onScanned { library, _ ->
            if (library.kind == LibraryKind.MOVIES || library.kind == LibraryKind.SHOWS) {
                enqueueLibrary(library.id)
            }
        }

        context.onStarted {
            enqueueAllMediaLibraries()
        }

        context.onStopped {
            prefetchScope.cancel()
            libraryQueue.close()
        }

        context.addMetadataProvider(object : MetadataProvider {
            override val id = "tmdb"
            override val priority = 10
            override suspend fun details(item: Item, file: Path): PartialDetails? {
                val settings = load()
                if (effectiveKey(settings) == null) return null
                val segments = file.map { it.toString() }
                if (Title.of(item, segments) == null) return null
                // issue: SF-119 — throw when active TMDB fetch fails with no cached or partial details.
                val outcome = lookupOutcome(item, file, settings, dir, core, foreground = true)
                    ?: throw java.io.IOException("TMDB lookup failed for item=${item.id}")
                return outcome.found.details
            }

            override suspend fun certification(item: Item, file: Path): CertificationLookup {
                val settings = load()
                if (effectiveKey(settings) == null) return CertificationLookup(null, complete = true)
                val segments = file.map { it.toString() }
                if (Title.of(item, segments) == null) return CertificationLookup(null, complete = true)
                // issue: SF-119 — treat uncacheable partial lookups lacking certification as incomplete so users fail closed.
                val outcome = lookupOutcome(item, file, settings, dir, core, foreground = true)
                    ?: return CertificationLookup(null, complete = false)
                val cert = outcome.found.details?.certification
                if (!outcome.cacheable && cert.isNullOrBlank()) {
                    return CertificationLookup(null, complete = false)
                }
                return CertificationLookup(cert, complete = true)
            }
            override suspend fun image(item: Item, file: Path, kind: ImageKind): Path? {
                val found = lookup(item, file, load(), dir, core, foreground = true) ?: return null
                val (path, size) = when (kind) {
                    ImageKind.POSTER -> found.poster to "w780"
                    ImageKind.BACKDROP -> found.backdrop to "w1280"
                    ImageKind.LOGO -> found.logo to "w500"
                }
                return path?.let { download(it, size, dir) }
            }

            override fun cachedTitle(item: Item, file: Path): String? {
                if (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE) return null
                val settings = lastSettings ?: return null
                if (effectiveKey(settings) == null) return null
                val segments = file.map { it.toString() }
                val title = Title.of(item, segments) ?: return null
                val id = (lastMatches ?: Matches()).ids[title.key] ?: NameParser.tmdbId(segments)
                val cacheKey = cacheQuery(item, title, settings, id) ?: return null
                titleCache[cacheKey]?.let { return it.ifEmpty { null } }
                val found = cached(dir.resolve("cache/${sha(cacheKey)}.json")) ?: return null
                rememberFound(title.key, cacheKey, found)
                return found.details?.title?.takeIf { it.isNotBlank() }
            }

            override fun cachedMeta(item: Item, file: Path): CachedItemMeta? {
                if (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE) return null
                val settings = lastSettings ?: return null
                if (effectiveKey(settings) == null) return null
                val segments = file.map { it.toString() }
                val title = Title.of(item, segments) ?: return null
                val id = (lastMatches ?: Matches()).ids[title.key] ?: NameParser.tmdbId(segments)
                val cacheKey = cacheQuery(item, title, settings, id) ?: return null
                metaCache[cacheKey]?.let { return it.takeUnless { m -> m === emptyMeta } }
                val found = cached(dir.resolve("cache/${sha(cacheKey)}.json")) ?: return null
                rememberFound(title.key, cacheKey, found)
                return cachedMetaOf(found.details)
            }
        })

        context.addClearableData(
            ClearableData(counts = { what -> if (what == Clearing.SERVER) mapOf("backup.count.tmdbKey" to if (load().apiKey == null) 0 else 1) else emptyMap() }),
        )

        context.addAdminPage("tmdb.page.title", "/plugins/tmdb")
        val strings = context.strings
        context.addDashboardNotice { lang ->
            val current = lastSettings ?: load()
            if (current.apiKey == null && builtInApiKey.isNullOrBlank()) {
                DashboardNotice(
                    text = strings.get(lang, "tmdb.notice.noKey"),
                    actionLabel = strings.get(lang, "tmdb.notice.settings"),
                    actionPath = "/plugins/tmdb",
                )
            } else {
                null
            }
        }
        context.routes {
            authenticate(SESSION_AUTH) {
                get(TmdbApi.SETTINGS) {
                    call.requireOwner()
                    val s = load()
                    call.respond(TmdbSettings(isActive(s), s.apiKey != null, s.language))
                }
                put(TmdbApi.SETTINGS) {
                    call.requireOwner()
                    val u = call.receive<TmdbSettingsUpdate>()
                    val old = load()
                    val newKey = u.apiKey?.trim()?.ifEmpty { null } ?: old.apiKey
                    val userDisabled = if (newKey == null && !builtInApiKey.isNullOrBlank()) !u.enabled else false
                    save(old.copy(enabled = u.enabled, apiKey = newKey, language = u.language ?: old.language, userDisabled = userDisabled))
                    val s = load()
                    call.respond(TmdbSettings(isActive(s), s.apiKey != null, s.language))
                }
            }
            authenticate(SESSION_AUTH, optional = true) {
                get("/plugins/tmdb") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@get call.respondRedirect("/login")
                    if (!user.owner) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                    val s = load()
                    val list = titles(core)
                    val coverage = posterCoverage(core, list, s, matches(dir), dir)
                    val withCount = coverage.count { it.value }
                    call.page(strings, s, withCount, coverage.size - withCount, saved = call.request.queryParameters["saved"] != null)
                }
                post("/plugins/tmdb") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    // The CSRF token and a same-origin Origin (specs/plan-phase1-security.md).
                    val form = call.postedForm() ?: return@post
                    val old = load()
                    val enteredKey = form["key"]?.trim()?.ifEmpty { null }
                    val newKey = enteredKey ?: old.apiKey
                    val enabled = if (old.apiKey == null && enteredKey != null) true else form["enabled"] == "on"
                    val userDisabled = if (newKey == null && !builtInApiKey.isNullOrBlank()) !enabled else false
                    save(old.copy(enabled = enabled, apiKey = newKey, language = form["language"]?.trim()?.ifEmpty { null } ?: old.language, userDisabled = userDisabled))
                    call.respondRedirect("/plugins/tmdb?saved")
                }
                // "Fix match": the films and series, then TMDB's answers for one of them.
                get(MATCHES_PAGE) {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@get call.respondRedirect("/login")
                    if (!user.owner) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                    val list = titles(core)
                    val currentMatches = matches(dir)
                    val settings = lastSettings ?: load()
                    val unsureKeys = unsureKeysFor(list, settings, currentMatches, dir)
                    val coverage = posterCoverage(core, list, settings, currentMatches, dir)
                    call.matchesPage(strings, list, currentMatches, unsureKeys, coverage, saved = call.request.queryParameters["saved"] != null)
                }
                post(RETRY_PAGE) {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    val form = call.postedForm() ?: return@post
                    val title = Title.of(form["kind"], form["title"], form["year"])
                        ?: return@post call.respondText("", status = HttpStatusCode.BadRequest)
                    val settings = lastSettings ?: load()
                    val currentMatches = lastMatches ?: matches(dir)
                    clearTitleCache(core, title, settings, currentMatches, dir)
                    enqueueAllMediaLibraries()
                    call.respondRedirect("$MATCHES_PAGE?saved")
                }
                get(MATCH_PAGE) {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@get call.respondRedirect("/login")
                    if (!user.owner) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                    val asked = call.request.queryParameters
                    val title = Title.of(asked["kind"], asked["title"], asked["year"]) ?: return@get call.respondRedirect(MATCHES_PAGE)
                    val query = asked["q"]?.trim()?.ifEmpty { null } ?: title.name
                    val queryYear = if (asked["q"] == null) title.year else asked["qyear"]?.trim()?.toIntOrNull()
                    val settings = load()
                    val key = effectiveKey(settings)
                    val results = key?.let {
                        withContext(Dispatchers.IO) { runCatching { search(title.kind, query, queryYear, it, settings.language) }.getOrNull() }
                    }
                    call.matchPage(strings, title, query, queryYear, key != null, results, matches(dir).ids[title.key])
                }
                post(MATCH_PAGE) {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    val form = call.postedForm() ?: return@post
                    val title = Title.of(form["kind"], form["title"], form["year"])
                        ?: return@post call.respondText("", status = HttpStatusCode.BadRequest)
                    // No id: back to the automatic choice.
                    val id = form["id"]?.toLongOrNull()?.takeIf { it > 0 }
                    matchesLock.withLock {
                        val ids = matches(dir).ids
                        val changed = Matches(if (id == null) ids - title.key else ids + (title.key to id))
                        dir.resolve(MATCHES).writeText(ApiV1.json.encodeToString(changed))
                        lastMatches = changed
                    }
                    unsureTitles.remove(title.key)
                    resolvedShowIds.keys.removeIf { it.startsWith("${title.key}|") }
                    unsureSeriesUntil.keys.removeIf { it.startsWith("${title.key}|") }
                    missingSeasonUntil.clear()
                    seasonMissingRefetchAt.clear()
                    titleCache.clear()
                    metaCache.clear()
                    enqueueAllMediaLibraries()
                    call.respondRedirect("$MATCHES_PAGE?saved")
                }
            }
        }
    }

    private fun ApplicationCall.requireOwner() {
        // The owner on the server computer only, never through a paired device.
        if (principal<SessionPrincipal>()?.admin != true) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
    }

    // ---- Looking things up -------------------------------------------------------------------------

    private fun cacheQuery(item: Item, title: Title, settings: Settings, id: Long?): String? =
        when (item.kind) {
            // "4" / "8": answers cached before localized genres, logos in the same request, and null episode titles are looked up again.
            ItemKind.MOVIE -> "movie4|${item.title}|${item.year}"
            ItemKind.EPISODE -> "episode8|${title.name}|${title.year}|${item.season}|${item.episode}"
            ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> return null
        } + "|${settings.language}" + (id?.let { "|id=$it" } ?: "")

    private fun cachedMetaOf(details: PartialDetails?): CachedItemMeta? {
        if (details == null) return null
        val title = details.title?.takeIf { it.isNotBlank() }
        val rating = details.rating?.takeIf { it > 0.0 && it.isFinite() }
        val genres = details.genres.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
        val plotLine = normalizePlotLine(details.plot, 120)
        if (title == null && rating == null && genres.isEmpty() && plotLine == null) return null
        return CachedItemMeta(title = title, rating = rating, genres = genres, plotLine = plotLine)
    }

    private fun rememberFound(titleKey: String, cacheKey: String, found: Found, cacheable: Boolean = true) {
        unsureTitles[titleKey] = found.unsure
        val name = found.details?.title?.takeIf { it.isNotBlank() }
        if (name != null) {
            titleCache[cacheKey] = name
        } else if (cacheable) {
            titleCache[cacheKey] = ""
        }
        val meta = cachedMetaOf(found.details)
        if (meta != null) {
            metaCache[cacheKey] = meta
        } else if (cacheable) {
            metaCache[cacheKey] = emptyMeta
        }
    }

    private suspend fun waitWhileBusy(core: Core) {
        while (true) {
            val waitBackoff = backoffUntilMs.get() - System.currentTimeMillis()
            if (waitBackoff > 0L) {
                delay(minOf(waitBackoff, 500L))
                continue
            }
            if (foregroundWaiting.get() > 0 || core.streaming.activeWithin(15_000)) {
                delay(200L)
                continue
            }
            return
        }
    }

    /** What TMDB says about [item], from the cache or from TMDB (per-key deduplication, up to 3 concurrent requests). */
    private suspend fun lookup(item: Item, file: Path, settings: Settings, dir: Path, core: Core, foreground: Boolean): Found? =
        lookupOutcome(item, file, settings, dir, core, foreground)?.found

    private suspend fun lookupOutcome(item: Item, file: Path, settings: Settings, dir: Path, core: Core, foreground: Boolean): FetchOutcome? {
        val key = effectiveKey(settings) ?: return null
        // Only films and series are looked up: photos' names are the owner's own, and songs have no online lookups (SP7).
        val segments = file.map { it.toString() }
        val title = Title.of(item, segments) ?: return null
        // The owner's choice on the "Fix match" page, else the id in a folder or file name.
        val id = (lastMatches ?: matches(dir)).ids[title.key] ?: NameParser.tmdbId(segments)
        val cacheKey = cacheQuery(item, title, settings, id) ?: return null
        val cache = dir.resolve("cache/${sha(cacheKey)}.json")
        cached(cache)?.let {
            rememberFound(title.key, cacheKey, it)
            return FetchOutcome(it, cacheable = true)
        }
        if (foreground) foregroundWaiting.incrementAndGet()
        try {
            while (true) {
                val existing = inFlight[cacheKey]
                if (existing != null) return existing.await()
                val mine = CompletableDeferred<FetchOutcome?>()
                if (inFlight.putIfAbsent(cacheKey, mine) != null) continue
                try {
                    cached(cache)?.let {
                        rememberFound(title.key, cacheKey, it)
                        val hit = FetchOutcome(it, cacheable = true)
                        mine.complete(hit)
                        return hit
                    }
                    val outcome = fetchSlots.withPermit {
                        runCatching { fetch(item, file, title, id, key, settings.language, dir, core) }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (logger.isWarnEnabled) logger.warn(formatFetchFailureWarning(item, it))
                            }
                            .getOrNull()
                    }
                    if (outcome == null) {
                        mine.complete(null)
                        return null
                    }
                    if (outcome.cacheable) {
                        runCatching { cache.writeText(ApiV1.json.encodeToString(outcome.found.copy(matcherVersion = MATCHER_VERSION))) }
                    }
                    rememberFound(title.key, cacheKey, outcome.found, outcome.cacheable)
                    mine.complete(outcome)
                    return outcome
                } catch (t: Throwable) {
                    if (!mine.isCompleted) mine.complete(null)
                    if (t is CancellationException) throw t
                    return null
                } finally {
                    if (!mine.isCompleted) mine.complete(null)
                    inFlight.remove(cacheKey, mine)
                }
            }
        } finally {
            if (foreground) foregroundWaiting.decrementAndGet()
        }
    }

    private fun cached(file: Path): Found? {
        if (!file.isRegularFile()) return null
        val found = runCatching { ApiV1.json.decodeFromString<Found>(file.readText()) }.getOrNull() ?: return null
        if ((found.unsure || found.isEmpty || found.poster == null) && found.matcherVersion < MATCHER_VERSION) return null
        return if (fresh(file, if (found.isEmpty || found.shortLived) MISS_KEEP_MILLIS else KEEP_MILLIS)) found else null
    }

    private suspend fun clearTitleCache(core: Core, target: Title, settings: Settings, currentMatches: Matches, dir: Path) {
        unsureTitles.remove(target.key)
        resolvedShowIds.keys.removeIf { it.startsWith("${target.key}|") }
        unsureSeriesUntil.keys.removeIf { it.startsWith("${target.key}|") }
        missingSeasonUntil.clear()
        seasonMissingRefetchAt.clear()
        core.libraries.libraries()
            .filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }
            .forEach { library ->
                core.libraries.items(library.id).forEach items@{ item ->
                    val file = core.libraries.fileOf(item.id) ?: return@items
                    val segments = file.map { it.toString() }
                    val itemTitle = Title.of(item, segments) ?: return@items
                    if (itemTitle.key != target.key) return@items
                    val id = currentMatches.ids[itemTitle.key] ?: NameParser.tmdbId(segments)
                    val cacheKey = cacheQuery(item, itemTitle, settings, id) ?: return@items
                    titleCache.remove(cacheKey)
                    metaCache.remove(cacheKey)
                    val cacheFile = dir.resolve("cache/${sha(cacheKey)}.json")
                    if (cacheFile.isRegularFile()) {
                        val found = runCatching { ApiV1.json.decodeFromString<Found>(cacheFile.readText()) }.getOrNull()
                        if (found == null || found.isEmpty || found.unsure || found.poster == null) {
                            runCatching { Files.deleteIfExists(cacheFile) }
                        }
                    }
                }
            }
    }

    private fun hasLocalPoster(item: Item, file: Path, roots: List<Path>): Boolean {
        val dir = file.parent ?: return false
        val stem = file.fileName.toString().substringBeforeLast('.')
        val exts = listOf("jpg", "jpeg", "png", "webp")
        fun anyImage(folder: Path, names: List<String>): Boolean =
            names.any { n -> exts.any { e -> Files.isRegularFile(folder.resolve("$n.$e")) } }
        val ownFolders = generateSequence(dir) { it.parent }.takeWhile { f -> roots.none { f == it } && f.parent != null }.take(3).toList()
        return if (item.kind == ItemKind.EPISODE) {
            anyImage(dir, listOf("$stem-poster")) || ownFolders.any { anyImage(it, listOf("poster", "folder", "cover")) }
        } else {
            anyImage(dir, listOf("$stem-poster", stem, "$stem-thumb", "poster", "folder", "cover")) ||
                ownFolders.any { anyImage(it, listOf("poster", "folder", "cover")) }
        }
    }

    /** Cache-only poster coverage per title key (zero network requests). */
    private suspend fun posterCoverage(
        core: Core,
        titles: List<Pair<Title, Long?>>,
        settings: Settings,
        currentMatches: Matches,
        dir: Path,
    ): Map<String, Boolean> {
        val result = titles.associate { it.first.key to false }.toMutableMap()
        val libs = core.libraries.libraries().filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }
        for (library in libs) {
            val roots = library.folders.mapNotNull { runCatching { Path.of(it) }.getOrNull() }
            for (item in core.libraries.items(library.id)) {
                val file = core.libraries.fileOf(item.id) ?: continue
                val segments = file.map { it.toString() }
                val title = Title.of(item, segments) ?: continue
                if (result[title.key] == true) continue
                if (hasLocalPoster(item, file, roots)) {
                    result[title.key] = true
                    continue
                }
                val id = currentMatches.ids[title.key] ?: NameParser.tmdbId(segments)
                val cacheKey = cacheQuery(item, title, settings, id) ?: continue
                val found = cached(dir.resolve("cache/${sha(cacheKey)}.json"))
                if (found?.poster != null) {
                    result[title.key] = true
                }
            }
        }
        return result
    }

    private fun clearEmptyCache(dir: Path) {
        val cacheDir = dir.resolve("cache")
        if (!Files.isDirectory(cacheDir)) return
        runCatching {
            Files.list(cacheDir).use { files ->
                files.filter {
                    val name = it.fileName.toString()
                    it.isRegularFile() && name.endsWith(".json") && !name.startsWith("tv-") && !name.startsWith("genres-")
                }.forEach { file ->
                    val found = runCatching { ApiV1.json.decodeFromString<Found>(file.readText()) }.getOrNull()
                    if (found == null || found.isEmpty) runCatching { Files.deleteIfExists(file) }
                }
            }
        }
    }

    private suspend fun fetch(item: Item, file: Path, title: Title, id: Long?, key: String, language: String, dir: Path, core: Core): FetchOutcome = withContext(Dispatchers.IO) {
        if (id == null && isTechnicalClipName(title.name, title.year)) {
            return@withContext FetchOutcome(Found(unsure = true))
        }
        val lang = twoLetters(language)
        val imgLangs = listOfNotNull(lang, "en", "null").distinct().joinToString(",")
        when (item.kind) {
            ItemKind.MOVIE -> {
                var cacheable = true
                var fetchedDetail: JsonObject? = null
                val hit = if (id != null) {
                    get("/movie/$id?language=$language&append_to_response=images,release_dates&include_image_language=$imgLangs", key)
                } else {
                    val spoken = audioLanguages(file)
                    val initial = search(MOVIE, title.name, title.year, key, language)
                    val hasExactSameYear = title.year != null && initial.any { it.isMovieCalled(title.name) && it.releaseYear() == title.year }
                    val combined = if (title.year != null && !hasExactSameYear) {
                        val fallback = search(MOVIE, title.name, null, key, language)
                        (initial + fallback).distinctBy { (it["id"] as? JsonPrimitive)?.longOrNull ?: it.hashCode().toLong() }
                    } else {
                        initial
                    }
                    var pool = movieCandidates(combined, title.name, spoken, title.year)
                    if (pool.isEmpty() && title.year != null) {
                        val variants = fallbackSearchQueries(title.name)
                        if (variants.isNotEmpty()) {
                            val extra = variants.flatMap { q -> search(MOVIE, q, title.year, key, language) }
                            val extraCombined = (combined + extra).distinctBy { (it["id"] as? JsonPrimitive)?.longOrNull ?: it.hashCode().toLong() }
                            for (variant in variants) {
                                pool = movieCandidates(extraCombined, variant, spoken, title.year)
                                if (pool.isNotEmpty()) break
                            }
                            if (pool.isEmpty()) {
                                pool = closeMovieCandidates(extraCombined, listOf(title.name) + variants, spoken, title.year)
                            }
                        } else {
                            pool = closeMovieCandidates(combined, listOf(title.name), spoken, title.year)
                        }
                    }
                    if (pool.isEmpty()) return@withContext FetchOutcome(Found(unsure = true))
                    val found = if (pool.size == 1) {
                        pool.single()
                    } else {
                        // Tie-only detail check: inspect up to 3 candidates by runtime against local file duration.
                        val targetMin = runCatching { fileDurationMs(file) }.getOrNull()?.takeIf { it > 0 }?.let { it / 60_000.0 }
                            ?: return@withContext FetchOutcome(Found(unsure = true))
                        val top = pool.sortedWith(POPULARITY_ORDER).take(3)
                        val detailsList = top.mapNotNull { cand ->
                            val cid = (cand["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                            val d = try {
                                get("/movie/$cid?language=$language&append_to_response=images,release_dates&include_image_language=$imgLangs", key)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: java.io.IOException) {
                                cacheable = false
                                null
                            }
                            cand to d
                        }
                        val chosenPair = detailsList
                            .filter { (_, d) ->
                                val rt = d?.num("runtime")?.takeIf { it > 0 } ?: return@filter false
                                abs(rt - targetMin) <= targetMin * 0.10
                            }
                            .minWithOrNull(
                                compareBy<Pair<JsonObject, JsonObject?>>(
                                    { (_, d) -> abs((d?.num("runtime") ?: 0.0) - targetMin) },
                                    { (c, _) -> -((c.num("vote_count") ?: 0.0)) },
                                    { (c, _) -> -((c.num("popularity") ?: 0.0)) },
                                ),
                            )
                            ?: return@withContext FetchOutcome(Found(unsure = true), cacheable = cacheable)
                        fetchedDetail = chosenPair.second
                        chosenPair.first
                    }
                    val movieId = (found["id"] as? JsonPrimitive)?.longOrNull
                    val detail = fetchedDetail ?: if (movieId != null && pool.size == 1) {
                        try {
                            get("/movie/$movieId?language=$language&append_to_response=images,release_dates&include_image_language=$imgLangs", key)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: java.io.IOException) {
                            cacheable = false
                            null
                        }
                    } else {
                        null
                    }
                    detail ?: found
                } ?: return@withContext FetchOutcome(Found(unsure = true))
                FetchOutcome(
                    Found(
                        PartialDetails(
                            hit.str("title"),
                            hit.str("overview")?.ifEmpty { null },
                            genresOf(hit) { localizedGenres(MOVIE, key, language, dir) },
                            hit.num("vote_average")?.takeIf { it > 0 },
                            parseMovieCertification(hit),
                        ),
                        hit.str("poster_path"),
                        hit.str("backdrop_path"),
                        pickLogo(hit, lang),
                    ),
                    cacheable = cacheable,
                )
            }
            ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> FetchOutcome(Found())
            ItemKind.EPISODE -> {
                val fullShow: JsonObject
                val showId: Long
                val detailCacheable: Boolean
                if (id != null) {
                    val (detail, ok) = showDetails(id, key, language, imgLangs, dir)
                    if (!ok) throw java.io.IOException("TMDB /tv/$id unavailable")
                    fullShow = detail ?: return@withContext FetchOutcome(Found(unsure = true))
                    showId = (fullShow["id"] as? JsonPrimitive)?.longOrNull ?: return@withContext FetchOutcome(Found(unsure = true))
                    detailCacheable = true
                } else {
                    val resolvedKey = "${title.key}|$language"
                    val knownId = resolvedShowIds[resolvedKey]
                    if (knownId != null) {
                        val (detail, ok) = showDetails(knownId, key, language, imgLangs, dir)
                        if (!ok) throw java.io.IOException("TMDB /tv/$knownId unavailable")
                        fullShow = detail ?: return@withContext FetchOutcome(Found(unsure = true))
                        showId = knownId
                        detailCacheable = true
                    } else {
                        if ((unsureSeriesUntil[resolvedKey] ?: 0L) > System.currentTimeMillis()) {
                            return@withContext FetchOutcome(Found(unsure = true))
                        }
                        val show = findShowDedup(resolvedKey, title, file, key, language, imgLangs, dir, core)
                            ?: return@withContext FetchOutcome(Found(unsure = true))
                        showId = (show["id"] as? JsonPrimitive)?.longOrNull ?: return@withContext FetchOutcome(Found(unsure = true))
                        val (detail, ok) = showDetails(showId, key, language, imgLangs, dir)
                        if (ok) resolvedShowIds[resolvedKey] = showId
                        fullShow = detail ?: show
                        detailCacheable = ok
                    }
                }
                var (seasonObj, seasonOk) = if (item.season != null) {
                    seasonDetails(showId, item.season!!, key, language, dir)
                } else {
                    null to true
                }
                var ep = if (item.episode != null) {
                    seasonObj?.episodes?.firstOrNull { it.episodeNumber == item.episode }
                } else {
                    null
                }
                if (item.season != null && item.episode != null && seasonObj != null && (ep == null || ep.name.isNullOrBlank())) {
                    val refreshed = refreshSeasonOnce(showId, item.season!!, key, language, dir)
                    if (refreshed != null) {
                        if (!refreshed.second) {
                            seasonOk = false
                        } else if (refreshed.first != null) {
                            seasonObj = refreshed.first
                            ep = seasonObj?.episodes?.firstOrNull { it.episodeNumber == item.episode }
                        }
                    }
                }
                val shortLived = item.season != null && item.episode != null && ep?.name.isNullOrBlank()
                FetchOutcome(
                    Found(
                        PartialDetails(
                            ep?.name?.ifBlank { null },
                            ep?.overview?.ifEmpty { null } ?: fullShow.str("overview")?.ifEmpty { null },
                            genresOf(fullShow) { localizedGenres(SERIES, key, language, dir) },
                            ep?.voteAverage?.takeIf { it > 0 } ?: fullShow.num("vote_average")?.takeIf { it > 0 },
                            parseTvCertification(fullShow),
                        ),
                        fullShow.str("poster_path"),
                        ep?.stillPath ?: fullShow.str("backdrop_path"),
                        pickLogo(fullShow, lang),
                        shortLived = shortLived,
                    ),
                    cacheable = detailCacheable && seasonOk,
                )
            }
        }
    }

    /** Series details and logos for [showId] and [language], cached and deduplicated across concurrent callers. */
    private suspend fun showDetails(showId: Long, key: String, language: String, imgLangs: String, dir: Path): Pair<JsonObject?, Boolean> {
        val cacheKey = "$showId|$language"
        showCache[cacheKey]?.let { return it to true }
        val safeLang = language.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = dir.resolve("cache/tv-$showId-$safeLang.json")
        if (fresh(file, KEEP_MILLIS)) {
            val parsed = runCatching { ApiV1.json.parseToJsonElement(file.readText()).jsonObject }.getOrNull()
            if (parsed != null) {
                showCache[cacheKey] = parsed
                return parsed to true
            }
        }
        while (true) {
            val existing = inFlightShows[cacheKey]
            if (existing != null) return existing.await()
            val mine = CompletableDeferred<Pair<JsonObject?, Boolean>>()
            if (inFlightShows.putIfAbsent(cacheKey, mine) != null) continue
            try {
                showCache[cacheKey]?.let {
                    mine.complete(it to true)
                    return it to true
                }
                val result = try {
                    val fetched = get("/tv/$showId?language=$language&append_to_response=images,content_ratings&include_image_language=$imgLangs", key)
                    if (fetched != null) {
                        runCatching { file.writeText(ApiV1.json.encodeToString(JsonObject.serializer(), fetched)) }
                        showCache[cacheKey] = fetched
                    }
                    fetched to true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    null to false
                }
                mine.complete(result)
                return result
            } catch (t: Throwable) {
                if (!mine.isCompleted) mine.complete(null to false)
                if (t is CancellationException) throw t
                return null to false
            } finally {
                if (!mine.isCompleted) mine.complete(null to false)
                inFlightShows.remove(cacheKey, mine)
            }
        }
    }

    private fun toCachedSeason(raw: JsonObject): CachedSeason = CachedSeason(
        episodes = (raw["episodes"] as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            ?.mapNotNull { ep ->
                val num = (ep["episode_number"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                SeasonEpisode(
                    episodeNumber = num,
                    name = ep.str("name"),
                    overview = ep.str("overview"),
                    stillPath = ep.str("still_path"),
                    voteAverage = ep.num("vote_average"),
                )
            }
            .orEmpty(),
    )

    private suspend fun fetchAndStoreSeason(
        showId: Long,
        season: Int,
        key: String,
        language: String,
        dir: Path,
    ): Pair<CachedSeason?, Boolean> {
        val cacheKey = "$showId|$season|$language"
        val safeLang = language.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = dir.resolve("cache/tv-$showId-s$season-$safeLang.json")
        return try {
            val fetched = get("/tv/$showId/season/$season?language=$language", key)
            if (fetched != null) {
                val slim = toCachedSeason(fetched)
                missingSeasonUntil.remove(cacheKey)
                runCatching { file.writeText(ApiV1.json.encodeToString(CachedSeason.serializer(), slim)) }
                synchronized(seasonCache) { seasonCache[cacheKey] = slim }
                slim to true
            } else {
                missingSeasonUntil[cacheKey] = System.currentTimeMillis() + MISS_KEEP_MILLIS
                null to true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: java.io.IOException) {
            null to false
        }
    }

    /** Refreshes a season at most once per [MISS_KEEP_MILLIS] when episodes are missing names; concurrent callers wait. */
    private suspend fun refreshSeasonOnce(
        showId: Long,
        season: Int,
        key: String,
        language: String,
        dir: Path,
    ): Pair<CachedSeason?, Boolean>? {
        val seasonKey = "$showId|$season|$language"
        var existing: CompletableDeferred<Pair<CachedSeason?, Boolean>>? = null
        var mine: CompletableDeferred<Pair<CachedSeason?, Boolean>>? = null
        var token = 0L
        synchronized(seasonRefreshLock) {
            existing = inFlightSeasons[seasonKey]
            if (existing == null) {
                val now = System.currentTimeMillis()
                val last = seasonMissingRefetchAt[seasonKey]
                if (last == null || now - last >= MISS_KEEP_MILLIS) {
                    val created = CompletableDeferred<Pair<CachedSeason?, Boolean>>()
                    val prev = inFlightSeasons.putIfAbsent(seasonKey, created)
                    if (prev != null) {
                        existing = prev
                    } else {
                        token = now
                        seasonMissingRefetchAt[seasonKey] = token
                        mine = created
                    }
                }
            }
        }
        existing?.let { return it.await() }
        val deferred = mine ?: return synchronized(seasonCache) { seasonCache[seasonKey] }?.let { it to true }
        try {
            val result = fetchAndStoreSeason(showId, season, key, language, dir)
            if (!result.second) {
                synchronized(seasonRefreshLock) {
                    seasonMissingRefetchAt.remove(seasonKey, token)
                }
            }
            deferred.complete(result)
            return result
        } catch (t: Throwable) {
            synchronized(seasonRefreshLock) {
                seasonMissingRefetchAt.remove(seasonKey, token)
            }
            if (!deferred.isCompleted) deferred.complete(null to false)
            if (t is CancellationException) throw t
            return null to false
        } finally {
            if (!deferred.isCompleted) deferred.complete(null to false)
            synchronized(seasonRefreshLock) {
                inFlightSeasons.remove(seasonKey, deferred)
            }
        }
    }

    /** All episodes of one season for [showId], [season], and [language] (1 request per season instead of per episode). */
    private suspend fun seasonDetails(
        showId: Long,
        season: Int,
        key: String,
        language: String,
        dir: Path,
    ): Pair<CachedSeason?, Boolean> {
        val cacheKey = "$showId|$season|$language"
        if ((missingSeasonUntil[cacheKey] ?: 0L) > System.currentTimeMillis()) return null to true
        synchronized(seasonCache) { seasonCache[cacheKey] }?.let { return it to true }
        val safeLang = language.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = dir.resolve("cache/tv-$showId-s$season-$safeLang.json")
        if (fresh(file, KEEP_MILLIS)) {
            val parsed = runCatching {
                val text = file.readText()
                val obj = ApiV1.json.parseToJsonElement(text).jsonObject
                val first = (obj["episodes"] as? JsonArray)?.firstOrNull() as? JsonObject
                if (first != null && first.containsKey("episode_number")) toCachedSeason(obj)
                else ApiV1.json.decodeFromString<CachedSeason>(text)
            }.getOrNull()
            if (parsed != null) {
                synchronized(seasonCache) { seasonCache[cacheKey] = parsed }
                return parsed to true
            }
        }
        while (true) {
            val existing = inFlightSeasons[cacheKey]
            if (existing != null) return existing.await()
            val mine = CompletableDeferred<Pair<CachedSeason?, Boolean>>()
            if (inFlightSeasons.putIfAbsent(cacheKey, mine) != null) continue
            try {
                if ((missingSeasonUntil[cacheKey] ?: 0L) > System.currentTimeMillis()) {
                    mine.complete(null to true)
                    return null to true
                }
                synchronized(seasonCache) { seasonCache[cacheKey] }?.let {
                    mine.complete(it to true)
                    return it to true
                }
                val result = fetchAndStoreSeason(showId, season, key, language, dir)
                mine.complete(result)
                return result
            } catch (t: Throwable) {
                if (!mine.isCompleted) mine.complete(null to false)
                if (t is CancellationException) throw t
                return null to false
            } finally {
                if (!mine.isCompleted) mine.complete(null to false)
                inFlightSeasons.remove(cacheKey, mine)
            }
        }
    }

    private suspend fun findShowDedup(
        resolvedKey: String,
        title: Title,
        file: Path,
        key: String,
        language: String,
        imgLangs: String,
        dir: Path,
        core: Core,
    ): JsonObject? {
        while (true) {
            val existing = inFlightSeries[resolvedKey]
            if (existing != null) {
                val (s, ok) = existing.await()
                if (!ok) throw java.io.IOException("TMDB /search/tv unavailable")
                return s
            }
            val mine = CompletableDeferred<Pair<JsonObject?, Boolean>>()
            if (inFlightSeries.putIfAbsent(resolvedKey, mine) != null) continue
            try {
                if ((unsureSeriesUntil[resolvedKey] ?: 0L) > System.currentTimeMillis()) {
                    mine.complete(null to true)
                    return null
                }
                val found = findShow(title, file, key, language, imgLangs, dir, core)
                if (found == null) {
                    unsureSeriesUntil[resolvedKey] = System.currentTimeMillis() + MISS_KEEP_MILLIS
                } else {
                    unsureSeriesUntil.remove(resolvedKey)
                }
                mine.complete(found to true)
                return found
            } catch (t: Throwable) {
                if (!mine.isCompleted) mine.complete(null to false)
                if (t is CancellationException) throw t
                if (t is java.io.IOException) throw t
                return null
            } finally {
                if (!mine.isCompleted) mine.complete(null to false)
                inFlightSeries.remove(resolvedKey, mine)
            }
        }
    }

    /** Localized TMDB genre names for [kind] (`movie` or `tv`) and [language], cached in memory and on disk. */
    private suspend fun localizedGenres(kind: String, key: String, language: String, dir: Path): Map<Int, String> {
        val cacheKey = kind to language
        genreCache[cacheKey]?.let { return it }
        val fallback = if (kind == SERIES) TV_GENRES else MOVIE_GENRES
        val safeLang = language.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = dir.resolve("cache/genres-$kind-$safeLang.json")
        if (fresh(file, KEEP_MILLIS)) {
            val parsed = runCatching { parseGenres(ApiV1.json.parseToJsonElement(file.readText()).jsonObject) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                genreCache[cacheKey] = parsed
                return parsed
            }
        }
        val response = try {
            get("/genre/$kind/list?language=$language", key)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return fallback
        val parsed = parseGenres(response)
        if (parsed.isEmpty()) return fallback
        runCatching { file.writeText(ApiV1.json.encodeToString(JsonObject.serializer(), response)) }
        genreCache[cacheKey] = parsed
        return parsed
    }

    private suspend fun localSeriesStats(core: Core, seriesName: String): Pair<Int, Int>? = runCatching {
        val libs = core.libraries.libraries().filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }
        var count = 0
        val seasons = HashSet<Int>()
        for (lib in libs) {
            val items = core.libraries.items(lib.id)
            for (item in items) {
                if (item.kind == ItemKind.EPISODE && matchesTitle(item.series, seriesName)) {
                    count++
                    item.season?.takeIf { it > 0 }?.let(seasons::add)
                }
            }
        }
        if (count > 0) count to seasons.size else null
    }.getOrNull()

    /**
     * The series [title] names. A regional series is often far down TMDB's answers for a common name,
     * so further pages are read until one fits the name, the year and the file's language.
     * When multiple exact-name candidates remain tied, checks up to 3 `/tv/{id}` details for episode
     * count, runtime, and recency/popularity.
     */
    private suspend fun findShow(
        title: Title,
        file: Path,
        key: String,
        language: String,
        imgLangs: String,
        dir: Path,
        core: Core,
    ): JsonObject? {
        val results = mutableListOf<JsonObject>()
        var spoken: List<String>? = null
        for (page in 1..MAX_PAGES) {
            val answer = get(searchPath(SERIES, title.name, language) + "&page=$page", key) ?: break
            results += answer.results().orEmpty()
            if (results.isEmpty()) return null
            val languages = spoken ?: audioLanguages(file).also { spoken = it }
            val exactMatches = results.filter { it.isCalled(title.name) }
            val hasExactTie = if (title.year == null) {
                exactMatches.size > 1
            } else {
                val sameCount = exactMatches.count { it.isOf(title.year) }
                val nearCount = exactMatches.count { r -> r.firstAirYear()?.let { abs(it - title.year) <= 1 } == true }
                sameCount > 1 || (sameCount == 0 && nearCount > 1)
            }
            if (!hasExactTie) {
                val show = pickShow(results, title.name, languages, title.year)
                if (show != null && sureShow(show, title.name, languages, title.year)) return show
            }
            if (page >= (answer.num("total_pages")?.toInt() ?: 1)) break
        }
        val languages = spoken ?: audioLanguages(file)
        val exact = results.filter { it.isCalled(title.name) }
        val finalHasExactTie = if (title.year == null) {
            exact.size > 1
        } else {
            val sameCount = exact.count { it.isOf(title.year) }
            val nearCount = exact.count { r -> r.firstAirYear()?.let { abs(it - title.year) <= 1 } == true }
            sameCount > 1 || (sameCount == 0 && nearCount > 1)
        }
        if (!finalHasExactTie) {
            pickShow(results, title.name, languages, title.year)?.let { return it }
        }
        // Tie-breaker for 2+ exact-name candidates when no contradicting spoken language blocks them.
        val pool = when {
            title.year != null -> {
                val same = exact.filter { it.isOf(title.year) }
                val near = exact.filter { r -> r.firstAirYear()?.let { abs(it - title.year) <= 1 } == true }
                when {
                    same.isNotEmpty() -> same
                    near.isNotEmpty() -> near
                    else -> emptyList()
                }
            }
            else -> exact
        }
        if (pool.size <= 1) return null
        val langFiltered = if (languages.isNotEmpty()) {
            val nonDub = languages.filter { it !in USUAL_DUBS }
            val nonDubMatches = pool.filter { it.str("original_language") in nonDub }
            val anyMatches = pool.filter { it.str("original_language") in languages }
            when {
                nonDubMatches.isNotEmpty() -> nonDubMatches
                nonDub.isNotEmpty() -> return null
                anyMatches.isNotEmpty() -> anyMatches
                else -> pool
            }
        } else {
            pool
        }
        if (langFiltered.size == 1) return langFiltered.single()
        val top = (langFiltered.sortedWith(POPULARITY_ORDER).take(3) + langFiltered.sortedWith(SERIES_TIE_ORDER).take(3))
            .distinctBy { (it["id"] as? JsonPrimitive)?.longOrNull ?: it.hashCode().toLong() }
            .take(5)
        val stats = localSeriesStats(core, title.name)
        val localCount = stats?.first
        val localSeasons = stats?.second ?: 0
        val targetMin = runCatching { fileDurationMs(file) }.getOrNull()?.takeIf { it > 0 }?.let { it / 60_000.0 }
        if (localCount == null && targetMin == null) return null
        val detailed = top.map { cand ->
            val cid = (cand["id"] as? JsonPrimitive)?.longOrNull
            val d = if (cid != null) showDetails(cid, key, language, imgLangs, dir).first else null
            Triple(cand, d, if (d != null) seriesScaleTier(d, localCount, localSeasons) else 2)
        }
        val matched = detailed.filter { (_, d, tier) ->
            d != null && (tier < 2 || (targetMin != null && matchesEpisodeRuntime(d, targetMin)))
        }
        if (matched.isEmpty()) return null
        if (matched.size == 1) return matched.single().first
        val bestTier = matched.minOf { it.third }
        val byTier = matched.filter { it.third == bestTier }
        val bestRuntimeMiss = byTier.minOf { (_, d, _) ->
            if (targetMin == null || d == null) 1
            else if (matchesEpisodeRuntime(d, targetMin)) 0 else 1
        }
        val bestGroup = byTier.filter { (_, d, _) ->
            val miss = if (targetMin == null || d == null) 1 else if (matchesEpisodeRuntime(d, targetMin)) 0 else 1
            miss == bestRuntimeMiss
        }.map { it.first }
        if (bestGroup.size == 1) return bestGroup.single()
        val ranked = bestGroup.sortedWith(POPULARITY_ORDER)
        val topVotes = ranked[0].num("vote_count") ?: 0.0
        val secondVotes = ranked[1].num("vote_count") ?: 0.0
        return if (topVotes >= 50.0 && topVotes >= maxOf(10.0, secondVotes * 3.0)) ranked[0] else null
    }

    private fun searchPath(kind: String, name: String, language: String) =
        "/search/$kind?query=${URLEncoder.encode(name, Charsets.UTF_8)}&language=$language"

    /** TMDB's first page of answers for a film ([MOVIE]) or series ([SERIES]) name. */
    private suspend fun search(kind: String, name: String, year: Int?, key: String, language: String): List<JsonObject> {
        val of = year?.let { (if (kind == MOVIE) "&year=" else "&first_air_date_year=") + it }.orEmpty()
        return get(searchPath(kind, name, language) + of, key)?.results().orEmpty()
    }

    private fun matches(dir: Path): Matches =
        runCatching { ApiV1.json.decodeFromString<Matches>(dir.resolve(MATCHES).readText()) }.getOrNull() ?: Matches()

    private fun unsureKeysFor(
        titles: List<Pair<Title, Long?>>,
        settings: Settings,
        matches: Matches,
        dir: Path,
    ): Set<String> {
        val result = unsureTitles.entries.filter { it.value }.map { it.key }.toMutableSet()
        for ((title, folderId) in titles) {
            if (title.key in result || title.key in matches.ids || folderId != null) continue
            if (unsureTitles.containsKey(title.key)) continue
            val query = when (title.kind) {
                MOVIE -> "movie4|${title.name}|${title.year}|${settings.language}"
                else -> continue
            }
            val found = cached(dir.resolve("cache/${sha(query)}.json"))
            if (found?.unsure == true) {
                unsureTitles[title.key] = true
                result += title.key
            }
        }
        return result
    }

    /** The films and series in the libraries, each once, with the id its folders name. */
    private suspend fun titles(core: Core): List<Pair<Title, Long?>> {
        val found = LinkedHashMap<String, Pair<Title, Long?>>()
        core.libraries.libraries().filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }.forEach { library ->
            core.libraries.items(library.id).forEach items@{ item ->
                val segments = core.libraries.fileOf(item.id)?.map { it.toString() } ?: return@items
                val title = Title.of(item, segments) ?: return@items
                found.getOrPut(title.key) { title to NameParser.tmdbId(segments) }
            }
        }
        return found.values.sortedWith(compareBy({ it.first.name.lowercase() }, { it.first.year }))
    }

    /**
     * A GET to TMDB. A v4 read token (long, with dots) goes in the header; a v3 key in the query.
     * Tries [fallbackApiBase] on network failure (some ISPs reset connections to one TMDB host).
     * Handles HTTP 429 by honoring `Retry-After` (seconds) or exponential backoff (1s..30s) in [backoffUntilMs].
     * Returns null only on 404; throws on other HTTP errors so transient/auth failures are never cached.
     */
    private suspend fun get(path: String, key: String): JsonObject? {
        val bearer = key.length > 40 && '.' in key
        val suffix = if (bearer) "" else "&api_key=${URLEncoder.encode(key, Charsets.UTF_8)}"
        val bases = listOfNotNull(apiBase, fallbackApiBase)
        var lastError: java.io.IOException? = null
        for (base in bases) {
            for (attempt in 0..MAX_429_RETRIES) {
                val request = HttpRequest.newBuilder(URI(base + path + suffix))
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json")
                    .apply { if (bearer) header("Authorization", "Bearer $key") }
                    .GET().build()
                val response = try {
                    withContext(Dispatchers.IO) { http.send(request, HttpResponse.BodyHandlers.ofString()) }
                } catch (e: java.io.IOException) {
                    lastError = e
                    break
                }
                if (response.statusCode() == 429) {
                    val retryAfterSec = response.headers().firstValue("Retry-After").orElse(null)?.trim()?.toLongOrNull()
                    val failures = rateLimitFailures.incrementAndGet()
                    val backoffMs = if (retryAfterSec != null && retryAfterSec >= 0) {
                        minOf(retryAfterSec * 1_000L, MAX_BACKOFF_MS)
                    } else {
                        minOf(1_000L shl (failures - 1).coerceIn(0, 5), MAX_BACKOFF_MS)
                    }
                    val until = System.currentTimeMillis() + backoffMs
                    backoffUntilMs.accumulateAndGet(until) { cur, next -> maxOf(cur, next) }
                    if (attempt < MAX_429_RETRIES && backoffMs <= MAX_INLINE_RETRY_MS) {
                        delay(backoffMs)
                        continue
                    }
                    throw RateLimitedException(backoffMs)
                }
                if (response.statusCode() == 404) {
                    rateLimitFailures.set(0)
                    return null
                }
                if (response.statusCode() != 200) throw java.io.IOException("TMDB HTTP ${response.statusCode()}")
                rateLimitFailures.set(0)
                return try {
                    ApiV1.json.parseToJsonElement(response.body()).jsonObject
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw java.io.IOException("TMDB invalid JSON", e)
                }
            }
        }
        throw lastError ?: java.io.IOException("TMDB unreachable")
    }

    private fun download(path: String, size: String, dir: Path): Path? {
        val ext = path.substringAfterLast('.', "jpg").lowercase()
        val file = dir.resolve("cache/${sha("$size$path")}.$ext")
        if (fresh(file)) return file
        val response = runCatching {
            http.send(HttpRequest.newBuilder(URI("$imageBase/$size$path")).timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
        }.getOrNull() ?: return null
        if (response.statusCode() == 429) {
            val retryAfterSec = response.headers().firstValue("Retry-After").orElse(null)?.trim()?.toLongOrNull()
            val failures = rateLimitFailures.incrementAndGet()
            val backoffMs = if (retryAfterSec != null && retryAfterSec >= 0) {
                minOf(retryAfterSec * 1_000L, MAX_BACKOFF_MS)
            } else {
                minOf(1_000L shl (failures - 1).coerceIn(0, 5), MAX_BACKOFF_MS)
            }
            val until = System.currentTimeMillis() + backoffMs
            backoffUntilMs.accumulateAndGet(until) { cur, next -> maxOf(cur, next) }
            return null
        }
        if (response.statusCode() != 200) return null
        runCatching {
            val temp = Files.createTempFile(file.parent, "img", ".tmp")
            Files.write(temp, response.body())
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure { return null }
        return file
    }

    /** TMDB's terms allow keeping its data for six months; older files are fetched again. */
    private fun fresh(file: Path, maxAgeMillis: Long = KEEP_MILLIS): Boolean =
        file.isRegularFile() && System.currentTimeMillis() - file.getLastModifiedTime().toMillis() < maxAgeMillis

    private fun JsonObject.results() = (this["results"] as? JsonArray)?.filterIsInstance<JsonObject>()
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // ---- The owner's settings page -----------------------------------------------------------------

    private suspend fun ApplicationCall.page(
        strings: Strings,
        s: Settings,
        withPoster: Int,
        withoutPoster: Int,
        saved: Boolean,
    ) {
        val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
        fun t(key: String) = esc(strings.get(lang, key))
        val active = isActive(s)
        val hasBuiltIn = !builtInApiKey.isNullOrBlank()
        val coverageText = esc(strings.get(lang, "tmdb.coverage", mapOf("with" to withPoster, "without" to withoutPoster)))
        val statusMsg = if (saved) {
            val statusKey = if (effectiveKey(s) != null) "tmdb.page.savedOn" else "common.saved"
            "<p class=ok role=status>${t(statusKey)}</p>"
        } else ""
        val keyNote = when {
            s.apiKey == null && hasBuiltIn -> "<p class=m>${t("tmdb.page.builtInKey")}</p>"
            s.apiKey == null && !hasBuiltIn -> "<p class=m>${t("tmdb.notice.noKey")}</p>"
            else -> ""
        }
        val html = """${head(lang, t("tmdb.page.title"))}<p><a href="/">← ${t("common.back")}</a></p><h1>${t("tmdb.page.title")}</h1>
<p class=m>${t("tmdb.page.intro")}</p><p class=m>${t("tmdb.page.attribution")}</p>$keyNote<p class=m>$coverageText</p>$statusMsg
<form method=post action="/plugins/tmdb">
<label class=row><input type=checkbox name=enabled ${if (active) "checked" else ""}> ${t("tmdb.page.enabled")}</label>
<label>${t("tmdb.page.key")}<input type=password name=key autocomplete=off placeholder="${if (s.apiKey != null) t("tmdb.page.keySaved") else ""}"></label>
<label>${t("tmdb.page.language")}<input type=text name=language value="${esc(s.language)}"></label>
<button>${t("common.save")}</button></form>
<p><a href="$MATCHES_PAGE">${t("tmdb.match.title")}</a></p>
<p class=m>${t("details.attribution.tmdb")}</p></body></html>"""
        respondPage(html)
    }

    // ---- The owner's "Fix match" pages --------------------------------------------------------------

    private suspend fun ApplicationCall.matchesPage(
        strings: Strings,
        titles: List<Pair<Title, Long?>>,
        matches: Matches,
        unsureKeys: Set<String>,
        coverage: Map<String, Boolean>,
        saved: Boolean,
    ) {
        val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
        fun t(key: String) = esc(strings.get(lang, key))
        val withPoster = coverage.count { it.value }
        val withoutPoster = coverage.size - withPoster
        val coverageText = esc(strings.get(lang, "tmdb.coverage", mapOf("with" to withPoster, "without" to withoutPoster)))
        val rows = titles.joinToString("") { (title, folderId) ->
            val hasPoster = coverage[title.key] == true
            val state = when {
                title.key in matches.ids -> t("tmdb.match.chosen")
                folderId != null -> t("tmdb.match.fromFolder")
                title.key in unsureKeys -> t("tmdb.match.notSure")
                !hasPoster -> t("tmdb.match.noPoster")
                else -> ""
            }
            val link = "$MATCH_PAGE?kind=${title.kind}&title=${URLEncoder.encode(title.name, Charsets.UTF_8)}&year=${title.year ?: ""}"
            val actions = if (!hasPoster) {
                "<span class=actions><form method=post class=inline action=\"$RETRY_PAGE\">" +
                    "<input type=hidden name=kind value=\"${title.kind}\">" +
                    "<input type=hidden name=title value=\"${esc(title.name)}\">" +
                    "<input type=hidden name=year value=\"${title.year ?: ""}\">" +
                    "<button>${t("tmdb.match.retry")}</button></form>" +
                    "<a href=\"${esc(link)}\">${t("tmdb.match.choose")}</a></span>"
            } else {
                "<a href=\"${esc(link)}\">${t("tmdb.match.fix")}</a>"
            }
            "<li><span>${esc(title.label)} <span class=m>$state</span></span>$actions</li>"
        }
        respondPage(
            """${head(lang, t("tmdb.match.title"))}<p><a href="/plugins/tmdb">← ${t("common.back")}</a></p><h1>${t("tmdb.match.title")}</h1>
<p class=m>${t("tmdb.match.intro")}</p><p class=m>$coverageText</p>${if (saved) "<p class=ok role=status>${t("common.saved")}</p>" else ""}
${if (titles.isEmpty()) "<p>${t("tmdb.match.empty")}</p>" else "<ul>$rows</ul>"}</body></html>""",
        )
    }

    private suspend fun ApplicationCall.matchPage(
        strings: Strings, title: Title, query: String, queryYear: Int?, on: Boolean, results: List<JsonObject>?, chosen: Long?,
    ) {
        val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
        fun t(key: String) = esc(strings.get(lang, key))
        val hidden = "<input type=hidden name=kind value=\"${title.kind}\"><input type=hidden name=title value=\"${esc(title.name)}\">" +
            "<input type=hidden name=year value=\"${title.year ?: ""}\">"
        val rows = results.orEmpty().mapNotNull { r ->
            val id = (r["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val name = r.str("title") ?: r.str("name") ?: return@mapNotNull null
            val facts = listOfNotNull(
                (r.str("release_date") ?: r.str("first_air_date"))?.take(4)?.ifEmpty { null },
                r.str("original_language")?.let { Locale(it).getDisplayLanguage(Locale(lang.code)) },
                (r.str("original_title") ?: r.str("original_name"))?.takeIf { it != name },
            ).joinToString(" · ")
            "<li><span><b>${esc(name)}</b> <span class=m>${esc(facts)}</span><br><span class=m>${esc(r.str("overview").orEmpty().take(200))}</span></span>" +
                "<form method=post action=\"$MATCH_PAGE\">$hidden<input type=hidden name=id value=\"$id\"><button>${t("tmdb.match.use")}</button></form></li>"
        }.joinToString("")
        val found = when {
            !on -> "<p>${t("tmdb.match.off")}</p>"
            rows.isEmpty() -> "<p>${t("tmdb.match.none")}</p>"
            else -> "<ul>$rows</ul>"
        }
        val automatic = if (chosen == null) "" else "<form method=post action=\"$MATCH_PAGE\">$hidden<button>${t("tmdb.match.automatic")}</button></form>"
        respondPage(
            """${head(lang, t("tmdb.match.title"))}<p><a href="$MATCHES_PAGE">← ${t("common.back")}</a></p><h1>${esc(title.label)}</h1>
$automatic<form method=get action="$MATCH_PAGE">$hidden
<label>${t("tmdb.match.name")}<input type=text name=q value="${esc(query)}"></label>
<label>${t("tmdb.match.year")}<input type=text name=qyear inputmode=numeric value="${queryYear ?: ""}"></label>
<button>${t("tmdb.match.search")}</button></form>
$found
<p class=m>${t("details.attribution.tmdb")}</p></body></html>""",
        )
    }

    private suspend fun ApplicationCall.respondPage(html: String) {
        response.headers.append("Content-Security-Policy", "default-src 'self'; style-src 'unsafe-inline'")
        respondText(withCsrf(html), ContentType.Text.Html.withParameter("charset", "utf-8"))
    }

    /** The start of an owner page, up to the opening `<body>`; [title] is already escaped. */
    private fun head(lang: Language, title: String) = """<!doctype html><html lang=${lang.code}><head><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1">
<title>$title · Griha Hub</title><style>
:root{color-scheme:light dark;--b:#e4e4e7;--m:#71717a}@media(prefers-color-scheme:dark){:root{--b:#27272a;--m:#a1a1aa}}
body{font:15px/1.5 ui-sans-serif,system-ui,-apple-system,"Segoe UI","Noto Sans Devanagari",sans-serif;max-width:560px;margin:2rem auto;padding:0 1rem}
form{display:grid;gap:.9rem}label{display:grid;gap:.35rem;font-weight:500}input[type=text],input[type=password]{height:2.25rem;padding:0 .75rem;border:1px solid var(--b);border-radius:8px;background:transparent;color:inherit;font:inherit}
button{height:2.25rem;border:0;border-radius:8px;background:#18181b;color:#fafafa;font:inherit;font-weight:500;padding:0 1rem;justify-self:start;white-space:nowrap}
ul{list-style:none;padding:0}li{display:flex;gap:1rem;justify-content:space-between;align-items:center;border-top:1px solid var(--b);padding:.6rem 0}
.actions{display:flex;gap:.6rem;align-items:center;flex-wrap:wrap;justify-content:flex-end}form.inline{display:inline}
@media(prefers-color-scheme:dark){button{background:#fafafa;color:#18181b}}.m{color:var(--m);font-size:13px;font-weight:400}.ok{color:#16a34a}.row{display:flex;gap:.5rem;align-items:center;font-weight:500}
</style></head><body>"""

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}

private val logger = LoggerFactory.getLogger(TmdbPlugin::class.java)

internal fun formatFetchFailureWarning(item: Item, error: Throwable): String =
    "TMDB fetch failed for item=${item.id} kind=${item.kind}: ${error.javaClass.simpleName}"

private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull

/** Extracts a movie certification from `release_dates.results`, preferring IN -> US -> first non-blank (SF-119). */
internal fun parseMovieCertification(obj: JsonObject): String? {
    val results = (obj["release_dates"] as? JsonObject)?.get("results") as? JsonArray ?: return null
    val byCountry = results.filterIsInstance<JsonObject>().mapNotNull { entry ->
        val country = entry.str("iso_3166_1")?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null } ?: return@mapNotNull null
        val releases = (entry["release_dates"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        val cert = releases
            .filter { !it.str("certification").isNullOrBlank() }
            .minByOrNull { r ->
                when ((r["type"] as? JsonPrimitive)?.intOrNull) {
                    3 -> 0 // Theatrical
                    4 -> 1 // Digital
                    2 -> 2 // Theatrical limited
                    5 -> 3 // Physical
                    6 -> 4 // TV
                    else -> 5
                }
            }
            ?.str("certification")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        country to cert
    }
    return byCountry.firstOrNull { it.first == "IN" }?.second
        ?: byCountry.firstOrNull { it.first == "US" }?.second
        ?: byCountry.firstOrNull()?.second
}

/** Extracts a TV certification from `content_ratings.results`, preferring IN -> US -> first non-blank (SF-119). */
internal fun parseTvCertification(obj: JsonObject): String? {
    val results = (obj["content_ratings"] as? JsonObject)?.get("results") as? JsonArray ?: return null
    val byCountry = results.filterIsInstance<JsonObject>().mapNotNull { entry ->
        val country = entry.str("iso_3166_1")?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null } ?: return@mapNotNull null
        val rating = entry.str("rating")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        country to rating
    }
    return byCountry.firstOrNull { it.first == "IN" }?.second
        ?: byCountry.firstOrNull { it.first == "US" }?.second
        ?: byCountry.firstOrNull()?.second
}

private fun loadBuiltInKey(): String? =
    TmdbPlugin::class.java.getResourceAsStream("/tmdb/built-in-key.txt")
        ?.bufferedReader(Charsets.UTF_8)
        ?.use { it.readText() }
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private const val DEFAULT_API_BASE = "https://api.tmdb.org/3"
private const val FALLBACK_API_BASE = "https://api.themoviedb.org/3"
private const val MOVIE = "movie"
private const val SERIES = "tv"
private const val MATCHES = "matches.json"
private const val MATCHES_PAGE = "/plugins/tmdb/matches"
private const val MATCH_PAGE = "/plugins/tmdb/match"
private const val RETRY_PAGE = "/plugins/tmdb/retry"

/** The most pages of search answers read for one series. */
private const val MAX_PAGES = 3
private const val MAX_429_RETRIES = 2
private const val MAX_BACKOFF_MS = 30_000L
private const val MAX_INLINE_RETRY_MS = 5_000L

private val COMBINING_MARKS = Regex("""\p{Mn}+""")
private val NON_ALNUM = Regex("""[^\p{L}\p{N}\p{M}]+""")
private val STRONG_TECHNICAL_TOKENS = setOf(
    "hdr", "hdr10", "hdr10plus", "sdr", "dv", "dolby",
    "4k", "8k", "uhd", "fhd", "hd", "sd", "2160p", "1440p", "1080p", "1080i", "720p", "576p", "480p", "360p",
    "ac3", "eac3", "aac", "dts", "dtshd", "truehd", "atmos", "flac", "pcm", "mp3",
    "hevc", "h264", "h265", "av1", "avc", "x264", "x265", "vp9", "xvid",
    "format", "calib", "calibration",
    "remux", "bluray", "webdl", "webrip", "bdrip", "mkv", "mp4", "avi", "mov", "webm",
    "10bit", "8bit", "60fps", "30fps", "24fps", "fps", "hz", "bit",
)
private val AUX_TECHNICAL_TOKENS = setOf("clip", "sample", "test", "demo", "vision")
private val ALL_TECHNICAL_TOKENS = STRONG_TECHNICAL_TOKENS + AUX_TECHNICAL_TOKENS
private val TECH_SPLIT = Regex("""[\s._-]+""")
private val BARE_NUMBER = Regex("""^[0-9]+$""")

internal fun normTitle(s: String): String {
    val nfc = Normalizer.normalize(s, Normalizer.Form.NFC)
    val sb = StringBuilder(nfc.length)
    var lastWasLatin = false
    var i = 0
    while (i < nfc.length) {
        val cp = nfc.codePointAt(i)
        val charCount = Character.charCount(cp)
        val type = Character.getType(cp)
        if (type == Character.NON_SPACING_MARK.toInt() && lastWasLatin) {
            i += charCount
            continue
        }
        val script = Character.UnicodeScript.of(cp)
        if (script == Character.UnicodeScript.LATIN) {
            val decomp = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
            sb.append(COMBINING_MARKS.replace(decomp, ""))
            lastWasLatin = true
        } else {
            sb.appendCodePoint(cp)
            if (type != Character.NON_SPACING_MARK.toInt() && type != Character.COMBINING_SPACING_MARK.toInt() && type != Character.ENCLOSING_MARK.toInt()) {
                lastWasLatin = false
            }
        }
        i += charCount
    }
    return NON_ALNUM.replace(sb.toString().lowercase(Locale.ROOT), " ").trim()
}

internal fun compactTitle(s: String): String = normTitle(s).replace(" ", "")

internal fun matchesTitle(a: String?, b: String?): Boolean {
    if (a.isNullOrBlank() || b.isNullOrBlank()) return false
    val na = normTitle(a)
    val nb = normTitle(b)
    if (na.isEmpty() || nb.isEmpty()) return false
    return na == nb || na.replace(" ", "") == nb.replace(" ", "")
}

internal fun isTechnicalClipName(name: String, year: Int?): Boolean {
    if (year != null) return false
    val tokens = name.lowercase(Locale.ROOT).split(TECH_SPLIT).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    return tokens.any { it in STRONG_TECHNICAL_TOKENS } && tokens.all { it in ALL_TECHNICAL_TOKENS || BARE_NUMBER.matches(it) }
}

private fun isAsciiLatin(s: String): Boolean = s.any { it in 'a'..'z' || it in 'A'..'Z' } && s.none { it.code > 0x024F }

private val POPULARITY_ORDER = compareBy<JsonObject>(
    { -(it.num("vote_count") ?: 0.0) },
    { -(it.num("popularity") ?: 0.0) },
)

private val SERIES_TIE_ORDER = compareBy<JsonObject>(
    { -(it.firstAirYear() ?: 0) },
    { -(it.num("vote_count") ?: 0.0) },
    { -(it.num("popularity") ?: 0.0) },
)

/** A film or series as the files name it: what the owner's choice of a TMDB title belongs to. */
private data class Title(val kind: String, val name: String, val year: Int?) {
    val key get() = "$kind|$name|${year ?: ""}"
    val label get() = if (year == null) name else "$name ($year)"

    companion object {
        fun of(item: Item, segments: List<String>): Title? = when (item.kind) {
            ItemKind.MOVIE -> Title(MOVIE, item.title, item.year)
            // Two series of one name are told apart by the year their folders name.
            ItemKind.EPISODE -> Title(SERIES, item.series ?: item.title, NameParser.seriesYear(segments))
            ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> null
        }

        /** The title a page's address or form names. */
        fun of(kind: String?, name: String?, year: String?): Title? =
            if ((kind != MOVIE && kind != SERIES) || name.isNullOrBlank()) null else Title(kind, name, year?.toIntOrNull())
    }
}

/** Films and series made in other languages are most often dubbed into these. */
private val USUAL_DUBS = setOf("hi", "en")

/**
 * Candidate films matching [name], [year] (±1 year fallback), and [spoken] audio languages.
 * Never returns a loose different-title match when a year is supplied (except a single non-Latin
 * localized hit with no `original_title` and no conflicting release year).
 */
internal fun movieCandidates(
    results: List<JsonObject>,
    name: String,
    spoken: List<String>,
    year: Int? = null,
): List<JsonObject> {
    if (results.isEmpty()) return emptyList()
    val exact = results.filter { it.isMovieCalled(name) }
    val named = if (exact.isNotEmpty()) {
        exact
    } else if (results.size == 1) {
        val only = results.single()
        val onlyTitle = only.str("title").orEmpty()
        val diffScriptLocalized = isAsciiLatin(name) && onlyTitle.isNotBlank() && !isAsciiLatin(onlyTitle) && only.str("original_title") == null
        if (year == null || diffScriptLocalized) listOf(only) else return emptyList()
    } else {
        return emptyList()
    }
    val dated = if (year != null) {
        val same = named.filter { it.releaseYear() == year }
        val near = named.filter { r -> r.releaseYear()?.let { abs(it - year) <= 1 } == true }
        val undated = named.filter { it.releaseYear() == null }
        when {
            same.isNotEmpty() -> same
            near.isNotEmpty() -> near
            undated.isNotEmpty() -> undated
            else -> return emptyList()
        }
    } else {
        named
    }
    if (spoken.isEmpty()) return dated
    val nonDub = spoken.filter { it !in USUAL_DUBS }
    val nonDubMatches = dated.filter { it.str("original_language") in nonDub }
    if (nonDubMatches.isNotEmpty()) return nonDubMatches
    val anyMatches = dated.filter { it.str("original_language") in spoken }
    if (anyMatches.isNotEmpty()) return anyMatches
    if (dated.size == 1) {
        val lang = dated.single().str("original_language")
        if (lang != null && nonDub.isNotEmpty()) return emptyList()
        return dated
    }
    return emptyList()
}

internal fun pickMovie(
    results: List<JsonObject>,
    name: String,
    spoken: List<String>,
    year: Int? = null,
): JsonObject? = movieCandidates(results, name, spoken, year).sortedWith(POPULARITY_ORDER).firstOrNull()

/**
 * The series among TMDB's [results] for [name], given the file's audio languages [spoken]
 * (two-letter codes) and the [year] its folders name. Series called [name] (normalized) come first,
 * and of those the ones first shown that year (or ±1 year); among them, one made in a language of
 * the file, a language that is not a usual dub before one that is. With none: the only one of that
 * year, else the first result, unless that is a guess (several of that name, or the file speaks a
 * language it was not made in that is no usual dub). Then there is no answer, and a frame of the
 * video is shown instead.
 */
internal fun pickShow(results: List<JsonObject>, name: String, spoken: List<String>, year: Int? = null): JsonObject? {
    val exact = results.filter { it.isCalled(name) }
    val named = exact.ifEmpty { results }
    val sameYear = if (year == null) emptyList() else named.filter { it.isOf(year) }
    val nearYear = if (year == null || sameYear.isNotEmpty()) emptyList() else named.filter { r ->
        r.firstAirYear()?.let { abs(it - year) <= 1 } == true
    }
    val candidates = when {
        sameYear.isNotEmpty() -> sameYear
        nearYear.isNotEmpty() -> nearYear
        else -> named
    }
    spoken.sortedBy { it in USUAL_DUBS }.forEach { code ->
        candidates.filter { it.str("original_language") == code }.singleOrNull()?.let { return it }
    }
    sameYear.singleOrNull()?.let { return it }
    nearYear.singleOrNull()?.let { return it }
    val several = if (sameYear.isEmpty() && nearYear.isEmpty()) exact.size > 1 else candidates.size > 1
    val guess = spoken.isNotEmpty() && (several || spoken.any { it !in USUAL_DUBS })
    return candidates.firstOrNull().takeUnless { guess }
}

/** [show] fits all that is known, so no further page of answers can hold a better one. */
internal fun sureShow(show: JsonObject, name: String, spoken: List<String>, year: Int?): Boolean {
    val language = spoken.minByOrNull { it in USUAL_DUBS }
    return show.isCalled(name) && (year == null || show.isOf(year)) && (language == null || show.str("original_language") == language)
}

private fun JsonObject.isMovieCalled(name: String) =
    matchesTitle(str("title"), name) || matchesTitle(str("original_title"), name)

private fun JsonObject.isCalled(name: String) =
    matchesTitle(str("name"), name) || matchesTitle(str("original_name"), name)

private fun JsonObject.releaseYear(): Int? = str("release_date")?.take(4)?.toIntOrNull()
private fun JsonObject.firstAirYear(): Int? = str("first_air_date")?.take(4)?.toIntOrNull()
private fun JsonObject.isOf(year: Int) = str("first_air_date")?.startsWith("$year-") == true

internal const val MATCHER_VERSION = 2

private val SEQUEL_SUFFIX = Regex("^(?:[0-9]+|i{1,3}|iv|v|vi)$", RegexOption.IGNORE_CASE)
private val LEADING_THE = Regex("^the\\s+", RegexOption.IGNORE_CASE)

/**
 * Fallback search queries when an exact film lookup finds nothing:
 * strips a trailing `-tag` (never a numeric/Roman sequel number), a leading `"The "`,
 * and/or collapsed doubled ASCII vowels/consonants (length >= 4) so TMDB returns the single-letter spelling.
 */
internal fun fallbackSearchQueries(name: String): List<String> {
    val trimmed = name.trim()
    val variants = LinkedHashSet<String>()
    val withoutHyphen = if ('-' in trimmed) {
        val prefix = trimmed.substringBeforeLast('-').trim()
        val suffix = trimmed.substringAfterLast('-').trim()
        val longEnough = prefix.length >= 6 || prefix.split(' ').count { it.isNotBlank() } >= 2
        if (longEnough && suffix.isNotEmpty() && !SEQUEL_SUFFIX.matches(suffix)) prefix else null
    } else null
    if (withoutHyphen != null && !withoutHyphen.equals(trimmed, ignoreCase = true)) variants += withoutHyphen
    val withoutThe = if (LEADING_THE.containsMatchIn(trimmed)) {
        LEADING_THE.replaceFirst(trimmed, "").trim().takeIf { it.length >= 3 }
    } else null
    if (withoutThe != null && !withoutThe.equals(trimmed, ignoreCase = true)) variants += withoutThe
    if (withoutHyphen != null && LEADING_THE.containsMatchIn(withoutHyphen)) {
        val both = LEADING_THE.replaceFirst(withoutHyphen, "").trim().takeIf { it.length >= 3 }
        if (both != null && !both.equals(trimmed, ignoreCase = true)) variants += both
    }
    for (seed in listOf(trimmed) + variants.toList()) {
        val norm = normTitle(seed)
        val hasSequelSuffix = '-' in seed && SEQUEL_SUFFIX.matches(seed.substringAfterLast('-').trim())
        if (hasSequelSuffix) continue
        val collapsed = collapseDoubledLatin(norm)
        if (collapsed.length >= 4 && collapsed != norm && !collapsed.equals(trimmed, ignoreCase = true)) {
            variants += collapsed
        }
    }
    return variants.toList()
}

private fun titleBeforeSubtitle(raw: String): String =
    raw.split(":", " – ", " — ", " - ", limit = 2).first().trim()

/** Exact-year doubled-letter comparison on the main title before any subtitle (length >= 4). */
internal fun isCollapsedExactYearMatch(query: String, candidate: String?): Boolean {
    if (candidate.isNullOrBlank()) return false
    val qHead = normTitle(titleBeforeSubtitle(query)).removePrefix("the ").trim()
    val cHead = normTitle(titleBeforeSubtitle(candidate)).removePrefix("the ").trim()
    if (minOf(qHead.length, cHead.length) < 4) return false
    return collapseDoubledLatin(qHead) == collapseDoubledLatin(cHead)
}

private fun collapseDoubledLatin(s: String): String {
    val sb = StringBuilder(s.length)
    var prev = '\u0000'
    for (ch in s) {
        val isAsciiLetter = ch in 'a'..'z'
        if (isAsciiLetter && ch == prev) continue
        sb.append(ch)
        prev = ch
    }
    return sb.toString()
}

private fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var prev = IntArray(b.length + 1) { it }
    var curr = IntArray(b.length + 1)
    for (i in 1..a.length) {
        curr[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
        }
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return prev[b.length]
}

internal fun isCloseTitleMatch(query: String, candidate: String?): Boolean {
    if (candidate.isNullOrBlank()) return false
    if (matchesTitle(query, candidate)) return true
    val nq = normTitle(query)
    val nc = normTitle(candidate)
    if (nq.isEmpty() || nc.isEmpty()) return false
    val baseQ = nq.removePrefix("the ").trim()
    val candLower = candidate.trim().lowercase(Locale.ROOT)
    if (baseQ.length >= 5 && nc.startsWith("$baseQ ")) {
        if (baseQ.split(' ').count { it.isNotBlank() } >= 2 ||
            candLower.startsWith("$baseQ:") ||
            candLower.startsWith("the $baseQ:")
        ) {
            return true
        }
    }
    if (minOf(nq.length, nc.length) < 6) return false
    if (collapseDoubledLatin(nq) == collapseDoubledLatin(nc)) return true
    val maxDist = maxOf(1, minOf(nq.length, nc.length) / 10)
    return abs(nq.length - nc.length) <= maxDist && levenshtein(nq, nc) <= maxDist
}

/**
 * Guarded close-name movie matcher (B3): requires [year] (±1), non-contradicting [spoken] audio
 * language, and returns a candidate only when it is uniquely unambiguous (`size == 1`).
 */
internal fun closeMovieCandidates(
    results: List<JsonObject>,
    queries: List<String>,
    spoken: List<String>,
    year: Int?,
): List<JsonObject> {
    if (year == null || results.isEmpty() || queries.isEmpty()) return emptyList()
    fun filterLanguage(dated: List<JsonObject>): List<JsonObject> {
        if (spoken.isEmpty()) return dated
        val nonDub = spoken.filter { it !in USUAL_DUBS }
        val nonDubMatches = dated.filter { it.str("original_language") in nonDub }
        val anyMatches = dated.filter { it.str("original_language") in spoken }
        return when {
            nonDubMatches.isNotEmpty() -> nonDubMatches
            nonDub.isNotEmpty() -> emptyList()
            anyMatches.isNotEmpty() -> anyMatches
            else -> emptyList()
        }
    }
    val named = results.filter { r ->
        queries.any { q -> isCloseTitleMatch(q, r.str("title")) || isCloseTitleMatch(q, r.str("original_title")) }
    }
    if (named.isNotEmpty()) {
        val same = named.filter { it.releaseYear() == year }
        val near = named.filter { r -> r.releaseYear()?.let { abs(it - year) <= 1 } == true }
        val dated = when {
            same.isNotEmpty() -> same
            near.isNotEmpty() -> near
            else -> emptyList()
        }
        val langFiltered = filterLanguage(dated)
        if (langFiltered.size == 1) return langFiltered
        return emptyList()
    }
    // Page 59 review #3: 4+ letter doubled-vowel match before subtitle, ONLY with exact year and single candidate.
    val exactYearCollapsed = results.filter { r ->
        r.releaseYear() == year && queries.any { q ->
            isCollapsedExactYearMatch(q, r.str("title")) || isCollapsedExactYearMatch(q, r.str("original_title"))
        }
    }
    val collapsedLang = filterLanguage(exactYearCollapsed)
    return if (collapsedLang.size == 1) collapsedLang else emptyList()
}

private fun matchesEpisodeCount(showDetail: JsonObject, localCount: Int): Boolean {
    val seasons = showDetail["seasons"] as? JsonArray
    if (seasons != null && seasons.filterIsInstance<JsonObject>().any { (it["episode_count"] as? JsonPrimitive)?.intOrNull == localCount }) {
        return true
    }
    return (showDetail["number_of_episodes"] as? JsonPrimitive)?.intOrNull == localCount
}

/** 0 = exact episode count match, 1 = rough multi-season / large count match, 2 = no scale match. */
internal fun seriesScaleTier(showDetail: JsonObject, localCount: Int?, localSeasons: Int): Int {
    if (localCount == null) return 2
    if (matchesEpisodeCount(showDetail, localCount)) return 0
    val tmdbEps = (showDetail["number_of_episodes"] as? JsonPrimitive)?.intOrNull
    val seasons = (showDetail["seasons"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    val tmdbSeasons = (showDetail["number_of_seasons"] as? JsonPrimitive)?.intOrNull
        ?: seasons.count { ((it["season_number"] as? JsonPrimitive)?.intOrNull ?: 0) > 0 }.takeIf { it > 0 }
    if (localSeasons >= 2 && tmdbSeasons != null && abs(tmdbSeasons - localSeasons) <= 1 &&
        tmdbEps != null && localCount >= (tmdbEps * 0.70).toInt() && localCount <= (tmdbEps * 1.15).toInt() + 2
    ) {
        return 1
    }
    if (localCount >= 10 && tmdbEps != null && abs(tmdbEps - localCount) <= maxOf(3, (tmdbEps * 0.15).toInt())) {
        return 1
    }
    if (localCount >= 10 && seasons.any { s ->
            val epCount = (s["episode_count"] as? JsonPrimitive)?.intOrNull ?: 0
            epCount >= 10 && abs(epCount - localCount) <= maxOf(2, (epCount * 0.15).toInt())
        }
    ) {
        return 1
    }
    return 2
}

private fun matchesEpisodeRuntime(showDetail: JsonObject, targetMin: Double): Boolean {
    val runtimes = (showDetail["episode_run_time"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.takeIf { n -> n > 0 } }
        .orEmpty()
    if (runtimes.any { abs(it - targetMin) <= targetMin * 0.10 }) return true
    val lastEpRuntime = (showDetail["last_episode_to_air"] as? JsonObject)?.num("runtime")?.takeIf { it > 0 }
    return lastEpRuntime != null && abs(lastEpRuntime - targetMin) <= targetMin * 0.10
}

/** Three-letter codes as files write them (`tam`, `ger`) to TMDB's two letters (`ta`, `de`). */
private val TWO_LETTERS: Map<String, String> = Locale.getISOLanguages().associateBy { Locale(it).isO3Language } +
    mapOf(
        "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl", "fre" to "fr",
        "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "may" to "ms", "per" to "fa", "rum" to "ro",
        "slo" to "sk", "tib" to "bo", "wel" to "cy",
    )

internal fun twoLetters(code: String): String? {
    val c = code.lowercase().substringBefore('-')
    return if (c.length == 2) c else TWO_LETTERS[c]
}

internal fun ffmpegLanguages(ffmpeg: Ffmpeg): suspend (Path) -> List<String> = { file ->
    ffmpeg.probe(0, file)?.audio.orEmpty().mapNotNull { it.language?.let(::twoLetters) }.distinct()
}

internal fun ffmpegDurationMs(ffmpeg: Ffmpeg): suspend (Path) -> Long? = { file ->
    ffmpeg.probe(0, file)?.durationMs
}

private val MOVIE_GENRES = mapOf(
    28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
    99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
    27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance",
    878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
)

private val TV_GENRES = mapOf(
    10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
    99 to "Documentary", 18 to "Drama", 10751 to "Family", 10762 to "Kids", 9648 to "Mystery",
    10763 to "News", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap",
    10767 to "Talk", 10768 to "War & Politics", 37 to "Western",
)

private fun parseGenres(obj: JsonObject): Map<Int, String> =
    (obj["genres"] as? JsonArray)
        ?.mapNotNull { el ->
            val g = el as? JsonObject ?: return@mapNotNull null
            val id = (g["id"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val name = g.str("name")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            id to name
        }
        ?.toMap()
        .orEmpty()

private suspend fun genresOf(obj: JsonObject, localized: suspend () -> Map<Int, String>): List<String> {
    val named = (obj["genres"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.str("name")?.trim()?.ifEmpty { null } }
        .orEmpty()
    if (named.isNotEmpty()) return named
    val ids = (obj["genre_ids"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        .orEmpty()
    if (ids.isEmpty()) return emptyList()
    val lookup = localized()
    return ids.mapNotNull { lookup[it] }
}

/**
 * Picks the best PNG logo from `images.logos` (skipping SVG, which JVM ImageIO cannot decode).
 * Preference: matching [lang], then `"en"`, then language-neutral (`null`), then any other;
 * ties broken by highest `vote_average`, then highest `width`.
 */
internal fun pickLogo(obj: JsonObject, lang: String?): String? {
    val logos = (obj["images"] as? JsonObject)?.get("logos") as? JsonArray ?: return null
    return logos
        .filterIsInstance<JsonObject>()
        .filter { it.str("file_path")?.endsWith(".png", ignoreCase = true) == true }
        .minWithOrNull(
            compareBy<JsonObject>(
                { entry ->
                    val iso = entry.str("iso_639_1")?.ifEmpty { null }
                    when {
                        lang != null && iso.equals(lang, ignoreCase = true) -> 0
                        iso.equals("en", ignoreCase = true) -> 1
                        iso == null -> 2
                        else -> 3
                    }
                },
                { -(it.num("vote_average") ?: 0.0) },
                { -(it.num("width") ?: 0.0) },
            ),
        )
        ?.str("file_path")
}
