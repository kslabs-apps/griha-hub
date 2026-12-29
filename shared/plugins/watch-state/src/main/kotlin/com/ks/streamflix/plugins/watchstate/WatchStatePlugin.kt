package com.ks.streamflix.plugins.watchstate

import com.ks.streamflix.server.plugin.StoredDatabase
import com.ks.streamflix.server.plugin.StoredData
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.ContinueItem
import com.ks.streamflix.api.ContinueList
import com.ks.streamflix.api.ProgressList
import com.ks.streamflix.api.ProgressUpdate
import com.ks.streamflix.api.WatchProgress
import com.ks.streamflix.api.WatchStateApi
import com.ks.streamflix.api.WatchedUpdate
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.http.visibleItem
import com.ks.streamflix.server.http.withDisplayTitle
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.plugin.ClearableData
import com.ks.streamflix.server.plugin.Clearing
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.util.Properties
import java.util.concurrent.Executors

/** The kinds "Continue watching" lists. */
private val RESUMED = setOf(ItemKind.MOVIE, ItemKind.EPISODE)

/** Plugin `watch-state`: progress, watched and continue watching, per user, in its own database file. */
class WatchStatePlugin(private val clock: () -> Long = System::currentTimeMillis) : ServerPlugin {
    override val id = "watch-state"

    override fun storedData(dir: java.nio.file.Path, secrets: com.ks.streamflix.secrets.ProtectedSecrets?) =
        StoredData(databases = listOf(StoredDatabase("watch-state.db", WatchStateDb.Schema)))

    override fun install(context: PluginContext) {
        Files.createDirectories(context.dataDir)
        // One thread owns the one connection, as in the core's store.
        val executor = Executors.newSingleThreadExecutor { Thread(it, "streamflix-watch-state").apply { isDaemon = true } }
        val dispatcher = executor.asCoroutineDispatcher()
        val driver = executor.submit<JdbcSqliteDriver> {
            JdbcSqliteDriver(
                "jdbc:sqlite:${context.dataDir.resolve("watch-state.db").toAbsolutePath()}",
                Properties().apply { put("journal_mode", "WAL"); put("busy_timeout", "5000") },
                WatchStateDb.Schema,
            )
        }.get()
        val q = WatchStateDb(driver).progressQueries
        suspend fun <T> db(block: () -> T): T = withContext(dispatcher) { block() }
        context.onStopped {
            executor.submit { driver.close() }.get()
            dispatcher.close()
        }

        fun Progress.toApi() = WatchProgress(item_id, position_ms, duration_ms, watched == 1L, updated_at)
        fun ApplicationCall.userId() = principal<SessionPrincipal>()!!.user.id
        fun ApplicationCall.itemId() = parameters["id"]?.toLongOrNull()
            ?: throw DomainException("item.error.notFound", DomainException.Kind.NOT_FOUND)
        val libraries = context.core.libraries

        // A removed user's history goes with them: the next user may get the same ID.
        val auth = context.core.auth
        auth.onUserRemoved { id -> db { q.deleteUser(id) } }
        // "Remove all profiles" takes the owner's history too.
        context.addClearableData(
            ClearableData(
                counts = { what -> if (what == Clearing.DEVICES) emptyMap() else mapOf("backup.count.history" to db { q.countAll().executeAsOne().toInt() }) },
                clear = { what -> if (what == Clearing.PROFILES) db { q.deleteAll() } },
            ),
        )
        // And what an earlier version left behind for users who are gone.
        context.onStarted {
            runBlocking {
                val known = auth.users().map { it.id }
                if (known.isNotEmpty()) db { q.deleteOtherUsers(known) }
            }
        }

        // Also away from home (phase 2, train D).
        context.openToRemote(
            "GET ${WatchStateApi.BASE}/progress", "GET ${WatchStateApi.CONTINUE}",
            "GET ${WatchStateApi.BASE}/items/{id}", "PUT ${WatchStateApi.BASE}/items/{id}", "POST ${WatchStateApi.BASE}/items/{id}/watched",
        )
        context.openToBrowser(
            "GET ${WatchStateApi.BASE}/items/{id}", "PUT ${WatchStateApi.BASE}/items/{id}",
        )
        context.routes {
            authenticate(SESSION_AUTH) {
                route(WatchStateApi.BASE) {
                    get("progress") {
                        val library = call.request.queryParameters["library"]?.toLongOrNull()
                            ?: throw DomainException("library.error.notFound", DomainException.Kind.NOT_FOUND)
                        val user = call.userId()
                        val principal = call.principal<SessionPrincipal>()!!.user
                        val ids = context.core.access.visibleItems(principal, libraries.library(library)).map { it.id }.toSet()
                        call.respond(ProgressList(db { q.forUser(user).executeAsList() }.filter { it.item_id in ids }.map { it.toApi() }))
                    }
                    get("continue") {
                        val user = call.userId()
                        val principal = call.principal<SessionPrincipal>()!!.user
                        val allRows = db { q.forUser(user).executeAsList() }
                        if (allRows.isEmpty()) {
                            call.respond(ContinueList(emptyList()))
                            return@get
                        }
                        val libraryItemsCache = mutableMapOf<Long, List<com.ks.streamflix.api.Item>>()
                        val itemsById = mutableMapOf<Long, com.ks.streamflix.api.Item>()
                        var allLibrariesLoaded = true
                        for (lib in libraries.libraries().filter { it.kind == LibraryKind.MOVIES || it.kind == LibraryKind.SHOWS }) {
                            val items = runCatching { libraries.items(lib.id) }
                                .onFailure { allLibrariesLoaded = false }
                                .getOrNull() ?: continue
                            libraryItemsCache[lib.id] = items
                            for (item in items) itemsById[item.id] = item
                        }
                        val staleItemIds = mutableSetOf<Long>()
                        val checkedMissing = mutableSetOf<Long>()
                        suspend fun resolveItem(itemId: Long): com.ks.streamflix.api.Item? {
                            itemsById[itemId]?.let { return it }
                            if (!checkedMissing.add(itemId)) return null
                            val found = try {
                                libraries.item(itemId)
                            } catch (e: DomainException) {
                                if (e.kind == DomainException.Kind.NOT_FOUND && allLibrariesLoaded) staleItemIds += itemId
                                null
                            } catch (_: Throwable) {
                                null
                            }
                            if (found != null) itemsById[itemId] = found
                            return found
                        }
                        val activeSeriesLatest = mutableMapOf<Pair<Long, String>, Long>()
                        val inProgressById = LinkedHashMap<Long, ContinueItem>()
                        // Items removed by a rescan are skipped (and forgotten when missing from the store).
                        for (row in allRows.filter { it.watched == 0L && it.position_ms > 0L }.sortedByDescending { it.updated_at }) {
                            val item = resolveItem(row.item_id) ?: continue
                            // Items this user may no longer see are left out (and kept, in case that changes).
                            // Videos among photos and songs are not films to go on with (and older apps do not know their kinds).
                            if (item.kind !in RESUMED || !context.core.access.allows(principal, item)) continue
                            val series = item.series
                            if (item.kind == ItemKind.EPISODE && !series.isNullOrBlank() && (item.season ?: 0) > 0) {
                                val key = item.libraryId to series
                                val prev = activeSeriesLatest[key]
                                if (prev == null || row.updated_at > prev) activeSeriesLatest[key] = row.updated_at
                            }
                            inProgressById.putIfAbsent(item.id, ContinueItem(item, row.toApi()))
                        }
                        val watchedIds = allRows.filter { it.watched == 1L }.map { it.item_id }.toSet()
                        val seenSeries = mutableSetOf<Pair<Long, String>>()
                        val episodeOrder = compareBy<com.ks.streamflix.api.Item>(
                            { it.season ?: Int.MAX_VALUE },
                            { it.episode ?: Int.MAX_VALUE },
                            { it.title },
                        )
                        val nextUpById = LinkedHashMap<Long, ContinueItem>()
                        for (row in allRows.filter { it.watched == 1L }.sortedByDescending { it.updated_at }) {
                            val item = resolveItem(row.item_id) ?: continue
                            val series = item.series
                            val season = item.season
                            if (item.kind != ItemKind.EPISODE || series.isNullOrBlank() || season == null || season <= 0) continue
                            if (!context.core.access.allows(principal, item)) continue
                            val key = item.libraryId to series
                            if (!seenSeries.add(key)) continue
                            if (activeSeriesLatest[key]?.let { it >= row.updated_at } == true) continue
                            val afterEpisode = item.episode ?: 0
                            val libItems = libraryItemsCache[item.libraryId].orEmpty()
                            val nextEp = libItems
                                .filter {
                                    val epSeason = it.season ?: 0
                                    val epEpisode = it.episode ?: 0
                                    it.kind == ItemKind.EPISODE &&
                                        it.series == series &&
                                        epSeason > 0 &&
                                        it.available &&
                                        context.core.access.allows(principal, it) &&
                                        it.id !in watchedIds &&
                                        (epSeason > season || (epSeason == season && epEpisode > afterEpisode))
                                }
                                .minWithOrNull(episodeOrder)
                                ?: continue
                            // Section P must (N5): if the next episode is already in progress from earlier,
                            // keep ONE entry with its saved position and the newer watch time so it stands first.
                            val existing = inProgressById[nextEp.id]
                            if (existing != null) {
                                if (row.updated_at > existing.progress.updatedAt) {
                                    inProgressById[nextEp.id] = existing.copy(
                                        progress = existing.progress.copy(updatedAt = row.updated_at),
                                    )
                                }
                            } else {
                                nextUpById.putIfAbsent(nextEp.id, ContinueItem(nextEp, WatchProgress(nextEp.id, 0, 0, false, row.updated_at)))
                            }
                        }
                        if (allLibrariesLoaded && staleItemIds.isNotEmpty()) {
                            db { staleItemIds.forEach { q.deleteItem(it) } }
                        }
                        val items = (inProgressById.values + nextUpById.values)
                            .distinctBy { it.item.id }
                            .sortedByDescending { it.progress.updatedAt }
                            .take(20)
                            .map { it.copy(item = withDisplayTitle(context.core, it.item)) }
                        call.respond(ContinueList(items))
                    }
                    get("items/{id}") {
                        val id = call.itemId()
                        call.visibleItem(context.core, id)
                        val user = call.userId()
                        val row = db { q.forItem(user, id).executeAsOneOrNull() }
                        call.respond(row?.toApi() ?: WatchProgress(id, 0, 0, false, 0))
                    }
                    put("items/{id}") {
                        val id = call.itemId()
                        call.visibleItem(context.core, id)
                        val body = call.receive<ProgressUpdate>()
                        if (body.positionMs < 0 || body.durationMs < 0) throw DomainException("api.error.badRequest", DomainException.Kind.BAD_REQUEST)
                        val watched = body.durationMs > 0 && body.positionMs >= body.durationMs * WatchStateApi.WATCHED_SHARE
                        val user = call.userId()
                        val row = db {
                            q.upsert(user, id, if (watched) 0 else body.positionMs, body.durationMs, if (watched) 1 else 0, clock())
                            q.forItem(user, id).executeAsOne()
                        }
                        call.respond(row.toApi())
                    }
                    post("items/{id}/watched") {
                        val id = call.itemId()
                        call.visibleItem(context.core, id)
                        val body = call.receive<WatchedUpdate>()
                        val user = call.userId()
                        val row = db {
                            val old = q.forItem(user, id).executeAsOneOrNull()
                            q.upsert(user, id, 0, old?.duration_ms ?: 0, if (body.watched) 1 else 0, clock())
                            q.forItem(user, id).executeAsOne()
                        }
                        call.respond(HttpStatusCode.OK, row.toApi())
                    }
                }
            }
        }
    }
}
