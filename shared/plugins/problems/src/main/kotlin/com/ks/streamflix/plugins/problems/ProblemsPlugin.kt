package com.ks.streamflix.plugins.problems

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProblemEntry
import com.ks.streamflix.api.ProblemEntryInput
import com.ks.streamflix.api.ProblemEntryList
import com.ks.streamflix.api.ProblemJournalSettings
import com.ks.streamflix.api.ProblemJournalToggle
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.api.formatProblemDetails
import com.ks.streamflix.api.formatProblemSummary
import com.ks.streamflix.api.sanitizeProblemId
import com.ks.streamflix.api.sanitizeProblemWord
import com.ks.streamflix.secrets.PlainCopy
import com.ks.streamflix.secrets.ProtectedSecrets
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.http.postedForm
import com.ks.streamflix.server.http.withCsrf
import com.ks.streamflix.server.lang.Language
import com.ks.streamflix.server.lang.Strings
import com.ks.streamflix.server.plugin.LANG_COOKIE
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import com.ks.streamflix.server.plugin.StoredData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Plugin `problems` (specs/21-griha-problem-journal.md, D113): collects problem reports and
 * fixed-word playback numbers from paired devices into a local JSONL file (`problems.jsonl`).
 * Nothing ever leaves the home server.
 */
class ProblemsPlugin(
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxBytes: Long = ProblemsApi.MAX_BYTES,
    private val retentionDays: Int = ProblemsApi.RETENTION_DAYS,
    private val maxPerHour: Int = ProblemsApi.MAX_ENTRIES_PER_HOUR,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) : ServerPlugin {
    override val id = "problems"

    override fun storedData(dir: Path, secrets: ProtectedSecrets?) =
        StoredData(replaced = listOf("problems.jsonl", "problems.settings.json"))

    override fun install(context: PluginContext) {
        val store = ProblemStore(context.dataDir, context.core.secrets, clock, maxBytes, retentionDays, maxPerHour)
        context.addAdminPage("problems.page.title", "/plugins/problems")
        val strings = context.strings
        context.onStarted { store.prune() }
        context.routes {
            authenticate(SESSION_AUTH, optional = true) {
                get("/plugins/problems") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@get call.respondRedirect("/login")
                    if (!user.owner) return@get call.respondText("", status = HttpStatusCode.Forbidden)
                    val settings = store.settings()
                    val entries = store.list(isOwner = true, userId = user.id, deviceId = null).entries
                    call.problemsPage(strings, settings, entries, saved = call.request.queryParameters["saved"] != null, zoneId = zoneId)
                }
                post("/plugins/problems/settings") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    val form = call.postedForm() ?: return@post
                    store.setEnabled(form["enabled"] == "on")
                    call.respondRedirect("/plugins/problems?saved")
                }
                post("/plugins/problems/delete") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    val form = call.postedForm() ?: return@post
                    val id = form["id"]?.let(::sanitizeProblemId)
                    if (id != null) store.deleteOne(id, isOwner = true, userId = user.id, deviceId = null)
                    call.respondRedirect("/plugins/problems?saved")
                }
                post("/plugins/problems/delete-all") {
                    val user = call.principal<SessionPrincipal>()?.user ?: return@post call.respondRedirect("/login")
                    if (!user.owner) return@post call.respondText("", status = HttpStatusCode.Forbidden)
                    call.postedForm() ?: return@post
                    store.deleteAll(isOwner = true, userId = user.id, deviceId = null)
                    call.respondRedirect("/plugins/problems?saved")
                }
            }
            authenticate(SESSION_AUTH) {
                route(ProblemsApi.BASE) {
                    get("settings") {
                        call.respond(store.settings())
                    }
                    put("settings") {
                        val principal = call.principal<SessionPrincipal>()
                        if (principal?.user?.owner != true) {
                            throw DomainException("common.error.forbidden", DomainException.Kind.FORBIDDEN)
                        }
                        val body = call.receive<ProblemJournalToggle>()
                        call.respond(store.setEnabled(body.enabled))
                    }
                    post("entries") {
                        val principal = call.principal<SessionPrincipal>()!!
                        val input = call.receive<ProblemEntryInput>()
                        val result = store.add(input, principal.user.id, principal.deviceId)
                        when (result) {
                            is AddResult.Saved -> call.respond(HttpStatusCode.Created, result.entry)
                            is AddResult.Duplicate -> call.respond(HttpStatusCode.OK, result.entry)
                            AddResult.Disabled -> call.respond(HttpStatusCode.NoContent)
                            AddResult.RateLimited -> call.respond(HttpStatusCode.TooManyRequests, mapOf("error" to "problems.error.rateLimited"))
                            AddResult.BadInput -> throw DomainException("common.error.badRequest", DomainException.Kind.BAD_REQUEST)
                        }
                    }
                    get("entries") {
                        val principal = call.principal<SessionPrincipal>()!!
                        call.respond(store.list(principal.user.owner, principal.user.id, principal.deviceId))
                    }
                    delete("entries/{id}") {
                        val principal = call.principal<SessionPrincipal>()!!
                        val id = call.parameters["id"]?.let(::sanitizeProblemId)
                            ?: throw DomainException("common.error.notFound", DomainException.Kind.NOT_FOUND)
                        if (store.deleteOne(id, principal.user.owner, principal.user.id, principal.deviceId)) {
                            call.respond(HttpStatusCode.NoContent)
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }
                    delete("entries") {
                        val principal = call.principal<SessionPrincipal>()!!
                        store.deleteAll(principal.user.owner, principal.user.id, principal.deviceId)
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
        }
    }
}

sealed interface AddResult {
    data class Saved(val entry: ProblemEntry) : AddResult
    data class Duplicate(val entry: ProblemEntry) : AddResult
    data object Disabled : AddResult
    data object RateLimited : AddResult
    data object BadInput : AddResult
}

@Serializable
private data class StoredRecord(
    val id: String,
    val createdAt: Long,
    val kind: ProblemKind,
    val tvChoice: TvProblemChoice? = null,
    val sealedNote: String? = null,
    val deviceKind: String? = null,
    val deviceName: String? = null,
    val appVersion: String? = null,
    val serverVersion: String? = null,
    val codec: String? = null,
    val resolution: String? = null,
    val transcodeMode: String? = null,
    val firstFrameMs: Long? = null,
    val seekMs: Long? = null,
    val rebufferCount: Int? = null,
    val droppedFrames: Int? = null,
    val disconnectMs: Long? = null,
    val failureStep: String? = null,
    val failureCode: String? = null,
    val ownerDeviceId: Long? = null,
    val ownerUserId: Long,
)

@Serializable
private data class SettingsFile(val enabled: Boolean = true)

internal class ProblemStore(
    private val dir: Path,
    private val secrets: ProtectedSecrets?,
    private val clock: () -> Long,
    private val maxBytes: Long,
    private val retentionDays: Int,
    private val maxPerHour: Int,
) {
    private val journalFile: Path = dir.resolve("problems.jsonl")
    private val settingsFile: Path = dir.resolve("problems.settings.json")
    private val keyFile: Path = dir.resolve("problems.key")
    private val random = SecureRandom()
    private val rateWindows = HashMap<String, ArrayDeque<Long>>()

    private val noteKey: SecretKeySpec by lazy { loadOrCreateKey() }

    private fun loadOrCreateKey(): SecretKeySpec {
        Files.createDirectories(dir)
        val raw = secrets?.let { s ->
            val slot = s.secret("problems-note-key", keyFile.resolveSibling("problems.key.sealed"), object : PlainCopy {
                override fun read() = if (Files.exists(keyFile)) Files.readAllBytes(keyFile) else null
                override fun write(value: ByteArray?) {
                    if (value == null) Files.deleteIfExists(keyFile) else ProtectedSecrets.replace(keyFile, value)
                }
            })
            slot.read { it.size == 32 } ?: ByteArray(32).also { b ->
                random.nextBytes(b)
                slot.write(b)
            }
        } ?: if (Files.isRegularFile(keyFile)) {
            Files.readAllBytes(keyFile).takeIf { it.size == 32 } ?: generateKeyFile()
        } else {
            generateKeyFile()
        }
        return SecretKeySpec(raw, "AES")
    }

    private fun generateKeyFile(): ByteArray {
        val bytes = ByteArray(32).also(random::nextBytes)
        val tmp = dir.resolve("problems.key.tmp")
        Files.write(tmp, bytes)
        Files.move(tmp, keyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        return bytes
    }

    private fun sealNote(plain: String?): String? {
        val trimmed = plain?.trim()?.take(ProblemsApi.MAX_NOTE_CHARS)?.takeIf { it.isNotEmpty() } ?: return null
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, noteKey, GCMParameterSpec(128, iv))
        val enc = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + enc)
    }

    private fun unsealNote(sealed: String?): String? {
        if (sealed.isNullOrEmpty()) return null
        return runCatching {
            val all = Base64.getDecoder().decode(sealed)
            if (all.size <= 12) return null
            val iv = all.copyOfRange(0, 12)
            val ct = all.copyOfRange(12, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, noteKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    fun settings(): ProblemJournalSettings {
        val enabled = readEnabled()
        val used = if (Files.isRegularFile(journalFile)) Files.size(journalFile) else 0L
        return ProblemJournalSettings(enabled, used, maxBytes, retentionDays)
    }

    @Synchronized
    fun setEnabled(enabled: Boolean): ProblemJournalSettings {
        Files.createDirectories(dir)
        val tmp = dir.resolve("problems.settings.tmp")
        Files.writeString(tmp, ApiV1.json.encodeToString(SettingsFile(enabled)))
        Files.move(tmp, settingsFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        return settings()
    }

    private fun readEnabled(): Boolean {
        if (!Files.isRegularFile(settingsFile)) return true
        return runCatching { ApiV1.json.decodeFromString<SettingsFile>(Files.readString(settingsFile)).enabled }.getOrDefault(true)
    }

    @Synchronized
    fun add(input: ProblemEntryInput, userId: Long, deviceId: Long?): AddResult {
        // Auto-journal toggle controls ONLY automatic (AUTO_*) entries; manual reports always save.
        if (input.kind.isAutomatic && !readEnabled()) return AddResult.Disabled
        val id = sanitizeProblemId(input.entryId) ?: return AddResult.BadInput
        val existing = readRecords()
        existing.firstOrNull { it.id == id }?.let { return AddResult.Duplicate(it.toPublic()) }

        val now = clock()
        val bucketKey = deviceId?.let { "d:$it" } ?: "u:$userId"
        val window = rateWindows.getOrPut(bucketKey) { ArrayDeque() }
        val hourAgo = now - 3_600_000L
        while (window.isNotEmpty() && window.first() < hourAgo) window.removeFirst()
        if (window.size >= maxPerHour) return AddResult.RateLimited
        window.addLast(now)

        val record = StoredRecord(
            id = id,
            createdAt = input.createdAt?.coerceIn(now - retentionDays * 86_400_000L, now + 60_000L) ?: now,
            kind = input.kind,
            tvChoice = input.tvChoice,
            sealedNote = sealNote(input.note),
            deviceKind = sanitizeProblemWord(input.deviceKind),
            deviceName = input.deviceName?.trim()?.take(ProblemsApi.MAX_DEVICE_NAME_CHARS)?.takeIf { it.isNotEmpty() },
            appVersion = sanitizeProblemWord(input.appVersion),
            serverVersion = sanitizeProblemWord(input.serverVersion),
            codec = sanitizeProblemWord(input.codec),
            resolution = sanitizeProblemWord(input.resolution),
            transcodeMode = sanitizeProblemWord(input.transcodeMode),
            firstFrameMs = input.firstFrameMs?.coerceAtLeast(0),
            seekMs = input.seekMs?.coerceAtLeast(0),
            rebufferCount = input.rebufferCount?.coerceAtLeast(0),
            droppedFrames = input.droppedFrames?.coerceAtLeast(0),
            disconnectMs = input.disconnectMs?.coerceAtLeast(0),
            failureStep = sanitizeProblemWord(input.failureStep),
            failureCode = sanitizeProblemWord(input.failureCode),
            ownerDeviceId = deviceId,
            ownerUserId = userId,
        )
        val kept = pruneList(existing + record, now)
        writeRecords(kept)
        return AddResult.Saved(record.toPublic())
    }

    @Synchronized
    fun list(isOwner: Boolean, userId: Long, deviceId: Long?): ProblemEntryList {
        val kept = pruneList(readRecords(), clock())
        writeRecords(kept)
        val visible = kept.filter { r -> canAccess(r, isOwner, userId, deviceId) }
            .sortedByDescending { it.createdAt }
            .map { it.toPublic() }
        val used = if (Files.isRegularFile(journalFile)) Files.size(journalFile) else 0L
        return ProblemEntryList(visible, used, readEnabled())
    }

    @Synchronized
    fun deleteOne(id: String, isOwner: Boolean, userId: Long, deviceId: Long?): Boolean {
        val existing = readRecords()
        val target = existing.firstOrNull { it.id == id } ?: return false
        if (!canAccess(target, isOwner, userId, deviceId)) return false
        writeRecords(existing.filterNot { it.id == id })
        return true
    }

    @Synchronized
    fun deleteAll(isOwner: Boolean, userId: Long, deviceId: Long?) {
        if (isOwner) {
            Files.deleteIfExists(journalFile)
            return
        }
        val remaining = readRecords().filterNot { canAccess(it, false, userId, deviceId) }
        writeRecords(remaining)
    }

    @Synchronized
    fun prune() {
        if (!Files.isRegularFile(journalFile)) return
        writeRecords(pruneList(readRecords(), clock()))
    }

    private fun canAccess(r: StoredRecord, isOwner: Boolean, userId: Long, deviceId: Long?): Boolean =
        isOwner || (deviceId != null && r.ownerDeviceId == deviceId) || (deviceId == null && r.ownerDeviceId == null && r.ownerUserId == userId)

    private fun pruneList(records: List<StoredRecord>, now: Long): List<StoredRecord> {
        val cutoff = now - retentionDays * 86_400_000L
        val byAge = records.filter { it.createdAt >= cutoff }.sortedBy { it.createdAt }
        val kept = ArrayDeque<StoredRecord>()
        var bytes = 0L
        for (r in byAge.asReversed()) {
            val lineBytes = (ApiV1.json.encodeToString(r).toByteArray(Charsets.UTF_8).size + 1).toLong()
            if (kept.isNotEmpty() && bytes + lineBytes > maxBytes) break
            kept.addFirst(r)
            bytes += lineBytes
        }
        return kept.toList()
    }

    private fun readRecords(): List<StoredRecord> {
        if (!Files.isRegularFile(journalFile)) return emptyList()
        return Files.readAllLines(journalFile, Charsets.UTF_8)
            .filter { it.isNotBlank() }
            .mapNotNull { line -> runCatching { ApiV1.json.decodeFromString<StoredRecord>(line) }.getOrNull() }
    }

    private fun writeRecords(records: List<StoredRecord>) {
        if (records.isEmpty()) {
            Files.deleteIfExists(journalFile)
            return
        }
        Files.createDirectories(dir)
        val tmp = dir.resolve("problems.jsonl.tmp")
        val content = records.joinToString("\n", postfix = "\n") { ApiV1.json.encodeToString(it) }
        Files.writeString(tmp, content, Charsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
        Files.move(tmp, journalFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun StoredRecord.toPublic(): ProblemEntry = ProblemEntry(
        id = id,
        createdAt = createdAt,
        kind = kind,
        tvChoice = tvChoice,
        summary = formatProblemSummary(kind, tvChoice, resolution, droppedFrames, rebufferCount, failureStep, disconnectMs, firstFrameMs, appVersion, deviceKind),
        details = formatProblemDetails(kind, tvChoice, codec, resolution, transcodeMode, firstFrameMs, seekMs, rebufferCount, droppedFrames, disconnectMs, failureStep, failureCode, appVersion, serverVersion, deviceKind),
        note = unsealNote(sealedNote),
        deviceKind = deviceKind,
        deviceName = deviceName,
        appVersion = appVersion,
        serverVersion = serverVersion,
        codec = codec,
        resolution = resolution,
        transcodeMode = transcodeMode,
        firstFrameMs = firstFrameMs,
        seekMs = seekMs,
        rebufferCount = rebufferCount,
        droppedFrames = droppedFrames,
        disconnectMs = disconnectMs,
        failureStep = failureStep,
        failureCode = failureCode,
        ownerDeviceId = ownerDeviceId,
        ownerUserId = ownerUserId,
    )
}

private fun escHtml(s: String) = s
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private suspend fun ApplicationCall.problemsPage(
    strings: Strings,
    settings: ProblemJournalSettings,
    entries: List<ProblemEntry>,
    saved: Boolean,
    zoneId: ZoneId,
) {
    val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
    fun t(key: String) = escHtml(strings.get(lang, key))
    val timeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.forLanguageTag(lang.code))
    val rows = entries.joinToString("") { entry ->
        val noteHtml = entry.note?.takeIf { it.isNotBlank() }?.let { "<p>${escHtml(it)}</p>" }.orEmpty()
        val meta = listOfNotNull(entry.deviceName?.takeIf { it.isNotBlank() }, entry.deviceKind, entry.appVersion).joinToString(" · ")
        val time = Instant.ofEpochMilli(entry.createdAt).atZone(zoneId).format(timeFormatter)
        """<li><div><b>${escHtml(entry.summary)}</b>$noteHtml<div class=m>${escHtml(time)}${if (meta.isNotEmpty()) " · ${escHtml(meta)}" else ""}</div><details><summary class=m>${t("problems.page.details")}</summary><div class=m>${escHtml(entry.details)}</div></details></div><form method=post action="/plugins/problems/delete"><input type=hidden name=id value="${escHtml(entry.id)}"><button>${t("problems.page.delete")}</button></form></li>"""
    }
    val html = """<!doctype html><html lang=${lang.code}><head><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1">
<title>${t("problems.page.title")} · Griha Hub</title><style>
:root{color-scheme:light dark;--b:#e4e4e7;--m:#71717a}@media(prefers-color-scheme:dark){:root{--b:#27272a;--m:#a1a1aa}}
body{font:15px/1.5 ui-sans-serif,system-ui,-apple-system,"Segoe UI","Noto Sans Devanagari",sans-serif;max-width:640px;margin:2rem auto;padding:0 1rem}
form{display:grid;gap:.75rem;margin:.75rem 0}label.row{display:flex;gap:.5rem;align-items:center;font-weight:500}
button{height:2.25rem;border:0;border-radius:8px;background:#18181b;color:#fafafa;font:inherit;font-weight:500;padding:0 1rem;justify-self:start;white-space:nowrap}
ul{list-style:none;padding:0}li{display:flex;gap:1rem;justify-content:space-between;align-items:flex-start;border-top:1px solid var(--b);padding:.75rem 0}
@media(prefers-color-scheme:dark){button{background:#fafafa;color:#18181b}}.m{color:var(--m);font-size:13px}.ok{color:#16a34a}
</style></head><body><p><a href="/">← ${t("common.back")}</a></p><h1>${t("problems.page.title")}</h1>
<p class=m>${t("problems.page.privacy")}</p>${if (saved) "<p class=ok role=status>${t("common.saved")}</p>" else ""}
<form method=post action="/plugins/problems/settings">
<label class=row><input type=checkbox name=enabled ${if (settings.enabled) "checked" else ""}> ${t("problems.page.enabled")}</label>
<button>${t("common.save")}</button></form>
${if (entries.isEmpty()) "<p class=m>${t("problems.page.empty")}</p>" else "<form method=post action=\"/plugins/problems/delete-all\"><button>${t("problems.page.deleteAll")}</button></form><ul>$rows</ul>"}
</body></html>"""
    response.headers.append("Content-Security-Policy", "default-src 'self'; style-src 'unsafe-inline'")
    respondText(withCsrf(html), ContentType.Text.Html.withParameter("charset", "utf-8"))
}
