package com.ks.streamflix.plugins.web

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LIBRARY_DISPLAY_NAME_MAX
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.Trains
import com.ks.streamflix.api.User
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.domain.NameParser
import com.ks.streamflix.server.domain.FolderMatch
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.lang.Language
import com.ks.streamflix.server.lang.Strings
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.LANG_COOKIE
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.SESSION_COOKIE
import com.ks.streamflix.server.http.postedForm
import com.ks.streamflix.server.http.withCsrf
import com.ks.streamflix.server.plugin.ServerPlugin
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.plugins.origin
import io.ktor.server.request.host
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Plugin `web`: setup, sign-in, libraries, browsing and playing in a browser. */
class WebPlugin(private val trainA: Boolean = Trains.A, private val trainC: Boolean = Trains.C) : ServerPlugin {
    override val id = "web"

    override fun install(context: PluginContext) {
        val pages = Pages(context.core, context.strings, trainA, trainC)
        context.routes {
            authenticate(SESSION_AUTH, optional = true) { pages.routes(this) }
        }
    }
}


private class Pages(private val core: Core, private val strings: Strings, private val trainA: Boolean, private val trainC: Boolean) {

    private fun ApplicationCall.lang() = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
    private fun ApplicationCall.user(): User? = principal<SessionPrincipal>()?.user

    fun routes(route: Route) = with(route) {
        get("/") {
            when {
                core.auth.setupNeeded() -> call.respondRedirect("/setup")
                call.user() == null -> call.respondRedirect("/login")
                else -> call.home(null, null)
            }
        }

        get("/setup") {
            if (!core.auth.setupNeeded()) return@get call.respondRedirect("/")
            call.credentialsPage(setup = true, error = null)
        }
        post("/setup") {
            val form = call.form() ?: return@post
            try {
                core.auth.createOwner(form["name"].orEmpty(), form["password"].orEmpty())
                call.signIn(form)
            } catch (e: DomainException) {
                call.credentialsPage(setup = true, error = e.code)
            }
        }

        // "Open dashboard" in the menu bar or tray: a single-use token, valid 60 s, opens the owner's
        // session on this computer (specs/plan-phase1-security.md).
        get("/admin") {
            val token = call.request.queryParameters["t"].orEmpty()
            val valid = core.adminTokens.use(token)
            // The first time there is no owner yet: setup (this computer only) comes first.
            if (valid && core.auth.setupNeeded()) return@get call.respondRedirect("/setup")
            val session = if (valid) core.auth.ownerSession() else null
            if (session == null) return@get call.credentialsPage(setup = false, error = "web.admin.expired", status = HttpStatusCode.Forbidden)
            call.response.cookies.append(
                Cookie(SESSION_COOKIE, session, path = "/", httpOnly = true, maxAge = 12 * 60 * 60, extensions = mapOf("SameSite" to "Strict")),
            )
            call.respondRedirect("/")
        }

        get("/login") { call.credentialsPage(setup = false, error = null) }
        post("/login") {
            val form = call.form() ?: return@post
            try {
                call.signIn(form)
            } catch (e: DomainException) {
                call.credentialsPage(setup = false, error = e.code, status = HttpStatusCode.Unauthorized)
            }
        }
        post("/logout") {
            call.form() ?: return@post
            call.principal<SessionPrincipal>()?.let { core.auth.signOut(it.token) }
            call.response.cookies.append(Cookie(SESSION_COOKIE, "", maxAge = 0, path = "/", httpOnly = true))
            call.respondRedirect("/login")
        }

        get("/lang") {
            val choice = call.request.queryParameters["set"].takeIf { Language.ofCode(it) != null } ?: ""
            call.response.cookies.append(
                Cookie(LANG_COOKIE, choice, maxAge = if (choice.isEmpty()) 0 else 60 * 60 * 24 * 365, path = "/", extensions = mapOf("SameSite" to "Lax")),
            )
            val back = call.request.queryParameters["back"]?.takeIf { it.startsWith("/") && !it.startsWith("//") } ?: "/"
            call.respondRedirect(back)
        }

        // Folder browsing and path suggestions for "Add a library": the owner on this computer only.
        get("/folders") {
            if (call.principal<SessionPrincipal>()?.admin != true) return@get call.respondText("", status = HttpStatusCode.Forbidden)
            val listing = withContext(Dispatchers.IO) { listFolders(call.request.queryParameters["path"].orEmpty(), shares = trainC) }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(ApiV1.json.encodeToString(FolderListing.serializer(), listing), ContentType.Application.Json)
        }

        post("/libraries") {
            val user = call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                val kind = kindOf(form["kind"]) ?: throw DomainException("library.error.kind", DomainException.Kind.BAD_REQUEST)
                val library = core.libraries.addLibrary(form["name"].orEmpty(), kind, listOf(form["folder"].orEmpty()))
                val result = core.libraries.scan(library.id)
                call.home(null, scannedText(call.lang(), result))
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
        // The server dashboard's "Add folder": the folder goes into the library of its kind (made when there is none yet).
        post("/libraries/folder") {
            val user = call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                val kind = kindOf(form["kind"]) ?: throw DomainException("library.error.kind", DomainException.Kind.BAD_REQUEST)
                val library = core.libraries.addFolder(kind, form["folder"].orEmpty())
                call.home(null, scannedText(call.lang(), core.libraries.scan(library.id)))
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
        post("/libraries/{id}/folder/remove") {
            val user = call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                core.libraries.removeFolder(call.parameters["id"]?.toLongOrNull() ?: -1, form["folder"].orEmpty())
                call.respondRedirect("/")
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
        // The library's own name; an empty one goes back to the kind's default name.
        post("/libraries/{id}/name") {
            val user = call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                core.libraries.renameLibrary(call.parameters["id"]?.toLongOrNull() ?: -1, form["name"].orEmpty().takeIf { it.isNotBlank() })
                call.respondRedirect("/")
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
        post("/libraries/{id}/scan") {
            val user = call.signedIn() ?: return@post
            call.form() ?: return@post
            val id = call.parameters["id"]?.toLongOrNull() ?: return@post call.home("library.error.notFound", null)
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                call.home(null, scannedText(call.lang(), core.libraries.scan(id)))
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }

        post("/libraries/{id}/remove") {
            val user = call.signedIn() ?: return@post
            call.form() ?: return@post
            try {
                if (!call.managesLibraries(user)) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                core.libraries.removeLibrary(call.parameters["id"]?.toLongOrNull() ?: -1)
                call.respondRedirect("/")
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }

        // "Locate Drive" (phase 2, train C): the administrator on this computer only.
        if (trainC) {
            get("/libraries/{id}/locate") {
                call.signedIn() ?: return@get
                if (call.principal<SessionPrincipal>()?.admin != true) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                val id = call.parameters["id"]?.toLongOrNull() ?: -1
                try {
                    val library = core.libraries.library(id)
                    val folder = call.request.queryParameters["n"]?.toIntOrNull()?.let(library.folders::getOrNull)
                    if (folder == null || folder !in core.libraries.missingFolders(library)) return@get call.respondRedirect("/")
                    call.locatePage(library, folder, null, null)
                } catch (e: DomainException) {
                    call.home(e.code, null)
                }
            }
            post("/libraries/{id}/locate") {
                call.signedIn() ?: return@post
                val form = call.form() ?: return@post
                if (call.principal<SessionPrincipal>()?.admin != true) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                val id = call.parameters["id"]?.toLongOrNull() ?: -1
                val from = form["from"].orEmpty()
                try {
                    val library = core.libraries.library(id)
                    val match = try {
                        core.libraries.locateFolder(id, from, form["folder"].orEmpty())
                    } catch (e: DomainException) {
                        if (from !in library.folders) throw e
                        return@post call.locatePage(library, from, e.code, null)
                    }
                    val scan = match.scan ?: return@post call.locatePage(library, from, null, match)
                    val lang = call.lang()
                    call.home(null, t(lang, "web.locate.done", mapOf("files" to match.files, "renamed" to match.renamed)) + " " + scannedText(lang, scan))
                } catch (e: DomainException) {
                    call.home(e.code, null)
                }
            }
        }

        // "Stop remote access" (phase 2, train D): the administrator on this computer only.
        if (core.remote != null) {
            post("/remote/stop") {
                call.signedIn() ?: return@post
                call.form() ?: return@post
                if (call.principal<SessionPrincipal>()?.admin != true) return@post call.home("auth.error.ownerOnly", null)
                core.remoteSwitch?.let { switch -> withContext(Dispatchers.IO) { switch.turnOff() } }
                call.respondRedirect("/")
            }
        }

        post("/server/name") {
            call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            if (call.principal<SessionPrincipal>()?.admin != true) return@post call.home("auth.error.ownerOnly", null)
            core.serverName.set(form["name"].orEmpty())
            call.home(null, t(call.lang(), "common.saved"))
        }

        post("/devices/pair") {
            call.signedIn() ?: return@post
            val form = call.form() ?: return@post
            if (call.principal<SessionPrincipal>()?.admin != true) return@post call.home("auth.error.ownerOnly", null)
            try {
                core.pairing.open(form["user"]?.toLongOrNull() ?: -1)
                call.respondRedirect("/devices/pin")
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
        get("/devices/pin") {
            call.signedIn() ?: return@get
            if (call.principal<SessionPrincipal>()?.admin != true) return@get call.home("auth.error.ownerOnly", null)
            call.pinPage()
        }
        get("/devices/pin/status") {
            call.signedIn() ?: return@get
            if (call.principal<SessionPrincipal>()?.admin != true) return@get call.respondText("{}", ContentType.Application.Json, HttpStatusCode.Forbidden)
            val w = core.pairing.current()
            val lang = call.lang()
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (w == null) {
                call.respondText("""{"open":false}""", ContentType.Application.Json)
            } else {
                val minutes = ((w.expires - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1
                val msg = ApiV1.json.encodeToString(kotlinx.serialization.serializer<String>(), t(lang, "web.devices.expires", mapOf("minutes" to minutes)))
                call.respondText("""{"open":true,"minutes":$minutes,"text":$msg}""", ContentType.Application.Json)
            }
        }
        post("/devices/cancel") {
            call.signedIn() ?: return@post
            call.form() ?: return@post
            if (call.principal<SessionPrincipal>()?.admin == true) core.pairing.close()
            call.respondRedirect("/")
        }
        post("/devices/{id}/revoke") {
            call.signedIn() ?: return@post
            call.form() ?: return@post
            try {
                if (call.principal<SessionPrincipal>()?.admin != true) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                core.auth.revokeDevice(call.parameters["id"]?.toLongOrNull() ?: -1)
                call.home(null, null)
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }

        get("/library/{id}") {
            call.signedIn() ?: return@get
            val id = call.parameters["id"]?.toLongOrNull()
            try {
                val library = core.libraries.library(id ?: -1)
                val items = core.access.visibleItems(call.user()!!, library)
                val lang = call.lang()
                call.page(libraryName(lang, library)) {
                    append("<p><a href=\"/\">← ").esc(t(lang, "web.libraries.heading")).append("</a></p>")
                    append("<h1>").esc(libraryName(lang, library)).append("</h1>")
                    if (items.isEmpty()) append("<p class=muted>").esc(t(lang, "web.library.empty")).append("</p>")
                    if (library.kind == LibraryKind.SHOWS) {
                        items.groupBy { it.series ?: it.title }.forEach { (series, episodes) ->
                            // G4: episodes use the compact list (not 100 repeated upright posters).
                            append("<h2>").esc(series).append("</h2><ul class=list>")
                            episodes.forEach { itemRow(lang, it) }
                            append("</ul>")
                        }
                    } else if (library.kind == LibraryKind.PHOTOS) {
                        append("<ul class=photos>")
                        items.filter { it.available }.forEach {
                            append("<li id=i${it.id}><a href=\"/watch/${it.id}\"><img loading=lazy src=\"/api/v1/items/${it.id}/image/poster?width=320\" alt=\"").esc(it.title).append("\">")
                            if (it.kind == ItemKind.VIDEO) append("<span class=play aria-hidden=true>▶</span>")
                            append("</a></li>")
                        }
                        append("</ul>")
                    } else if (library.kind == LibraryKind.MUSIC_VIDEOS) {
                        // G4: music videos use wide 16:9 artwork (never cropped to 2:3).
                        append("<ul class=\"posters wide\">")
                        items.forEach { posterCard(lang, it, wide = true) }
                        append("</ul>")
                    } else if (library.kind == LibraryKind.MOVIES) {
                        val episodes = items.filter { it.kind == ItemKind.EPISODE }
                        val others = items.filter { it.kind != ItemKind.EPISODE }
                        if (others.isNotEmpty()) {
                            append("<ul class=posters>")
                            others.forEach { posterCard(lang, it) }
                            append("</ul>")
                        }
                        episodes.groupBy { it.series ?: it.title }.forEach { (series, group) ->
                            append("<h2>").esc(series).append("</h2><ul class=list>")
                            group.forEach { itemRow(lang, it) }
                            append("</ul>")
                        }
                    } else {
                        append("<ul class=list>")
                        items.forEach { itemRow(lang, it) }
                        append("</ul>")
                    }
                }
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }

        get("/watch/{id}") {
            call.signedIn() ?: return@get
            try {
                val item = core.access.item(call.user()!!, call.parameters["id"]?.toLongOrNull() ?: -1)
                val lang = call.lang()
                val src = ApiV1.stream(item.id)
                if (item.kind == ItemKind.PHOTO) {
                    call.page(item.title) {
                        append("<p><a href=\"/library/${item.libraryId}#i${item.id}\">← ").esc(t(lang, "web.libraries.heading")).append("</a></p><h1>").esc(item.title).append("</h1>")
                        append("<img class=photo src=\"/api/v1/items/${item.id}/image/poster?width=1920\" alt=\"").esc(item.title).append("\">")
                    }
                    return@get
                }
                if (item.kind == ItemKind.DOCUMENT) {
                    call.page(item.title) {
                        append("<p><a href=\"/library/${item.libraryId}\">← ").esc(t(lang, "web.libraries.heading")).append("</a></p><h1>").esc(item.title).append("</h1>")
                        append("<p class=muted>").esc(item.container.uppercase()).append("</p>")
                        append("<p><a href=\"$src\">").esc(t(lang, "web.watch.download")).append("</a></p>")
                    }
                    return@get
                }
                // Back from a video among photos returns to its place in the grid.
                val place = if (item.kind == ItemKind.VIDEO) "#i${item.id}" else ""
                // Phase 2, train A: Skip intro, Skip recap and Next episode.
                val guide = if (!trainA || item.kind != ItemKind.EPISODE) null else {
                    val next = episodeAfter(core.libraries.items(item.libraryId), item)
                        ?.takeIf { runCatching { core.access.item(call.user()!!, it.id) }.isSuccess }
                    episodeGuide(
                        item, next?.let { it to displayTitle(lang, it) }, 0,
                        GuideTexts(
                            t(lang, "web.watch.skipIntro"), t(lang, "web.watch.skipRecap"),
                            t(lang, "web.watch.nextIn", mapOf("seconds" to "{seconds}")), t(lang, "web.watch.playNow"),
                            t(lang, "web.watch.watchCredits"), t(lang, "web.watch.stillWatching"), t(lang, "web.watch.keepWatching"),
                        ),
                    )
                }
                call.page(displayTitle(lang, item)) {
                    append("<p><a href=\"/library/${item.libraryId}$place\">← ").esc(t(lang, "web.libraries.heading")).append("</a></p>")
                    append("<h1>").esc(displayTitle(lang, item)).append("</h1>")
                    // The source is chosen by the script below: the file, or the server's HLS conversion.
                    append("<video controls autoplay preload=metadata data-src=\"$src\" ")
                    // A song has no picture of its own to play: its cover stands in.
                    if (item.kind == ItemKind.SONG) append("poster=\"/api/v1/items/${item.id}/image/poster?width=640\" ")
                    append("onerror=\"document.getElementById('unsupported').hidden=false\"></video>")
                    append("<p id=unsupported class=error hidden>").esc(t(lang, "web.watch.unsupported")).append("</p>")
                    append("<p><button id=start-over type=button class=secondary hidden>").esc(t(lang, "web.watch.startOver")).append("</button></p>")
                    append("<p class=muted><a href=\"$src\">").esc(t(lang, "web.watch.direct")).append("</a></p>")
                    append("<p id=plot></p>")
                    // Details and subtitles come from their plugins' APIs, when the server has them.
                    append("<script>").append(playerScript(item.id, playerMessages { t(lang, it) })).append("</script>")
                    if (guide != null) append(guide)
                }
            } catch (e: DomainException) {
                call.home(e.code, null)
            }
        }
    }

    // ---- Pages -----------------------------------------------------------------------------------

    /**
     * The owner. Where a paired device chooses who watches (viewing profiles), never through a
     * device: it could change a library the device may not see.
     */
    private fun ApplicationCall.managesLibraries(user: User): Boolean =
        user.owner && (core.deviceViewers == null || principal<SessionPrincipal>()?.deviceId == null)

    private suspend fun ApplicationCall.home(error: String?, notice: String?) {
        val user = user() ?: return respondRedirect("/login")
        val lang = lang()
        val libraries = core.access.visibleLibraries(user)
        val admin = principal<SessionPrincipal>()?.admin == true
        val devices = if (admin) core.auth.devices() else emptyList()
        val users = if (admin) core.auth.users() else emptyList()
        val unreadable = if (user.owner) libraries.associate { it.id to core.libraries.unreadableFolders(it) } else emptyMap()
        // Episodes in a film library show as separate films: the owner is told which kind groups them.
        val episodes = if (user.owner) {
            libraries.filter { it.kind == LibraryKind.MOVIES }.mapNotNull { library ->
                core.libraries.items(library.id).firstOrNull { NameParser.looksLikeEpisode(it.title) }?.let { library.id to it.title }
            }.toMap()
        } else {
            emptyMap()
        }
        val lost = if (trainC && admin) libraries.associate { it.id to core.libraries.missingFolders(it) } else emptyMap()
        page(t(lang, "web.libraries.heading")) {
            append("<h1 class=sr>").esc(t(lang, "web.libraries.heading")).append("</h1>")
            error?.let { append("<p class=error role=alert>").esc(t(lang, it)).append("</p>") }
            notice?.let { append("<p class=notice role=status>").esc(it).append("</p>") }
            if (user.owner) {
                core.dashboardNotices.mapNotNull { it(lang) }.forEach { item ->
                    append("<div class=\"notice-bar\" role=status><span>").esc(item.text).append("</span>")
                    val label = item.actionLabel
                    val path = item.actionPath
                    if (label != null && path != null) {
                        append("<a class=button href=\"").esc(path).append("\">").esc(label).append("</a>")
                    }
                    append("</div>")
                }
            }
            if (admin && core.remoteSwitch?.isOn == true) {
                append("<form method=post action=\"/remote/stop\" class=cant><b role=status>").esc(t(lang, "web.remote.on")).append("</b><div><button>")
                    .esc(t(lang, "web.remote.stop")).append("</button></div></form>")
            }
            // Phase 2, train B: a key that could not be moved into the secure store is still in its file.
            if (admin && core.secrets?.failed == true) append("<p class=error role=alert>").esc(t(lang, "web.keys.unprotected")).append("</p>")
            // The dashboard is a column of boxes, each with its icon and heading (owner, 2026-12-22).
            appearanceBox(lang, call = this@home)
            // Settings pages of other plugins, for the owner, each in the box it belongs to.
            val settings = if (user.owner) core.adminPages.toList() else emptyList()
            val network = settings.filter { it.first in NETWORK_PAGES }
            val backup = settings.firstOrNull { it.first == BACKUP_PAGE }
            if (admin) {
                serverBox(lang, network)
                devicesBox(lang, devices, users)
            }
            if (backup != null) backupBox(lang, backup.second, reset = admin)
            box("libraries", "libraries", t(lang, "web.libraries.heading")) {
                if (user.owner) {
                    // The six libraries (owner, 2026-12-14): all of them, whether or not they hold a folder.
                    append("<ul class=cards>")
                    KIND_ORDER.forEach { kind ->
                        librarySection(lang, kind, libraries.filter { it.kind == kind }, admin, unreadable, episodes, lost)
                    }
                    append("</ul>")
                    if (trainC) append("<p class=muted>").esc(t(lang, "web.library.shares")).append("</p>")
                } else {
                    // Everyone else sees a library only once it has a file to show.
                    val shown = libraries.filter { it.itemCount > 0 }
                    if (shown.isEmpty()) append("<p class=muted>").esc(t(lang, "web.libraries.empty")).append("</p>")
                    append("<ul class=cards>")
                    shown.forEach { library ->
                        append("<li class=card><a class=title href=\"/library/${library.id}\">").esc(libraryName(lang, library)).append("</a>")
                        append("<span class=muted>").esc(t(lang, kindKey(library.kind))).append(" · ").esc(t(lang, countKey(library.kind), mapOf("count" to library.itemCount))).append("</span></li>")
                    }
                    append("</ul>")
                }
            }
            // Pages of other plugins: the owner's remaining settings pages, then those for everyone signed in
            // (shown only when applicable to their libraries).
            val more = settings.filter { it.first !in NETWORK_PAGES && it.first != BACKUP_PAGE }.sortedBy { if (it.second == "/plugins/users") 0 else 1 } +
                core.pages.filter { it.visible(libraries) }.map { it.labelKey to it.path }
            if (more.isNotEmpty()) {
                box("more", "more", t(lang, if (user.owner) "web.more.heading" else "web.pages.heading")) {
                    more.forEach { (label, path) -> linkRow(lang, label, path) }
                }
            }
        }
    }

    /** One box of the dashboard: an icon, a heading and its rows. */
    private fun StringBuilder.box(id: String, icon: String, title: String, body: StringBuilder.() -> Unit) {
        append("<section class=box id=box-$id><h2>").append(icon(icon)).esc(title).append("</h2>")
        body()
        append("</section>")
    }

    /** A row of a box: the label on the left, the control on the right. */
    private fun StringBuilder.row(label: String, hint: String? = null, control: StringBuilder.() -> Unit) {
        append("<div class=row><div class=label><span>").esc(label).append("</span>")
        hint?.let { append("<span class=muted>").esc(it).append("</span>") }
        append("</div><div class=ctl>")
        control()
        append("</div></div>")
    }

    /** A row that opens another page. */
    private fun StringBuilder.linkRow(lang: Language, labelKey: String, path: String) = row(t(lang, labelKey)) {
        append("<a class=button href=\"").esc(path).append("\" aria-label=\"").esc(t(lang, labelKey)).append("\">").esc(t(lang, "common.open")).append("</a>")
    }

    /** Language and Theme, each a drop-down: also on the sign-in pages, before anyone is signed in. */
    private fun StringBuilder.appearanceBox(lang: Language, call: ApplicationCall) = box("appearance", "appearance", t(lang, "web.appearance")) {
        val back = call.request.local.uri.takeIf { it.startsWith("/") } ?: "/"
        val choice = call.request.cookies[LANG_COOKIE].orEmpty()
        row(t(lang, "common.language")) {
            append("<form method=get action=\"/lang\"><input type=hidden name=back value=\"").esc(back).append("\">")
            append("<select name=set onchange=\"this.form.submit()\" aria-label=\"").esc(t(lang, "common.language")).append("\">")
            listOf("" to "common.language.system", "en" to "common.language.english", "hi" to "common.language.hindi").forEach { (code, key) ->
                append("<option value=\"$code\"").append(if (code == choice) " selected" else "").append(">").esc(t(lang, key)).append("</option>")
            }
            append("</select><noscript><button class=secondary>").esc(t(lang, "common.save")).append("</button></noscript></form>")
        }
        // Theme (suite rule): three choices, applied at once and kept in this browser.
        row(t(lang, "common.theme.title")) {
            append("<select name=theme aria-label=\"").esc(t(lang, "common.theme.title")).append("\">")
            listOf("system" to "common.theme.system", "light" to "common.theme.light", "dark" to "common.theme.dark").forEach { (value, key) ->
                append("<option value=$value>").esc(t(lang, key)).append("</option>")
            }
            append("</select><script>").append(THEME_SCRIPT).append("</script>")
        }
    }

    /** The server's name, and network and remote access. */
    private fun StringBuilder.serverBox(lang: Language, network: List<Pair<String, String>>) = box("server", "server", t(lang, "web.server.box")) {
        row(t(lang, "web.server.name"), t(lang, "web.server.nameHelp")) {
            append("<form method=post action=\"/server/name\">")
            append("<input name=name maxlength=${com.ks.streamflix.server.domain.ServerName.MAX_LENGTH} aria-label=\"").esc(t(lang, "web.server.name"))
            append("\" value=\"").esc(core.serverName.current).append("\"><button class=secondary>").esc(t(lang, "common.save")).append("</button></form>")
        }
        if (network.isNotEmpty()) {
            append("<h3>").esc(t(lang, "web.network")).append("</h3>")
            network.forEach { (label, path) -> linkRow(lang, label, path) }
        }
    }

    /** Backup and restore, and "Choose what to clear", which opens the backup plugin's preview page. */
    private fun StringBuilder.backupBox(lang: Language, path: String, reset: Boolean) = box("backup", "backup", t(lang, "web.backup.heading")) {
        linkRow(lang, "web.backup.row", path)
        if (reset) {
            row(t(lang, "web.reset.row")) {
                append("<form method=get action=\"$CLEAR_PAGE\"><select name=what required aria-label=\"").esc(t(lang, "web.reset.choose")).append("\">")
                append("<option value=\"\">").esc(t(lang, "web.reset.choose")).append("</option>")
                listOf("devices", "profiles", "server").forEach { append("<option value=$it>").esc(t(lang, "web.reset.$it")).append("</option>") }
                append("</select><button class=secondary>").esc(t(lang, "web.reset.continue")).append("</button></form>")
            }
        }
    }

    /** One of the six libraries on the server dashboard: its name, its folders (each can be removed), its rename form, and Add folder. */
    private fun StringBuilder.librarySection(
        lang: Language,
        kind: LibraryKind,
        ofKind: List<Library>,
        admin: Boolean,
        unreadable: Map<Long, List<String>>,
        episodes: Map<Long, String>,
        lost: Map<Long, List<String>>,
    ) {
        val id = kindId(kind)
        val first = ofKind.firstOrNull()
        append("<li class=card id=\"library-$id\">")
        val name = first?.let { libraryName(lang, it) } ?: t(lang, kindKey(kind))
        if (first != null && first.itemCount > 0) append("<a class=title href=\"/library/${first.id}\">").esc(name).append("</a>")
        else append("<b class=title>").esc(name).append("</b>")
        append("<span class=muted>").esc(t(lang, kindKey(kind))).append(" · ")
            .esc(t(lang, countKey(kind), mapOf("count" to ofKind.sumOf { it.itemCount }))).append("</span>")
        if (ofKind.none { it.folders.isNotEmpty() }) append("<span class=muted>").esc(t(lang, "web.library.unused")).append("</span>")
        ofKind.forEach { library ->
            // An older server may have several libraries of one kind; each keeps its own name and folders.
            if (ofKind.size > 1) append("<b>").esc(libraryName(lang, library)).append("</b>")
            if (library.folders.isNotEmpty()) {
                append("<ul class=list>")
                library.folders.forEach { folder ->
                    append("<li><code>").esc(folder).append("</code>")
                    val confirm = ApiV1.json.encodeToString(kotlinx.serialization.serializer<String>(), t(lang, "web.library.removeFolderConfirm", mapOf("folder" to folder)))
                    append("<form method=post action=\"/libraries/${library.id}/folder/remove\" onsubmit=\"return confirm(").esc(confirm).append(")\">")
                    append("<input type=hidden name=folder value=\"").esc(folder).append("\"><button class=ghost>").esc(t(lang, "common.remove")).append("</button></form></li>")
                }
                append("</ul>")
            }
            unreadable[library.id]?.takeIf { it.isNotEmpty() }?.let {
                append("<div class=cant role=alert><b class=error>").esc(t(lang, "web.library.unreadableTitle")).append("</b>")
                it.take(3).forEach { path -> append("<code>").esc(path).append("</code>") }
                if (it.size > 3) append("<code>…</code>")
                append("<span class=muted>").esc(t(lang, "web.library.unreadableHelp")).append("</span></div>")
            }
            episodes[library.id]?.let { episode ->
                append("<span class=muted>").esc(t(lang, "web.library.episodesHint", mapOf("name" to episode))).append("</span>")
            }
            lost[library.id]?.forEach { folder ->
                append("<div class=cant role=alert><b class=error>").esc(t(lang, "web.locate.missing")).append("</b><code>").esc(folder).append("</code>")
                append("<a href=\"/libraries/${library.id}/locate?n=${library.folders.indexOf(folder)}\">").esc(t(lang, "web.locate.title")).append("…</a></div>")
            }
            // The library's own name: empty means the kind's default.
            append("<details class=rename><summary>").esc(t(lang, "web.library.rename")).append("</summary><form method=post action=\"/libraries/${library.id}/name\" class=stack>")
            field(
                t(lang, "web.library.displayName"),
                "<input name=name maxlength=$LIBRARY_DISPLAY_NAME_MAX value=\"${escaped(library.displayName.orEmpty())}\" placeholder=\"${escaped(t(lang, kindKey(kind)))}\">",
            )
            append("<span class=muted>").esc(t(lang, "web.library.displayNameHint", mapOf("name" to t(lang, kindKey(kind))))).append("</span>")
            append("<button class=secondary>").esc(t(lang, "common.save")).append("</button></form></details>")
            if (library.folders.isNotEmpty()) {
                append("<form method=post action=\"/libraries/${library.id}/scan\"><button class=secondary>").esc(t(lang, "web.library.scan")).append("</button></form>")
            }
        }
        val example = if (System.getProperty("os.name").startsWith("Windows")) "D:\\Movies" else "/Users/me/Movies"
        append("<form method=post action=\"/libraries/folder\" class=stack><input type=hidden name=kind value=\"$id\">")
        field(t(lang, "web.library.folder"), "<input name=folder id=\"folder-$id\" required list=\"folder-list-$id\" autocomplete=off spellcheck=false placeholder=\"${escaped(example)}\">")
        if (admin) folderBrowser(lang, "-$id")
        append("<button>").esc(t(lang, "web.library.addFolder")).append("</button></form>")
        append("</li>")
    }

    /** Where is [folder] of [library] now? With [refused], the folder tried did not match. */
    private suspend fun ApplicationCall.locatePage(library: Library, folder: String, error: String?, refused: FolderMatch?) {
        val lang = lang()
        val suggested = core.libraries.suggestedFolders(library.id, folder).take(10)
        val status = if (error != null || refused != null) HttpStatusCode.Conflict else HttpStatusCode.OK
        page(t(lang, "web.locate.title"), status) {
            append("<h1>").esc(t(lang, "web.locate.title")).append(": ").esc(libraryName(lang, library)).append("</h1>")
            error?.let { append("<p class=error role=alert>").esc(t(lang, it)).append("</p>") }
            refused?.let {
                append("<div class=cant role=alert><b class=error>").esc(t(lang, "web.locate.refused", mapOf("missing" to it.notFound.size, "files" to it.files))).append("</b>")
                it.notFound.take(10).forEach { path -> append("<code>").esc(path).append("</code>") }
                if (it.notFound.size > 10) append("<code>…</code>")
                append("</div>")
            }
            append("<p>").esc(t(lang, "web.locate.intro", mapOf("folder" to folder))).append("</p>")
            append("<form method=post action=\"/libraries/${library.id}/locate\" class=stack><input type=hidden name=from value=\"").esc(folder).append("\">")
            val value = suggested.singleOrNull().orEmpty()
            field(t(lang, "web.library.folder"), "<input name=folder id=folder required list=folder-list autocomplete=off spellcheck=false value=\"${escaped(value)}\">")
            if (suggested.size > 1) {
                append("<p class=muted>").esc(t(lang, "web.locate.suggested")).append("</p>")
                suggested.forEach { append("<code>").esc(it).append("</code>") }
            }
            folderBrowser(lang)
            append("<p class=muted>").esc(t(lang, "web.library.shares")).append("</p>")
            append("<button>").esc(t(lang, "web.locate.submit")).append("</button></form>")
            append("<p><a href=\"/\">").esc(t(lang, "web.libraries.heading")).append("</a></p>")
        }
    }

    /** Paired devices, one row each, and "Pair a new device" as the last row (specs/plan-phase1-security.md). */
    private fun StringBuilder.devicesBox(lang: Language, devices: List<com.ks.streamflix.api.Device>, users: List<User>) =
        box("devices", "devices", t(lang, "web.devices.heading")) {
            if (devices.isEmpty()) append("<p class=muted>").esc(t(lang, "web.devices.empty")).append("</p>")
            devices.forEach { d ->
                append("<div class=\"row device\"><div class=label>").append(icon("device")).append("<div><b>").esc(d.name).append("</b>")
                append("<span class=muted>").esc(t(lang, "web.devices.of", mapOf("user" to d.userName))).append("</span></div></div><div class=ctl>")
                // Pages of other plugins about this device, such as its offline downloads.
                core.devicePages.forEach { page ->
                    append("<a class=button href=\"").esc(page.pathFor(d.id)).append("\">").esc(t(lang, page.labelKey)).append("</a>")
                }
                append("<form method=post action=\"/devices/${d.id}/revoke\"><button class=ghost>").esc(t(lang, "web.devices.revoke")).append("</button></form></div></div>")
            }
            row(t(lang, "web.devices.newFor"), t(lang, "web.devices.pairHint")) {
                append("<form method=post action=\"/devices/pair\"><select name=user aria-label=\"").esc(t(lang, "web.devices.newFor")).append("\">")
                users.forEach { append("<option value=${it.id}>").esc(it.name).append("</option>") }
                append("</select><button>").esc(t(lang, "web.devices.pairShort")).append("</button></form>")
            }
        }

    /**
     * Suggestions while a path is typed, and "Browse": the server computer's folders, from `/folders`.
     * Names are only ever set as text.
     */
    private fun StringBuilder.folderBrowser(lang: Language, key: String = "") {
        fun js(key: String) = ApiV1.json.encodeToString(kotlinx.serialization.serializer<String>(), t(lang, key)).replace("</", "<\\/")
        append("<datalist id=\"folder-list$key\"></datalist><div><button type=button class=secondary id=\"browse$key\">").esc(t(lang, "web.folder.browse")).append("</button></div>")
        append("<div id=\"browser$key\" class=browser hidden></div><script>(()=>{")
        append("const input=document.getElementById('folder$key'),list=document.getElementById('folder-list$key'),box=document.getElementById('browser$key');")
        append("const T={up:${js("web.folder.up")},empty:${js("web.folder.empty")},denied:${js("library.error.noAccess")}${if (trainC) ",share:${js("web.folder.share")}" else ""}};")
        append("const get=async p=>{const r=await fetch('/folders?path='+encodeURIComponent(p));if(!r.ok)throw new Error(r.status);return r.json()};")
        append("let timer,last=0;input.addEventListener('input',()=>{clearTimeout(timer);timer=setTimeout(async()=>{const n=++last;try{const d=await get(input.value);if(n!==last)return;")
        append("list.replaceChildren(...d.folders.map(f=>{const o=document.createElement('option');o.value=f.path;return o}))}catch(e){}},250)});")
        append("const row=(text,act,cls)=>{const b=document.createElement('button');b.type='button';b.className=cls||'ghost';b.textContent=text;b.onclick=act;return b};")
        append("const note=(text,cls)=>{const p=document.createElement('p');p.className=cls;p.textContent=text;return p};")
        append("const show=async p=>{let d;try{d=await get(p)}catch(e){return}input.value=d.path;const parts=[note(d.path,'muted')];")
        append("if(d.parent)parts.push(row('\u2191 '+T.up,()=>show(d.parent),'secondary'));d.roots.filter(r=>r!==d.path&&d.roots.length>1).forEach(r=>parts.push(row(r,()=>show(r),'secondary')));")
        append("if(d.denied)parts.push(note(T.denied,'error'));else if(!d.folders.length)parts.push(note(T.empty,'muted'));")
        if (trainC) append("if(d.share)parts.push(note(T.share,'muted'));")
        append("d.folders.forEach(f=>parts.push(row(f.name,()=>show(f.path))));box.replaceChildren(...parts);box.hidden=false};")
        append("document.getElementById('browse$key').onclick=()=>{if(box.hidden)show(input.value);else box.hidden=true}})()</script>")
    }

    /** The open pairing window: its PIN in large digits, until it pairs, expires or fails 3 times. */
    private suspend fun ApplicationCall.pinPage() {
        val lang = lang()
        val w = core.pairing.current()
        val who = w?.let { runCatching { core.auth.user(it.userId).name }.getOrDefault("") }.orEmpty()
        page(t(lang, "web.devices.pair")) {
            append("<div class=narrow><h1>").esc(t(lang, "web.devices.pair")).append("</h1>")
            if (w == null) {
                append("<p class=notice role=status>").esc(t(lang, "web.devices.closed")).append("</p>")
            } else {
                append("<p>").esc(t(lang, "web.devices.enterPin", mapOf("user" to who))).append("</p>")
                append("<p style=\"font-size:3rem;letter-spacing:.4em;font-weight:700\" aria-label=\"PIN\">").esc(w.pin).append("</p>")
                val minutes = ((w.expires - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1
                append("<p id=pin-exp class=muted>").esc(t(lang, "web.devices.expires", mapOf("minutes" to minutes))).append("</p>")
                // Lightweight JSON poll every 3 s so the page updates cleanly without blinking.
                append("<script>(()=>{const e=document.getElementById('pin-exp');const t=setInterval(async()=>{try{const r=await fetch('/devices/pin/status',{cache:'no-store'});if(!r.ok)return;const d=await r.json();if(!d.open){clearInterval(t);location.replace('/')}else if(e&&d.text)e.textContent=d.text}catch(_){}},3000)})()</script>")
                append("<form method=post action=\"/devices/cancel\"><button class=ghost>").esc(t(lang, "common.cancel")).append("</button></form>")
            }
            append("<p><a href=\"/\">").esc(t(lang, "web.libraries.heading")).append("</a></p></div>")
        }
    }

    private suspend fun ApplicationCall.credentialsPage(setup: Boolean, error: String?, status: HttpStatusCode = HttpStatusCode.OK) {
        val lang = lang()
        val heading = t(lang, if (setup) "web.setup.heading" else "web.login.heading")
        page(heading, status, signedIn = false) {
            append("<div class=narrow><h1>").esc(heading).append("</h1>")
            if (setup) append("<p class=muted>").esc(t(lang, "web.setup.intro")).append("</p>")
            error?.let { append("<p class=error role=alert>").esc(t(lang, it)).append("</p>") }
            append("<form method=post action=\"${if (setup) "/setup" else "/login"}\" class=stack>")
            field(t(lang, "web.field.name"), "<input name=name required maxlength=64 autocomplete=username autofocus>")
            field(
                t(lang, "web.field.password"),
                "<input name=password type=password required ${if (setup) "minlength=8 autocomplete=new-password" else "autocomplete=current-password"}>",
            )
            append("<button>").esc(t(lang, if (setup) "web.setup.submit" else "web.login.submit")).append("</button></form>")
            appearanceBox(lang, call = this@credentialsPage)
            append("</div>")
        }
    }

    private suspend fun ApplicationCall.page(
        title: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        signedIn: Boolean = true,
        body: StringBuilder.() -> Unit,
    ) {
        val lang = lang()
        // A DEV server's pages say so (specs/dev-variant.md).
        val brand = if (core.info().dev) "Griha Hub DEV" else "Griha Hub"
        val html = StringBuilder()
        html.append("<!doctype html><html lang=${lang.code}><head><meta charset=utf-8>")
            .append("<meta name=viewport content=\"width=device-width, initial-scale=1\">")
            .append("<title>").esc(title).append(" · $brand</title><script>").append(THEME_APPLY).append("</script><style>").append(CSS).append("</style></head><body>")
            .append("<header><a class=brand href=\"/\">$brand</a><nav>")
        if (signedIn && user() != null) {
            html.append("<form method=post action=\"/logout\"><button class=ghost>").esc(t(lang, "web.signOut")).append("</button></form>")
        }
        html.append("</nav></header><main>")
        html.body()
        html.append("</main></body></html>")
        response.header("X-Content-Type-Options", "nosniff")
        response.header("Content-Security-Policy", "default-src 'self'; img-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; media-src 'self'; connect-src 'self'")
        respondText(withCsrf(html.toString()), ContentType.Text.Html.withParameter("charset", "utf-8"), status)
    }

    private fun StringBuilder.field(label: String, input: String) {
        append("<label><span>").esc(label).append("</span>").append(input).append("</label>")
    }

    private fun StringBuilder.posterCard(lang: Language, item: Item, wide: Boolean = false) {
        val kind = if (wide) "backdrop" else "poster"
        val width = if (wide) 360 else 280
        append("<li><a class=poster href=\"/watch/${item.id}\"><div class=art><img alt=\"\" loading=lazy src=\"/api/v1/items/${item.id}/image/$kind?width=$width\" onerror=\"this.remove()\"></div>")
        append("<span class=ptitle>").esc(displayTitle(lang, item)).append("</span>")
        append("<span class=muted>").esc(if (item.available) item.container.uppercase() else t(lang, "web.item.unavailable")).append("</span></a></li>")
    }

    private fun StringBuilder.itemRow(lang: Language, item: Item) {
        // The poster, when a metadata plugin has one (the image is hidden when there is none).
        append("<li><a class=item href=\"/watch/${item.id}\"><img class=thumb alt=\"\" loading=lazy src=\"/api/v1/items/${item.id}/image/poster?width=160\" onerror=\"this.remove()\">")
            .esc(displayTitle(lang, item)).append("</a>")
        append("<span class=muted>").esc(if (item.available) item.container.uppercase() else t(lang, "web.item.unavailable")).append("</span></li>")
    }

    /** The name shown for a library: the owner's own, else its kind's default in the page's language ("Series" for shows). */
    private fun libraryName(lang: Language, library: Library): String = library.displayName ?: t(lang, kindKey(library.kind))

    /** The kind as a form sends it (the kind's API ID), or null for any other. */
    private fun kindOf(id: String?): LibraryKind? = KIND_ORDER.firstOrNull { kindId(it) == id }

    private fun kindId(kind: LibraryKind) = when (kind) {
        LibraryKind.MOVIES -> "movies"
        LibraryKind.SHOWS -> "shows"
        LibraryKind.SONGS -> "songs"
        LibraryKind.MUSIC_VIDEOS -> "musicVideos"
        LibraryKind.PHOTOS -> "photos"
        LibraryKind.DOCUMENTS -> "documents"
    }

    /** How a library's card names its kind. */
    private fun kindKey(kind: LibraryKind) = when (kind) {
        LibraryKind.MOVIES -> "web.library.kind.movies"
        LibraryKind.SHOWS -> "web.library.kind.shows"
        LibraryKind.PHOTOS -> "web.library.kind.photos"
        LibraryKind.SONGS -> "web.library.kind.songs"
        LibraryKind.MUSIC_VIDEOS -> "web.library.kind.musicVideos"
        LibraryKind.DOCUMENTS -> "web.library.kind.documents"
    }

    /** How a library's card counts what it holds. */
    private fun countKey(kind: LibraryKind) = when (kind) {
        LibraryKind.MOVIES, LibraryKind.SHOWS, LibraryKind.MUSIC_VIDEOS -> "web.libraries.items"
        LibraryKind.PHOTOS -> "web.libraries.photos"
        LibraryKind.SONGS -> "web.libraries.songs"
        LibraryKind.DOCUMENTS -> "web.libraries.files"
    }

    private fun displayTitle(lang: Language, item: Item): String = when (item.kind) {
        ItemKind.MOVIE -> item.year?.let { "${item.title} ($it)" } ?: item.title
        ItemKind.EPISODE -> {
            if (item.season == null && item.episode == null) item.title
            else {
                val code = t(lang, "web.episode", mapOf("season" to (item.season ?: 0).toString(), "episode" to (item.episode ?: 0).toString()))
                "$code · ${item.title}"
            }
        }
        ItemKind.PHOTO, ItemKind.VIDEO, ItemKind.SONG, ItemKind.MUSIC_VIDEO, ItemKind.DOCUMENT -> item.title
    }

    private fun scannedText(lang: Language, r: com.ks.streamflix.api.ScanResult): String {
        val text = t(lang, "web.library.scanned", mapOf("added" to r.added, "updated" to r.updated, "removed" to r.removed))
        val missing = if (r.missingFolders.isEmpty()) "" else " " + t(lang, "web.library.missingFolders", mapOf("folders" to r.missingFolders.joinToString(", ")))
        val denied = if (r.unreadableFolders.isEmpty()) "" else " " + unreadableText(lang, r.unreadableFolders)
        return text + missing + denied
    }

    /** What could not be opened, the first few by name, and what to do about it. */
    private fun unreadableText(lang: Language, folders: List<String>): String {
        val named = folders.take(3).joinToString(", ") + if (folders.size > 3) ", …" else ""
        return t(lang, "web.library.unreadableTitle") + " " + named + ". " + t(lang, "web.library.unreadableHelp")
    }

    // ---- Helpers ---------------------------------------------------------------------------------

    private fun t(lang: Language, key: String, params: Map<String, Any> = emptyMap()) = strings.get(lang, key, params)

    private suspend fun ApplicationCall.signedIn(): User? = user() ?: run { respondRedirect("/login"); null }

    /**
     * The posted form, or null after refusing a post from another site: the session cookie is
     * SameSite=Strict, every form carries the CSRF token, and the Origin, when sent, is this server.
     */
    private suspend fun ApplicationCall.form(): Parameters? = postedForm()

    private suspend fun ApplicationCall.signIn(form: Parameters) {
        val (token, _) = core.auth.signIn(form["name"].orEmpty(), form["password"].orEmpty(), request.origin.remoteAddress)
        response.cookies.append(
            Cookie(
                SESSION_COOKIE, token, path = "/", httpOnly = true, maxAge = 30 * 24 * 60 * 60,
                extensions = mapOf("SameSite" to "Strict"),
            ),
        )
        respondRedirect("/")
    }
}

private fun escaped(s: String): String = StringBuilder().esc(s).toString()

private fun StringBuilder.esc(s: String): StringBuilder {
    s.forEach {
        when (it) {
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '&' -> append("&amp;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(it)
        }
    }
    return this
}

/**
 * The theme choice in the browser: the same three stored values as ks-utility's theme (`system`,
 * `light`, `dark`), kept in this browser. The server does not serve ks-utility's TypeScript, so
 * this follows `prefers-color-scheme` itself, in CSS, while the choice is `system`.
 */
/** The settings pages, by label key, that the Server box lists under "Network and remote access". */
private val NETWORK_PAGES = setOf("netadmin.title", "remote.title", "browser.title")
/** The backup plugin's page (label key), and its "Choose what to clear" preview page. */
private const val BACKUP_PAGE = "backup.title"
private const val CLEAR_PAGE = "/plugins/backup/clear"

/** The boxes' and rows' icons: simple line drawings of our own. */
private fun icon(name: String): String = "<svg class=ic viewBox=\"0 0 24 24\" aria-hidden=true><path d=\"" + when (name) {
    "appearance" -> "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18zM12 3v18M12 8h7M12 12h9M12 16h7"
    "server" -> "M4 4h16v7H4zM4 13h16v7H4zM8 7.5h.01M8 16.5h.01"
    "devices" -> "M3 5h13v10H3zM7 19h6M18 9h3v11h-3z"
    "device" -> "M7 3h10v18H7zM11 18h2"
    "backup" -> "M4 7c0-2 16-2 16 0s-16 2-16 0v10c0 2 16 2 16 0V7M4 12c0 2 16 2 16 0"
    "libraries" -> "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"
    else -> "M5 12h.01M12 12h.01M19 12h.01"
} + "\"/></svg>"

/** The six library kinds, in the order the dashboard lists them. */
private val KIND_ORDER = listOf(LibraryKind.MOVIES, LibraryKind.SHOWS, LibraryKind.SONGS, LibraryKind.MUSIC_VIDEOS, LibraryKind.PHOTOS, LibraryKind.DOCUMENTS)

private const val THEME_KEY = "theme"
private const val THEME_APPLY =
    "(()=>{try{var m=localStorage.getItem('$THEME_KEY');if(m==='light'||m==='dark')document.documentElement.dataset.theme=m}catch(e){}})()"
private const val THEME_SCRIPT =
    "(()=>{var r=document.documentElement,k='$THEME_KEY',m='system';try{m=localStorage.getItem(k)||'system'}catch(e){}" +
        "if(m!=='light'&&m!=='dark')m='system';var s=document.querySelector('select[name=theme]');s.value=m;" +
        "s.onchange=()=>{try{localStorage.setItem(k,s.value)}catch(e){}if(s.value==='system')delete r.dataset.theme;else r.dataset.theme=s.value}})()"

private const val DARK_VARS = "--bg:#101318;--fg:#f1f5f9;--muted:#94a3b8;--card:#1a1f28;--border:#2b3342;" +
    "--primary:#e2e8f0;--primary-fg:#0f172a;--secondary:#232a36;--ring:#38bdf8;--error:#f87171;--notice:#4ade80"

/** In the style of shadcn/ui (MIT): neutral zinc colours, light and dark, thin borders, clear focus. */
private val CSS = """
:root{--bg:#fff;--fg:#09090b;--muted:#71717a;--card:#fff;--border:#e4e4e7;--primary:#18181b;--primary-fg:#fafafa;
--secondary:#f4f4f5;--ring:#a1a1aa;--error:#dc2626;--notice:#16a34a;--radius:.625rem;color-scheme:light dark}
:root[data-theme=light]{color-scheme:light}
@media(prefers-color-scheme:dark){:root:not([data-theme=light]){$DARK_VARS}}
:root[data-theme=dark]{$DARK_VARS;color-scheme:dark}
.box{border:1px solid var(--border);border-radius:16px;background:var(--card);padding:.9rem 1.1rem;margin:0 0 14px}
.box h2{display:flex;align-items:center;gap:.55rem;margin:0 0 .4rem;font-size:1.05rem}.box h3{font-size:13px;font-weight:600;color:var(--muted);margin:0;padding:10px 0 2px;border-top:1px solid var(--border)}
.ic{width:20px;height:20px;flex:0 0 auto;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.row{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:.5rem 1rem;padding:10px 0;border-top:1px solid var(--border)}
.box h2+.row,.box h2+p+.row,.box h3+.row{border-top:0}.row .label{display:grid;gap:.1rem;font-weight:500;flex:1 1 9rem;min-width:0;overflow-wrap:anywhere}
.row .label .muted{font-weight:400}.row.device .label{display:flex;align-items:center;gap:.7rem}.row.device .label div{display:grid;min-width:0}
.ctl{display:flex;flex-wrap:wrap;align-items:center;justify-content:flex-end;gap:.5rem;margin-left:auto;max-width:100%}
.ctl form{display:flex;flex-wrap:wrap;justify-content:flex-end;gap:.5rem;max-width:100%}.ctl select,.ctl input{max-width:100%;min-width:0}
a.button{display:inline-flex;align-items:center;height:2.25rem;padding:0 1rem;border-radius:calc(var(--radius) - 2px);background:var(--secondary);text-decoration:none;font-weight:500}
.sr{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);margin:0}.rename summary{cursor:pointer;font-size:13px;color:var(--muted)}.rename form{margin-top:.5rem}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:15px/1.5 ui-sans-serif,system-ui,-apple-system,"Segoe UI",
"Noto Sans Devanagari",sans-serif}a{color:inherit}header{display:flex;align-items:center;justify-content:space-between;gap:1rem;
padding:.75rem 1.5rem;border-bottom:1px solid var(--border)}nav{display:flex;align-items:center;gap:.25rem;flex-wrap:wrap}
.brand{font-weight:600;text-decoration:none}main{max-width:960px;margin:0 auto;
padding:1.5rem}h1{font-size:1.6rem;letter-spacing:-.02em;margin:.5rem 0 1rem}h2{font-size:1.1rem;margin:1.75rem 0 .75rem}
.muted{color:var(--muted);font-size:13px}.error{color:var(--error)}.notice{color:var(--notice)}.notice-bar{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:.5rem 1rem;padding:.7rem 1rem;margin:0 0 14px;border:1px solid var(--border);border-radius:12px;background:var(--card)}.narrow{max-width:380px;margin:3rem auto}.narrow .box{margin-top:2rem}
.stack{display:grid;gap:.9rem;max-width:420px}label{display:grid;gap:.35rem;font-size:14px;font-weight:500}
input,select{height:2.25rem;padding:0 .75rem;border:1px solid var(--border);border-radius:calc(var(--radius) - 2px);
background:transparent;color:inherit;font:inherit}button{height:2.25rem;padding:0 1rem;border:0;border-radius:calc(var(--radius) - 2px);
background:var(--primary);color:var(--primary-fg);font:inherit;font-weight:500;cursor:pointer}button.secondary{background:var(--secondary);
color:var(--fg)}button.ghost{background:transparent;color:var(--fg)}button:hover{opacity:.9}
:focus-visible{outline:2px solid var(--ring);outline-offset:2px}.cards{list-style:none;padding:0;margin:.25rem 0 0;display:grid;gap:14px;
grid-template-columns:repeat(auto-fill,minmax(min(100%,270px),1fr))}.card{min-width:0;overflow-wrap:anywhere;display:grid;grid-template-columns:minmax(0,1fr);gap:.35rem;padding:1rem;border:1px solid var(--border);
border-radius:14px;background:var(--card);box-shadow:0 1px 2px rgb(0 0 0/.05)}.photos{list-style:none;padding:0;display:grid;gap:.75rem;grid-template-columns:repeat(auto-fill,minmax(160px,1fr))}.photos li{position:relative}.photos .play{position:absolute;right:.5rem;bottom:.5rem;background:#000a;color:#fff;border-radius:6px;padding:0 .5rem;font-size:13px;pointer-events:none}.photos img{width:100%;aspect-ratio:1;object-fit:cover;border-radius:14px;display:block}.posters{list-style:none;padding:0;margin:0;display:grid;gap:1.1rem .9rem;grid-template-columns:repeat(auto-fill,minmax(144px,1fr))}.posters.wide{grid-template-columns:repeat(auto-fill,minmax(220px,1fr))}.posters.wide .poster .art{aspect-ratio:16/9}.poster{display:grid;gap:.3rem;text-decoration:none}.poster .art{width:100%;aspect-ratio:2/3;border-radius:12px;overflow:hidden;background:var(--secondary);transition:transform .12s ease,box-shadow .12s ease}.poster:hover .art,.poster:focus-visible .art{transform:scale(1.03);box-shadow:0 0 0 2px var(--primary)}.poster img{width:100%;height:100%;object-fit:cover;display:block}.poster .ptitle{font-weight:500;font-size:14px;line-height:1.3;overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}.photo{max-width:100%;max-height:80vh;border-radius:14px}.cards>.card{display:flex;flex-wrap:wrap;align-content:flex-start;gap:.35rem .5rem}.cards>.card>*{flex:0 0 100%;min-width:0}.card .title{font-weight:600;text-decoration:none}
.card form{margin-top:.5rem}.cards>.card>form{flex:0 0 auto}.cards>.card>form.stack{flex:0 0 100%}.card .list li{flex-wrap:wrap;align-items:center;gap:.25rem .5rem;padding:.5rem .75rem}.card .list code{flex:1 1 6rem;min-width:0;font-size:12px}.card .list form{margin:0 0 0 auto}button{white-space:nowrap}.cant{display:grid;gap:.35rem;margin-top:.35rem}.cant code{font-size:12px;background:var(--secondary);padding:.2rem .4rem;border-radius:6px}.notice,.error{overflow-wrap:anywhere}.list{list-style:none;padding:0;margin:0;border:1px solid var(--border);border-radius:var(--radius)}
.list li{display:flex;justify-content:space-between;gap:1rem;padding:.6rem 1rem;border-bottom:1px solid var(--border)}
.list li:last-child{border-bottom:0}
.browser{display:grid;gap:.25rem;max-height:20rem;overflow:auto;padding:.75rem;border:1px solid var(--border);border-radius:var(--radius)}
.browser[hidden]{display:none}.browser button{text-align:left}.browser p{margin:0;overflow-wrap:anywhere}.item{display:flex;align-items:center;gap:.75rem}.thumb{width:40px;height:60px;object-fit:cover;border-radius:4px}.list a{text-decoration:none}.list a:hover{text-decoration:underline}
video{width:100%;max-height:70vh;background:#000;border-radius:var(--radius)}
""".trimIndent().replace("\n", "")
