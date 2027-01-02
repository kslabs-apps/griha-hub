package com.ks.streamflix.plugins.users

import com.ks.streamflix.server.plugin.fileBytes
import com.ks.streamflix.server.plugin.StoredSetting
import com.ks.streamflix.server.plugin.StoredData
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Device
import com.ks.streamflix.api.DeviceName
import com.ks.streamflix.api.DevicePermissions
import com.ks.streamflix.api.DeviceProfiles
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.NewUser
import com.ks.streamflix.api.PasswordChange
import com.ks.streamflix.api.ProfileList
import com.ks.streamflix.api.ProfilePin
import com.ks.streamflix.api.ProfileSelect
import com.ks.streamflix.api.ProfileUpdate
import com.ks.streamflix.api.ProfileNames
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.Trains
import com.ks.streamflix.api.User
import com.ks.streamflix.api.UserList
import com.ks.streamflix.api.UserSettings
import com.ks.streamflix.api.UserUpdate
import com.ks.streamflix.api.UsersApi
import com.ks.streamflix.server.domain.AccessPolicy
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.domain.Passwords
import com.ks.streamflix.server.http.DevicePrincipal
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.http.fromThisServer
import com.ks.streamflix.server.http.isCsrfToken
import com.ks.streamflix.server.http.postedForm
import com.ks.streamflix.server.http.withCsrf
import com.ks.streamflix.server.lang.Language
import com.ks.streamflix.server.lang.Strings
import com.ks.streamflix.server.plugin.ClearableData
import com.ks.streamflix.server.plugin.Clearing
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.DEVICE_AUTH
import com.ks.streamflix.server.plugin.KidsRemovalGate
import com.ks.streamflix.server.plugin.LANG_COOKIE
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.ParametersBuilder
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.jvm.javaio.toInputStream
import com.ks.utility.journal.EventCode
import com.ks.utility.journal.LedgerConstants
import com.ks.utility.journal.LedgerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.exists
import kotlin.io.path.readText

/** Age certifications, as written in many countries, turned into the age they are for. */
object Certifications {
    private val ages: Map<String, Int> = buildMap {
        listOf("G", "U", "TV-Y", "TV-G", "0", "ALL", "A.L.", "FSK 0", "TP").forEach { put(it, 0) }
        listOf("TV-Y7", "7", "6", "FSK 6").forEach { put(it, 7) }
        listOf("PG", "TV-PG", "8", "10").forEach { put(it, 10) }
        listOf("12", "12A", "UA", "U/A", "UA 13+", "11", "FSK 12").forEach { put(it, 12) }
        listOf("PG-13", "13", "TV-14", "14").forEach { put(it, 14) }
        listOf("15", "16", "FSK 16").forEach { put(it, 16) }
        listOf("R", "TV-MA", "17").forEach { put(it, 17) }
        listOf("18", "NC-17", "A", "R18", "X", "FSK 18", "S").forEach { put(it, 18) }
    }

    /** The age for a certification, or null when it is not known. */
    fun age(certification: String?): Int? {
        val c = certification?.trim()?.uppercase()?.removePrefix("RATED ")?.ifEmpty { null } ?: return null
        return ages[c] ?: c.removeSuffix("+").toIntOrNull()?.takeIf { it in 0..21 }
    }
}

/**
 * Plugin `users`: the owner adds users, chooses the libraries each one sees and an age limit (from
 * the items' certifications, read by the metadata plugins). The rules are an access policy, so the
 * core and every plugin keep them. Each user can change their own password.
 *
 * With [profiles] (phase 2, train B; specs/viewing-profiles.md) the users are viewing profiles: a
 * paired device chooses one it may use, with its PIN if it has one, and every request it makes
 * then counts as that profile's.
 */
class UsersPlugin(
    private val profiles: Boolean = Trains.B,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pinIterations: Int = Passwords.DEFAULT_ITERATIONS,
) : ServerPlugin {
    override val id = "users"

    /** True when `rules.json` existed at startup but could not be decoded (fail-closed for non-owners). */
    @Volatile var rulesUnreadable: Boolean = false
        private set

    private fun recordFault(dataDir: Path, code: EventCode) {
        val nowSecs = clock() / 1_000L
        runCatching {
            val ledgerDir = dataDir.resolve(LedgerConstants.LEDGER_DIR_NAME)
            val journal = LedgerStore.loadFaultJournal(ledgerDir, nowSecs, journalEnabled = true)
            journal.record(nowSecs, code)
            LedgerStore.saveFaultJournal(ledgerDir, journal)
        }
        System.err.println("UsersPlugin fault recorded: ${code.wireName}")
    }

    override fun storedData(dir: java.nio.file.Path, secrets: com.ks.streamflix.secrets.ProtectedSecrets?) = StoredData(
        settings = listOf(
            StoredSetting("rules.json") { fileBytes(dir.resolve("rules.json")) },
            // PIN hashes stay out of an unencrypted copy.
            StoredSetting("profiles.json") { all ->
                fileBytes(dir.resolve("profiles.json"))?.let { if (all) it else Profiles.withoutPins(it) }
            },
            StoredSetting("avatars.json") { Avatars.exportForBackup(dir) },
            StoredSetting(DisplayNames.FILE) { fileBytes(dir.resolve(DisplayNames.FILE)) },
        ),
        replaced = listOf("avatars"),
    )

    @Serializable
    private data class Rules(val libraries: List<Long>? = null, val maxAge: Int? = null, val blockUnrated: Boolean = false)

    @Serializable
    private data class AvatarPresetBody(val preset: String)

    override fun install(context: PluginContext) {
        val core = context.core
        val file = context.dataDir.resolve("rules.json").also { Files.createDirectories(it.parent) }
        val rules = ConcurrentHashMap<Long, Rules>()
        rulesUnreadable = false
        if (file.exists()) {
            // issue: SF-118 — fail closed and record a fault when rules.json exists but cannot be decoded.
            runCatching { ApiV1.json.decodeFromString<Map<Long, Rules>>(file.readText()) }
                .onSuccess { rules.putAll(it) }
                .onFailure {
                    rulesUnreadable = true
                    recordFault(context.dataDir, EventCode.SettingsRecovered)
                }
        }
        fun save() = synchronized(rules) {
            // issue: SF-118 — persist rules.json atomically with fsync before move.
            val target = file.toAbsolutePath()
            val parent = target.parent ?: error("rules.json has no parent directory")
            Files.createDirectories(parent)
            val tmp = Files.createTempFile(parent, "rules-", ".tmp")
            val bytes = ApiV1.json.encodeToString(rules.toMap()).toByteArray(Charsets.UTF_8)
            try {
                FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { ch ->
                    val buf = ByteBuffer.wrap(bytes)
                    while (buf.hasRemaining()) ch.write(buf)
                    ch.force(true)
                }
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (t: Throwable) {
                runCatching { Files.deleteIfExists(tmp) }
                throw t
            }
        }
        // Item ages, read once from the metadata plugins and forgotten after every scan.
        val ages = ConcurrentHashMap<Long, Int>()
        val unknown = -1
        core.libraries.onScanned { _, _ -> ages.clear() }

        context.addAccessPolicy(object : AccessPolicy {
            override suspend fun allowsLibrary(user: User, library: Library): Boolean {
                // issue: SF-118 — deny non-owners while rules.json is unreadable.
                if (rulesUnreadable) return user.owner
                return rules[user.id]?.libraries?.contains(library.id) ?: true
            }

            override suspend fun allowsItem(user: User, item: Item): Boolean {
                // issue: SF-118 — deny non-owners while rules.json is unreadable (for all item kinds).
                if (rulesUnreadable) return user.owner
                // Photos, phone videos and songs have no age rating: only access to their library decides (specs/plan-songs-photos.md, SP5a).
                if (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE) return true
                val r = rules[user.id] ?: return true
                val max = r.maxAge ?: return true
                // issue: SF-119 — cache only complete lookups; fail closed without caching when any provider failed.
                val cached = ages[item.id]
                val age = if (cached != null) {
                    cached
                } else {
                    val lookup = try {
                        core.itemCertification(item)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        return false
                    }
                    if (!lookup.complete) return false
                    val parsed = Certifications.age(lookup.certification) ?: unknown
                    ages[item.id] = parsed
                    parsed
                }
                return if (age == unknown) !r.blockUnrated else age <= max
            }
        })

        val avatars = Avatars(core, context.dataDir)
        val names = DisplayNames(core, context.dataDir.resolve(DisplayNames.FILE), clock)
        val viewing = if (profiles) {
            Profiles(core, context.dataDir.resolve("profiles.json"), clock, pinIterations, avatars::versionOf, names::of) { user ->
                ProfileNames.isKids(user.owner, rules[user.id]?.maxAge)
            }
        } else null
        viewing?.let(context::setDeviceViewers)
        // A profile needs no password: it gets one nobody knows (browser sign-in stays closed to it).
        suspend fun add(name: String, password: String) =
            core.auth.addUser(name, if (viewing != null && password.isEmpty()) Passwords.newToken() else password)

        suspend fun settings(user: User) = rules[user.id].let {
            UserSettings(user.id, user.name, user.owner, it?.libraries, it?.maxAge, it?.blockUnrated ?: false, avatars.versionOf(user.id), names.of(user.id))
        }
        suspend fun apply(id: Long, libraries: List<Long>?, maxAge: Int?, blockUnrated: Boolean) {
            if (core.auth.user(id).owner) return // the owner sees everything
            // issue: SF-118 — lock all other non-owners closed when recovering from corrupt rules.json.
            val otherNonOwners = if (rulesUnreadable) {
                core.auth.users().filter { !it.owner && it.id != id }.map { it.id }
            } else {
                emptyList()
            }
            synchronized(rules) {
                if (rulesUnreadable) {
                    otherNonOwners.forEach { uid ->
                        rules.putIfAbsent(uid, Rules(libraries = emptyList(), maxAge = 0, blockUnrated = true))
                    }
                }
                rules[id] = Rules(libraries?.distinct(), maxAge?.coerceIn(0, 21), blockUnrated)
                save()
                rulesUnreadable = false
            }
        }
        // What is kept for a removed user goes with them, whoever removed them.
        core.auth.onUserRemoved { id ->
            rules.remove(id)
            if (!rulesUnreadable) save()
            viewing?.forget(id)
            avatars.forget(id)
            names.forget(id)
        }
        val gate = viewing?.let { v ->
            object : KidsRemovalGate {
                private suspend fun anyKids(ids: List<Long>) = core.auth.users().any { it.id in ids && ProfileNames.isKids(it.owner, rules[it.id]?.maxAge) }
                private suspend fun owner() = core.auth.users().first { it.owner }.id
                override suspend fun ownerHasPin(userIds: List<Long>) = if (anyKids(userIds)) v.hasPin(owner()) else null
                override suspend fun pass(userIds: List<Long>, pin: String?) {
                    if (anyKids(userIds)) v.passOwner(owner(), pin)
                }
            }
        }
        gate?.let(context::setKidsRemovalGate)
        /** One profile removed by the administrator, on the page or through the API. */
        suspend fun remove(id: Long, ownerPin: String?) {
            gate?.pass(listOf(id), ownerPin)
            core.auth.removeUser(id)
        }
        context.addClearableData(
            ClearableData(
                // The owner's PIN stays when the other profiles go.
                counts = { what ->
                    if (viewing == null || what == Clearing.DEVICES) emptyMap()
                    else mapOf("backup.count.pins" to core.auth.users().count { (what == Clearing.SERVER || !it.owner) && viewing.hasPin(it.id) })
                },
                clear = { what -> if (what == Clearing.DEVICES) viewing?.forgetDevices() },
            ),
        )

        context.addAdminPage(if (profiles) "profiles.page.title" else "users.page.title", "/plugins/users")
        val strings = context.strings
        // Choosing who watches, also away from home (phase 2, train D). No password and nothing of
        // the administrator's answers there.
        if (viewing != null) {
            context.openToRemote(
                "GET ${ProfilesApi.BASE}",
                "POST ${ProfilesApi.BASE}/{id}/session",
                "DELETE ${ProfilesApi.SESSION}",
                "GET ${ProfilesApi.BASE}/{id}/avatar",
            )
        }
        context.routes {
            avatarReadRoute(viewing, avatars)
            if (viewing != null) profileRoutes(core, viewing, avatars, names)
            authenticate(SESSION_AUTH) {
                route(UsersApi.BASE) {
                    put("me/password") {
                        val me = call.principal<SessionPrincipal>()!!.user
                        val body = call.receive<PasswordChange>()
                        if (!core.auth.checkPassword(me.id, body.current)) throw DomainException("users.error.wrongPassword", DomainException.Kind.FORBIDDEN)
                        core.auth.setPassword(me.id, body.new)
                        call.respond(HttpStatusCode.NoContent)
                    }
                    get {
                        call.requireOwner()
                        call.respond(UserList(core.auth.users().map { settings(it) }))
                    }
                    post {
                        call.requireOwner()
                        val body = call.receive<NewUser>()
                        val user = add(body.name, body.password)
                        apply(user.id, body.libraries, body.maxAge, body.blockUnrated)
                        call.respond(HttpStatusCode.Created, settings(user))
                    }
                    put("{id}") {
                        call.requireOwner()
                        val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                        val body = call.receive<UserUpdate>()
                        // Checked first: a refused name changes nothing.
                        body.displayNames?.let { names.set(id, it) }
                        apply(id, body.libraries, body.maxAge, body.blockUnrated)
                        body.password?.takeIf { it.isNotEmpty() }?.let { core.auth.setPassword(id, it) }
                        call.respond(settings(core.auth.user(id)))
                    }
                    delete("{id}") {
                        call.requireOwner()
                        val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                        // The owner's PIN for a Kids profile, in the body: never in the address.
                        remove(id, runCatching { call.receive<ProfilePin>().pin }.getOrNull())
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("${ProfilesApi.BASE}/{id}/avatar") {
                    call.requireOwner()
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                    if (call.request.contentType().match(ContentType.Application.Json)) {
                        val preset = call.receive<AvatarPresetBody>().preset
                        avatars.setPreset(id, preset)
                    } else {
                        val raw = withContext(Dispatchers.IO) { readBounded(call.receiveChannel().toInputStream(), Avatars.MAX_BYTES + 1) }
                        avatars.setUpload(id, raw)
                    }
                    call.respond(settings(core.auth.user(id)))
                }
                delete("${ProfilesApi.BASE}/{id}/avatar") {
                    call.requireOwner()
                    val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                    avatars.remove(id)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
            // The owner's page in the browser.
            authenticate(SESSION_AUTH, optional = true) {
                get("/plugins/users") {
                    call.principal<SessionPrincipal>()?.user ?: return@get call.respondRedirect("/login")
                    if (!mayAdminister(call)) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                    val shown = viewing?.let { v ->
                        val users = core.auth.users()
                        ProfilePage(
                            pins = users.map { it.id }.filter { v.hasPin(it) }.toSet(),
                            devices = core.auth.devices().map { d -> DeviceChoice(d, v.allowed(d.id).map { it.id }.toSet(), v.permissions(d)) },
                            broken = v.broken,
                        )
                    }
                    val query = call.request.queryParameters
                    call.page(
                        strings, core, core.auth.users().map { settings(it) },
                        PageRequest(query["error"], query["saved"], query["profile"]?.toLongOrNull(), query["add"] == "1", query["edit"] == "1"),
                        shown,
                    )
                }
                post("/plugins/users/{action}") {
                    call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!mayAdminister(call)) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    // The CSRF token and a same-origin Origin (specs/plan-phase1-security.md).
                    // The profile form sends its picture with its fields, as multipart.
                    val (form, picture) = if (call.request.contentType().match(ContentType.MultiPart.FormData)) {
                        call.multipartForm() ?: return@post
                    } else {
                        (call.postedForm() ?: return@post) to null
                    }
                    val action = call.parameters["action"]
                    var savedCode: String? = null
                    val error = runCatching {
                        // Every field and the picture are checked before anything changes.
                        suspend fun checked(): ProfileForm {
                            val preset = form["preset"].orEmpty()
                            if (preset.isNotEmpty() && preset != NO_PICTURE && ProfilesApi.AVATAR_PRESETS.none { it.first == preset }) {
                                throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
                            }
                            val displayNames = if (viewing == null) emptyMap() else ProfileNames.LANGUAGES.mapNotNull { language ->
                                form["$NAME_FIELD$language"]?.let { language to it.also { name -> names.clean(language, name) } }
                            }.toMap()
                            return ProfileForm(
                                pin = form["pin"]?.takeIf { viewing != null && it.isNotEmpty() }?.also(::requirePinFormat),
                                displayNames = displayNames,
                                picture = picture?.let { withContext(Dispatchers.Default) { Avatars.processUpload(it) } },
                                preset = preset,
                            )
                        }
                        // An uploaded picture wins over the drop-down.
                        suspend fun ProfileForm.savePicture(id: Long) = when {
                            this.picture != null -> avatars.store(id, this.picture)
                            preset == NO_PICTURE -> avatars.remove(id)
                            preset.isNotEmpty() -> avatars.setPreset(id, preset)
                            else -> Unit
                        }
                        when (action) {
                            "add" -> {
                                val input = checked()
                                val created = add(form["name"].orEmpty(), form["password"].orEmpty())
                                apply(created.id, form.libraries(), form["maxAge"]?.toIntOrNull(), form["blockUnrated"] == "on")
                                input.pin?.let { viewing?.setPin(created.id, it) }
                                if (input.displayNames.isNotEmpty()) names.set(created.id, input.displayNames)
                                input.savePicture(created.id)
                                savedCode = "added"
                            }
                            "update" -> {
                                val id = form["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                                val input = checked()
                                val name = form["name"]?.trim()
                                val user = core.auth.user(id)
                                if (viewing != null && name != null && !user.owner && name != user.name) core.auth.renameUser(id, name)
                                if (input.displayNames.isNotEmpty()) names.set(id, input.displayNames)
                                apply(id, form.libraries(), form["maxAge"]?.toIntOrNull(), form["blockUnrated"] == "on")
                                form["password"]?.takeIf { it.isNotEmpty() }?.let { core.auth.setPassword(id, it) }
                                if (input.pin != null) viewing?.setPin(id, input.pin) else if (form["removePin"] == "on") viewing?.setPin(id, null)
                                input.savePicture(id)
                                savedCode = "updated"
                            }
                            "device" -> {
                                val id = form["id"]?.toLongOrNull() ?: throw DomainException("devices.error.notFound", DomainException.Kind.NOT_FOUND)
                                val choices = viewing ?: throw DomainException("common.error.notFound", DomainException.Kind.NOT_FOUND)
                                // The page sends the name and with it the libraries and remote access.
                                val name = form["name"]
                                val permissions = name?.let { DevicePermissions(form.libraries(), form["remote"] == "on") }
                                // The name is checked first: a refused one changes nothing.
                                name?.let { core.auth.renameDevice(id, it) }
                                choices.change(id, form.getAll("profile").orEmpty().mapNotNull { it.toLongOrNull() }, permissions)
                                savedCode = "device"
                            }
                            "remove" -> {
                                remove(form["id"]?.toLongOrNull() ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND), form["ownerPin"])
                                savedCode = "removed"
                            }
                            else -> throw DomainException("common.error.notFound", DomainException.Kind.NOT_FOUND)
                        }
                    }.exceptionOrNull()?.let { (it as? DomainException)?.code ?: "common.error.generic" }
                    // A refused profile form comes back to that form.
                    val back = when (action) {
                        "add" -> "&add=1"
                        "update" -> form["id"]?.toLongOrNull()?.let { "&profile=$it" }.orEmpty()
                        else -> ""
                    }
                    val query = error?.let { "?error=$it$back" } ?: savedCode?.let { "?saved=$it" } ?: ""
                    call.respondRedirect("/plugins/users$query")
                }
            }
        }
    }

    /** A profile form's checked values. */
    private class ProfileForm(val pin: String?, val displayNames: Map<String, String>, val picture: ByteArray?, val preset: String)

    /**
     * A multipart form and its picture (null when none was chosen), or null after answering 403. The
     * checks are [postedForm]'s: this server's Origin and the CSRF token, which is the form's first
     * part, so no file is read before it is seen.
     */
    private suspend fun ApplicationCall.multipartForm(): Pair<Parameters, ByteArray?>? {
        var picture: ByteArray? = null
        val fields = ParametersBuilder()
        if (fromThisServer()) {
            receiveMultipart(formFieldLimit = Avatars.MAX_BYTES.toLong() + 65_536L).forEachPart { part ->
                try {
                    val name = part.name
                    if (part is PartData.FormItem && name != null) {
                        fields.append(name, part.value)
                    } else if (part is PartData.FileItem && name == "avatar" && picture == null && isCsrfToken(fields["csrf"])) {
                        picture = withContext(Dispatchers.IO) { readBounded(part.provider().toInputStream(), Avatars.MAX_BYTES + 1) }
                    }
                } finally {
                    part.dispose()
                }
            }
        }
        val form = fields.build()
        if (!isCsrfToken(form["csrf"])) {
            respondText("", status = HttpStatusCode.Forbidden)
            return null
        }
        return form to picture?.takeIf { it.isNotEmpty() }
    }

    /** Serves profile pictures to paired devices (for allowed profiles only) and browser dashboard sessions. */
    private fun Route.avatarReadRoute(viewing: Profiles?, avatars: Avatars) {
        // DEVICE_AUTH first so a paired device on the profile picker (before selecting a profile) is accepted.
        authenticate(DEVICE_AUTH, SESSION_AUTH) {
            get("${ProfilesApi.BASE}/{id}/avatar") {
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                val device = call.principal<DevicePrincipal>()
                if (device != null) {
                    val allowed = viewing != null && viewing.allowed(device.deviceId).any { it.id == id }
                    if (!allowed) return@get call.respond(HttpStatusCode.NotFound)
                } else {
                    val session = call.principal<SessionPrincipal>()
                        ?: return@get call.respond(HttpStatusCode.Unauthorized)
                    if (!mayAdminister(call) && session.user.id != id) return@get call.respond(HttpStatusCode.Forbidden)
                }
                val image = avatars.read(id) ?: return@get call.respond(HttpStatusCode.NotFound)
                val etag = "\"${image.version}\""
                call.response.header(HttpHeaders.ETag, etag)
                val cache = if (call.request.queryParameters["v"] == image.version) "private, max-age=31536000, immutable" else "private, no-cache"
                call.response.header(HttpHeaders.CacheControl, cache)
                val inm = call.request.headers[HttpHeaders.IfNoneMatch]?.trim()
                if (inm == etag || inm == image.version) {
                    return@get call.respond(HttpStatusCode.NotModified)
                }
                call.respondBytes(image.bytes, ContentType.parse(image.contentType))
            }
        }
    }

    /** The owner; with profiles, only as the administrator on this computer, never through a device. */
    private fun mayAdminister(call: ApplicationCall): Boolean {
        val principal = call.principal<SessionPrincipal>() ?: return false
        return if (profiles) principal.admin else principal.user.owner
    }

    /** What a device calls to choose who watches, and the administrator's PINs and device choices. */
    private fun Route.profileRoutes(core: Core, viewing: Profiles, avatars: Avatars, names: DisplayNames) {
        fun ApplicationCall.device() = principal<DevicePrincipal>()!!.deviceId
        fun ApplicationCall.id(code: String) = parameters["id"]?.toLongOrNull() ?: throw DomainException(code, DomainException.Kind.NOT_FOUND)
        authenticate(DEVICE_AUTH) {
            get(ProfilesApi.BASE) {
                val id = call.device()
                val profiles = viewing.allowed(id).map { viewing.profile(it) }
                call.respond(ProfileList(profiles, core.auth.devices().firstOrNull { it.id == id }?.name))
            }
            post("${ProfilesApi.BASE}/{id}/session") {
                val id = call.id("users.error.notFound")
                call.respond(viewing.select(call.device(), id, call.receive<ProfileSelect>().pin))
            }
            // LAN-only (explicitly not in context.openToRemote): edit a profile from an owner device session,
            // gated by the owner's PIN (with rate limiting) whenever the owner has a PIN set.
            put("${ProfilesApi.BASE}/{id}") {
                val deviceId = call.device()
                val viewer = viewing.viewer(deviceId, call.request.headers[ProfilesApi.SESSION_HEADER])
                    ?: throw DomainException(ProfilesApi.SELECT_ERROR, DomainException.Kind.FORBIDDEN)
                if (!viewer.owner) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
                val id = call.id("users.error.notFound")
                val body = call.receive<ProfileUpdate>()
                val owner = core.auth.users().firstOrNull { it.owner }
                    ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
                if (viewing.hasPin(owner.id)) {
                    viewing.passOwner(owner.id, body.ownerPin)
                }
                val target = core.auth.user(id)
                // Validate every field and image before mutating anything.
                val cleanName = body.name?.trim()
                if (cleanName != null) {
                    if (cleanName.isEmpty() || cleanName.length > 64) {
                        throw DomainException("auth.error.name", DomainException.Kind.BAD_REQUEST)
                    }
                    if (!target.owner && cleanName != target.name &&
                        core.auth.users().any { it.id != id && it.name.equals(cleanName, ignoreCase = true) }
                    ) {
                        throw DomainException("users.error.exists", DomainException.Kind.CONFLICT)
                    }
                }
                body.displayNames?.forEach { (language, value) -> names.clean(language, value) }
                val preset = body.avatarPreset
                if (preset != null && preset.isNotEmpty() && ProfilesApi.AVATAR_PRESETS.none { it.first == preset }) {
                    throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
                }
                val decodedAvatar = body.avatarBase64?.let { encoded ->
                    val maxEncodedLength = (Avatars.MAX_BYTES * 4L / 3L) + 16L
                    if (encoded.length > maxEncodedLength) {
                        throw DomainException("profiles.error.avatarTooLarge", DomainException.Kind.BAD_REQUEST)
                    }
                    val raw = runCatching { Base64.getDecoder().decode(encoded.trim()) }
                        .getOrElse { throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST) }
                    if (raw.isEmpty()) throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
                    if (raw.size > Avatars.MAX_BYTES) throw DomainException("profiles.error.avatarTooLarge", DomainException.Kind.BAD_REQUEST)
                    raw
                }
                val processedAvatar = decodedAvatar?.let { raw ->
                    withContext(Dispatchers.Default) { Avatars.processUpload(raw) }
                }
                if (cleanName != null && !target.owner && cleanName != target.name) core.auth.renameUser(id, cleanName)
                body.displayNames?.let { names.set(id, it) }
                when {
                    processedAvatar != null -> avatars.store(id, processedAvatar)
                    preset == "" -> avatars.remove(id)
                    preset != null -> avatars.setPreset(id, preset)
                }
                call.respond(viewing.profile(core.auth.user(id)))
            }
            delete(ProfilesApi.SESSION) {
                viewing.leave(call.device())
                call.respond(HttpStatusCode.NoContent)
            }
        }
        authenticate(SESSION_AUTH) {
            put("${ProfilesApi.BASE}/{id}/pin") {
                call.requireOwner()
                viewing.setPin(call.id("users.error.notFound"), call.receive<ProfilePin>().pin)
                call.respond(HttpStatusCode.NoContent)
            }
            put("${ProfilesApi.BASE}/devices/{id}") {
                call.requireOwner()
                viewing.setDevice(call.id("devices.error.notFound"), call.receive<DeviceProfiles>().profiles)
                call.respond(HttpStatusCode.NoContent)
            }
            put("${ProfilesApi.BASE}/devices/{id}/name") {
                call.requireOwner()
                core.auth.renameDevice(call.id("devices.error.notFound"), call.receive<DeviceName>().name)
                call.respond(HttpStatusCode.NoContent)
            }
            put("${ProfilesApi.BASE}/devices/{id}/permissions") {
                call.requireOwner()
                viewing.setPermissions(call.id("devices.error.notFound"), call.receive<DevicePermissions>())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }

    /** What the profiles page shows beyond the users: who has a PIN, and what each device may do. */
    private class ProfilePage(val pins: Set<Long>, val devices: List<DeviceChoice>, val broken: Boolean)

    private class DeviceChoice(val device: Device, val profiles: Set<Long>, val permissions: DevicePermissions)

    /** What the address asks for: the profiles (in "Edit profiles" mode or not), one profile's form or the form of a new one. */
    private class PageRequest(val error: String?, val saved: String?, val profile: Long?, val add: Boolean, val edit: Boolean)

    /** "All libraries" when the form says so; otherwise the ticked ones. */
    private fun Parameters.libraries(): List<Long>? =
        if (this["allLibraries"] == "on") null else getAll("library").orEmpty().mapNotNull { it.toLongOrNull() }

    private fun ApplicationCall.requireOwner() {
        // The owner on the server computer only, never through a paired device.
        if (principal<SessionPrincipal>()?.admin != true) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    // ---- The owner's page ---------------------------------------------------------------------------

    private suspend fun ApplicationCall.page(
        strings: Strings,
        core: Core,
        users: List<UserSettings>,
        asked: PageRequest,
        viewing: ProfilePage?,
    ) {
        val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
        fun t(key: String, params: Map<String, Any> = emptyMap()) = esc(strings.get(lang, key, params))
        val libraries = core.libraries.libraries()
        val edited = users.firstOrNull { it.id == asked.profile }
        fun hexColor(rgb: Int) = "#%06x".format(rgb)
        fun face(u: UserSettings): String {
            val av = u.avatar
            return if (av != null) {
                "<img class=face src=\"${ProfilesApi.avatar(u.id)}?v=${esc(av)}\" alt=\"\">"
            } else {
                "<span class=face style=\"background:${hexColor(ProfilesApi.avatarColor(null, u.id, u.name))}\" aria-hidden=true>${esc(Avatars.initials(u.name))}</span>"
            }
        }
        fun labels(u: UserSettings) = buildList {
            if (u.owner) add(t("users.page.ownerBadge"))
            if (viewing != null && ProfileNames.isKids(u.owner, u.maxAge)) add(t("users.page.kidsBadge"))
            if (viewing?.pins?.contains(u.id) == true) add(t("users.page.pinBadge"))
        }.joinToString("") { "<span class=pill>$it</span>" }

        /** A row of a box: the label on the left, the control on the right. */
        fun row(label: String, control: String, hint: String? = null, id: String? = null) =
            "<div class=row><div class=label>" + (if (id == null) "<span>$label</span>" else "<label for=$id>$label</label>") +
                (hint?.let { "<span class=m>$it</span>" }.orEmpty()) + "</div><div class=ctl>$control</div></div>"
        fun select(name: String, options: List<Pair<String, String>>, chosen: String) =
            "<select id=f-$name name=$name>" + options.joinToString("") { (value, label) ->
                "<option value=\"$value\"${if (value == chosen) " selected" else ""}>$label</option>"
            } + "</select>"
        fun chip(name: String, value: Long?, label: String, on: Boolean, fixed: Boolean = false) =
            "<label class=chip><input type=checkbox name=$name${value?.let { " value=$it" }.orEmpty()}${if (on) " checked" else ""}" +
                "${if (fixed) " disabled" else ""}><span>$label</span></label>"
        /** "All libraries" or some of them, as buttons. */
        fun libraryChips(chosen: List<Long>?) = "<fieldset class=chips data-libs aria-label=\"${t("users.page.libraries")}\">" +
            chip("allLibraries", null, t("users.page.allLibraries"), chosen == null) +
            libraries.joinToString("") { chip("library", it.id, esc(it.name), chosen?.contains(it.id) == true) } + "</fieldset>"

        /** The one form of a profile; [u] null: a new one. */
        fun profileForm(u: UserSettings?): String = buildString {
            val hasPin = u != null && viewing?.pins?.contains(u.id) == true
            append("<form method=post action=\"/plugins/users/${if (u == null) "add" else "update"}\" enctype=\"multipart/form-data\" class=box>")
            u?.let { append("<input type=hidden name=id value=${it.id}>") }
            if (viewing != null) {
                append("<div class=pic><label for=f-avatar class=pic-label title=\"${t("users.page.upload")}\">")
                append(u?.let(::face) ?: "<span class=\"face plus\" aria-hidden=true>+</span>")
                append("<canvas class=face width=280 height=280 hidden></canvas><span class=cam aria-hidden=true>$CAMERA</span></label></div>")
                append(row(t("users.page.upload"), "<input type=file id=f-avatar name=avatar accept=\"image/jpeg,image/png,image/webp\">", t("users.page.uploadHint"), "f-avatar"))
                val presets = listOf("" to t("users.page.keepPicture")) +
                    ProfilesApi.AVATAR_PRESETS.map { (id, _) -> id to t("users.page.preset." + id.removePrefix("preset:")) } +
                    (if (u?.avatar != null) listOf(NO_PICTURE to t("users.page.noPicture")) else emptyList())
                append(row(t("users.page.builtIn"), select("preset", presets, ""), id = "f-preset"))
            }
            if (u != null && (u.owner || viewing == null)) {
                append(row(t("users.page.name"), "<b>${esc(u.name)}</b>"))
            } else {
                append(row(t("users.page.name"), "<input type=text id=f-name name=name required maxlength=64 value=\"${esc(u?.name.orEmpty())}\">", id = "f-name"))
            }
            if (viewing != null) {
                // The profile's names in other languages (specs/settings-page.md).
                listOf("hi" to "profiles.page.hindiName", "sa" to "profiles.page.sanskritName").forEach { (code, key) ->
                    val field = "$NAME_FIELD$code"
                    append(
                        row(
                            t(key), "<input type=text id=f-$code name=$field lang=$code maxlength=${ProfileNames.MAX_LENGTH} value=\"${esc(u?.displayNames?.get(code).orEmpty())}\">",
                            t(if (code == "hi") "profiles.page.hindiNameHint" else "profiles.page.sanskritNameHint"), "f-$code",
                        ),
                    )
                }
            }
            if (u?.owner == true) {
                append("<input type=hidden name=allLibraries value=on>")
                append("<p class=m>${t("users.page.owner")}</p>")
            } else {
                if (viewing == null) {
                    val label = t(if (u == null) "users.page.password" else "users.page.newPassword")
                    val required = if (u == null) " required" else ""
                    append(row(label, "<input type=password id=f-password name=password$required minlength=8 autocomplete=new-password>", id = "f-password"))
                }
                // A limit set through the API that is not in the list stays chosen.
                val ages = (listOf(0, 7, 10, 12, 14, 16, 17) + listOfNotNull(u?.maxAge)).distinct().sorted()
                val options = listOf("" to t("users.page.noLimit")) + ages.map { age ->
                    val kids = viewing != null && ProfileNames.isKids(false, age)
                    "$age" to t(if (kids) "users.page.kidsAge" else "users.page.age", mapOf("age" to age.toString()))
                }
                append(row(t(if (viewing == null) "users.page.maxAge" else "users.page.ageAndKids"), select("maxAge", options, u?.maxAge?.toString().orEmpty()), id = "f-maxAge"))
                val unrated = listOf("" to t("users.page.unratedShow"), "on" to t("users.page.unratedHide"))
                append(row(t("users.page.unrated"), select("blockUnrated", unrated, if (u?.blockUnrated == true) "on" else ""), id = "f-blockUnrated"))
                append(row(t("users.page.libraries"), libraryChips(u?.libraries)))
            }
            if (viewing != null) {
                val hint = t(if (hasPin) "profiles.page.newPin" else "profiles.page.pin")
                append(row(t("profiles.page.pinLabel"), "<input type=password id=f-pin name=pin inputmode=numeric autocomplete=off pattern=\"[0-9]{4,8}\" maxlength=${ProfilesApi.PIN_MAX}>", hint, "f-pin"))
                if (hasPin) {
                    val remove = listOf("" to t("users.page.pinKeep"), "on" to t("profiles.page.removePin"))
                    append(row(t("users.page.currentPin"), select("removePin", remove, ""), id = "f-removePin"))
                }
            }
            append("<div class=\"row actions\">")
            if (u != null && !u.owner) append("<button class=\"ghost danger\" form=delete>${t("users.page.delete")}</button>")
            append("<button>${t(if (u == null) "common.add" else "common.save")}</button></div></form>")
            if (u != null && !u.owner) {
                val confirm = ApiV1.json.encodeToString(strings.get(lang, "users.page.removeConfirm", mapOf("name" to u.name)))
                // A Kids profile asks for the owner's PIN, or for one to be set (checked on the server).
                val ownerPin = if (viewing == null || !ProfileNames.isKids(u.owner, u.maxAge)) "" else {
                    val label = if (users.any { it.owner && it.id in viewing.pins }) "profiles.page.ownerPin" else "profiles.page.newOwnerPin"
                    "<div class=box>" + row(t(label), "<input type=password id=f-ownerPin name=ownerPin required inputmode=numeric autocomplete=off pattern=\"[0-9]{4,8}\" maxlength=${ProfilesApi.PIN_MAX}>", id = "f-ownerPin") + "</div>"
                }
                append("<form method=post id=delete action=\"/plugins/users/remove\" onsubmit=\"return confirm(${esc(confirm)})\"><input type=hidden name=id value=${u.id}>$ownerPin</form>")
            }
        }

        /** The profiles in a row of circles, "Add" last; in "Edit profiles" mode each opens its form. */
        fun profileRow(): String = buildString {
            append("<section class=box><ul class=people>")
            users.forEach { u ->
                val name = "<span class=name>${esc(u.name)}</span>" +
                    u.displayNames["hi"]?.let { "<span class=alt lang=hi>${esc(it)}</span>" }.orEmpty() +
                    u.displayNames["sa"]?.let { "<span class=alt lang=sa>${esc(it)}</span>" }.orEmpty() +
                    "<span class=pills>${labels(u)}</span>"
                append("<li>")
                if (asked.edit) {
                    append("<a class=person href=\"/plugins/users?profile=${u.id}\"><span class=ring>${face(u)}<span class=cam aria-hidden=true>$PENCIL</span></span>$name</a>")
                } else {
                    append("<div class=person><span class=ring>${face(u)}</span>$name</div>")
                }
                append("</li>")
            }
            append("<li><a class=person href=\"/plugins/users?add=1\"><span class=ring><span class=\"face plus\" aria-hidden=true>+</span></span><span class=name>${t("users.page.addShort")}</span></a></li>")
            append("</ul><div class=\"row actions\">")
            val (href, label) = if (asked.edit) "/plugins/users" to "users.page.done" else "/plugins/users?edit=1" to "users.page.editProfiles"
            append("<a class=button href=\"$href\">${t(label)}</a></div></section>")
        }

        fun deviceCards(choices: List<DeviceChoice>): String = buildString {
            append("<h2>${t("profiles.page.devices")}</h2><p class=m>${t("profiles.page.devicesHint")}</p>")
            choices.forEach { choice ->
                val device = choice.device
                val only = choice.permissions.libraries
                val pills = listOf(
                    t("users.page.profileCount", mapOf("count" to choice.profiles.size)),
                    if (only == null) t("users.page.allLibraries") else t("users.page.libraryCount", mapOf("count" to only.size)),
                    t(if (choice.permissions.remote) "users.page.remoteOn" else "users.page.localOnly"),
                )
                append("<details class=card><summary><span class=sum-main><span class=sum-title>${esc(device.name)}</span><span class=pills>")
                pills.forEach { append("<span class=pill>$it</span>") }
                append("</span></span><span class=edit-cue>${t("users.page.edit")}</span></summary>")
                append("<form method=post action=\"/plugins/users/device\" class=card-body><input type=hidden name=id value=${device.id}>")
                val d = device.id
                append(row(t("profiles.page.deviceName"), "<input type=text id=d$d name=name required maxlength=64 value=\"${esc(device.name)}\">", id = "d$d"))
                append(row(t("profiles.page.deviceProfiles"), "<fieldset class=chips aria-label=\"${t("profiles.page.deviceProfiles")}\">" + users.joinToString("") { u ->
                    // The profile the device was paired for stays allowed.
                    val fixed = u.id == device.userId
                    chip("profile", u.id, esc(u.name), fixed || u.id in choice.profiles, fixed)
                } + "</fieldset>"))
                append(row(t("users.page.libraries"), libraryChips(only)))
                val remote = listOf("" to t("profiles.page.remoteNo"), "on" to t("profiles.page.remoteYes"))
                append(
                    row(
                        t("profiles.page.remote"), select("remote", remote, if (choice.permissions.remote) "on" else ""),
                        t(if (core.remoteSwitch == null) "profiles.page.remoteHint" else "profiles.page.remoteOnHint"), "f-remote",
                    ).replace("for=f-remote", "for=r$d").replace("id=f-remote", "id=r$d"),
                )
                append("<div class=\"row actions\"><button>${t("common.save")}</button></div></form></details>")
            }
        }

        val savedKey = when (asked.saved) {
            "added" -> "users.page.savedAdded"
            "updated" -> "users.page.savedUpdated"
            "removed" -> "users.page.savedRemoved"
            "device" -> "users.page.savedDevice"
            else -> null
        }
        val pageTitle = t(if (viewing == null) "users.page.title" else "profiles.page.title")
        val heading = when {
            edited != null -> t("users.page.editProfile")
            asked.add -> t(if (viewing == null) "users.page.add" else "profiles.page.add")
            else -> pageTitle
        }
        val onForm = edited != null || asked.add
        val back = when {
            edited != null -> "/plugins/users?edit=1"
            asked.add -> "/plugins/users"
            else -> "/"
        }
        val html = buildString {
            append("<!doctype html><html lang=${lang.code}><head><meta charset=utf-8><meta name=viewport content=\"width=device-width, initial-scale=1\">")
            append("<title>$heading · Griha Hub</title><script>$THEME_APPLY</script><style>$PAGE_CSS</style></head>")
            append("<body${if (onForm) " class=form" else ""}><p><a href=\"$back\">← ${t("common.back")}</a></p><h1>$heading</h1>")
            savedKey?.let { append("<p class=ok role=status>${t(it)}</p>") }
            asked.error?.let { append("<p class=e role=alert>${t(it)}</p>") }
            if (viewing != null && viewing.broken) append("<p class=e role=alert>${t("profiles.error.unavailable")} ${t("profiles.page.broken")}</p>")
            when {
                onForm -> append(profileForm(edited))
                else -> {
                    if (viewing != null) append("<p class=m>${t("profiles.page.intro")}</p>")
                    append(profileRow())
                    if (viewing != null && viewing.devices.isNotEmpty()) append(deviceCards(viewing.devices))
                    append("<p class=m>${t("users.page.ratingsHint")}</p>")
                }
            }
            append("<script>$LIBS_SCRIPT;$PICTURE_SCRIPT</script></body></html>")
        }
        response.headers.append(
            "Content-Security-Policy",
            "default-src 'self'; img-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'",
        )
        respondText(withCsrf(html), ContentType.Text.Html.withParameter("charset", "utf-8"))
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private companion object {
        /** The dashboard form's fields for a profile's names in other languages: this and the language. */
        private const val NAME_FIELD = "displayName."
        /** The picture drop-down's "initials only". */
        private const val NO_PICTURE = "none"
        private const val DARK_VARS = "--bg:#09090b;--fg:#fafafa;--card:#18181b;--b:#27272a;--b2:#52525b;--m:#a1a1aa;--sec:#27272a;--pri:#fafafa;--pri-fg:#18181b;--ok:#4ade80;--err:#f87171"
        private const val THEME_APPLY =
            "(()=>{try{var m=localStorage.getItem('theme');if(m==='light'||m==='dark')document.documentElement.dataset.theme=m}catch(e){}})()"
        /** Draws the chosen picture cut to a circle, as the server will keep it, without loading any address. */
        private const val PICTURE_SCRIPT =
            "(()=>{var f=document.getElementById('f-avatar'),c=document.querySelector('canvas.face');if(!f||!c)return;" +
                "var shown=c.previousElementSibling,p=document.getElementById('f-preset');" +
                "function show(on){c.hidden=!on;shown.hidden=on}" +
                "f.addEventListener('change',async()=>{var file=f.files[0];if(!file)return show(false);" +
                "try{var i=await createImageBitmap(file),s=Math.min(i.width,i.height);" +
                "c.getContext('2d').drawImage(i,(i.width-s)/2,(i.height-s)/2,s,s,0,0,c.width,c.height);show(true);p.value=''}catch(e){show(false)}});" +
                "p.addEventListener('change',()=>{if(p.value){f.value='';show(false)}})})()"
        private const val CAMERA = "<svg viewBox=\"0 0 24 24\"><path d=\"M4 8h3l2-3h6l2 3h3v11H4zM12 17a3.5 3.5 0 1 0 0-7a3.5 3.5 0 0 0 0 7z\"/></svg>"
        private const val PENCIL = "<svg viewBox=\"0 0 24 24\"><path d=\"M4 20l1-4L16 5l3 3L8 19z\"/></svg>"
        private val PAGE_CSS = """
:root{--bg:#fff;--fg:#09090b;--card:#fff;--b:#e4e4e7;--b2:#d4d4d8;--m:#71717a;--sec:#f4f4f5;--pri:#18181b;--pri-fg:#fafafa;--ok:#16a34a;--err:#dc2626;color-scheme:light dark}
:root[data-theme=light]{color-scheme:light}
@media(prefers-color-scheme:dark){:root:not([data-theme=light]){$DARK_VARS}}
:root[data-theme=dark]{$DARK_VARS;color-scheme:dark}
*{box-sizing:border-box}[hidden]{display:none!important}
body{margin:0 auto;background:var(--bg);color:var(--fg);font:15px/1.5 ui-sans-serif,system-ui,-apple-system,"Segoe UI","Noto Sans Devanagari",sans-serif;max-width:960px;padding:1.5rem 1rem 3rem}
body.form{max-width:680px}
a{color:inherit}h1{font-size:1.5rem;margin:.5rem 0 1rem}h2{font-size:1.1rem;margin:1.5rem 0 .5rem}
input[type=text],input[type=password],select{height:2.25rem;padding:0 .75rem;border:1px solid var(--b);border-radius:8px;background:var(--bg);color:inherit;font:inherit;max-width:100%}
input[type=file]{font:inherit;font-size:13px;max-width:100%}
button,a.button{display:inline-flex;align-items:center;height:2.25rem;border:0;border-radius:8px;background:var(--pri);color:var(--pri-fg);font:inherit;font-weight:500;padding:0 1rem;cursor:pointer;text-decoration:none}
a.button{background:var(--sec);color:var(--fg)}
button.ghost{background:transparent;color:inherit;border:1px solid var(--b2)}button.danger{color:var(--err);margin-right:auto}
:focus-visible{outline:2px solid var(--m);outline-offset:2px}
.box,.card{background:var(--card);border:1px solid var(--b);border-radius:16px;margin:0 0 14px}
.box{padding:.9rem 1.1rem}
.row{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:.5rem 1rem;padding:10px 0;border-top:1px solid var(--b)}
.row .label{display:grid;gap:.1rem;font-weight:500;flex:1 1 9rem;min-width:0;overflow-wrap:anywhere}
.row .label .m{font-weight:400}
.ctl{display:flex;flex-wrap:wrap;justify-content:flex-end;align-items:center;gap:.5rem;margin-left:auto;max-width:100%;min-width:0}
.ctl input[type=text],.ctl input[type=password],.ctl select{width:17rem}
.actions{justify-content:flex-end;padding-bottom:0}
.people{list-style:none;padding:.5rem 0 1rem;margin:0;display:flex;flex-wrap:wrap;justify-content:center;gap:28px}
.person{display:flex;flex-direction:column;align-items:center;gap:.2rem;width:140px;text-align:center;text-decoration:none;overflow-wrap:anywhere}
.ring{position:relative;display:block;margin-bottom:.4rem}
.face{display:flex;align-items:center;justify-content:center;width:140px;height:140px;border-radius:50%;object-fit:cover;color:#fff;font-size:46px;font-weight:700}
.face.plus{background:var(--sec);border:2px dashed var(--b2);color:var(--m);font-weight:300;font-size:64px}
a.person:hover .face,a.person:focus-visible .face{box-shadow:0 0 0 4px var(--m)}
.cam{position:absolute;right:2px;bottom:2px;width:36px;height:36px;border-radius:50%;display:flex;align-items:center;justify-content:center;background:var(--pri);color:var(--pri-fg);border:3px solid var(--card)}
.cam svg{width:18px;height:18px;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linejoin:round}
.name{font-weight:600}.alt{color:var(--m);font-size:13px;line-height:1.4}
.pills{display:flex;flex-wrap:wrap;gap:.35rem;justify-content:center}
.pill{font-size:12px;line-height:1.4;padding:.1rem .55rem;border-radius:999px;background:var(--sec);border:1px solid var(--b);color:var(--m)}
.pic{display:flex;justify-content:center;padding:.4rem 0 1rem}.pic-label{position:relative;cursor:pointer}
fieldset.chips{display:flex;flex-wrap:wrap;justify-content:flex-end;gap:.4rem;border:0;padding:0;margin:0;min-width:0}
.chip{position:relative;cursor:pointer}.chip input{position:absolute;opacity:0;width:1px;height:1px}
.chip span{display:inline-block;padding:.3rem .8rem;border-radius:999px;border:1px solid var(--b2);font-size:14px}
.chip input:checked+span{background:var(--pri);border-color:var(--pri);color:var(--pri-fg)}
.chip input:disabled+span{opacity:.7;cursor:default}
.chip input:focus-visible+span{outline:2px solid var(--m);outline-offset:2px}
.chip.dim{opacity:.55}
details.card>summary{list-style:none;display:flex;align-items:center;gap:.85rem;padding:.85rem 1.1rem;cursor:pointer;user-select:none}
details.card>summary::-webkit-details-marker{display:none}
details.card .pills{justify-content:flex-start}
.sum-main{flex:1;min-width:0;display:grid;gap:.2rem}
.sum-title{font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.edit-cue{font-size:13px;color:var(--m);white-space:nowrap}
details.card[open] .edit-cue::after{content:" ▴"}
details.card:not([open]) .edit-cue::after{content:" ▾"}
.card-body{padding:0 1.1rem .9rem}
.m{color:var(--m);font-size:13px}.e{color:var(--err);font-weight:500}.ok{color:var(--ok);font-weight:500;padding:.6rem .9rem;border-radius:8px;border:1px solid color-mix(in srgb,var(--ok) 40%,transparent);background:color-mix(in srgb,var(--ok) 12%,transparent)}
@media(max-width:600px){.people{gap:20px 14px}.person{width:96px}.face{width:96px;height:96px;font-size:32px}.face.plus{font-size:44px}.cam{width:28px;height:28px}.cam svg{width:14px;height:14px}
.ctl input[type=text],.ctl input[type=password],.ctl input[type=file],.ctl select{width:100%}.ctl:has(input[type=text],input[type=password],select,input[type=file]){flex:1 1 100%}}
""".trimIndent().replace("\n", "")
        private const val LIBS_SCRIPT =
            "(()=>{document.querySelectorAll('fieldset[data-libs]').forEach(fs=>{" +
                "var all=fs.querySelector('input[name=allLibraries]');" +
                "var boxes=Array.from(fs.querySelectorAll('input[name=library]'));" +
                "if(!all||!boxes.length)return;" +
                "function sync(){boxes.forEach(b=>{if(all.checked)b.checked=false;b.parentElement.classList.toggle('dim',all.checked)});}" +
                "all.addEventListener('change',sync);" +
                "boxes.forEach(b=>b.addEventListener('change',()=>{if(b.checked){all.checked=false;sync();}}));" +
                "sync();});})()"
    }
}
