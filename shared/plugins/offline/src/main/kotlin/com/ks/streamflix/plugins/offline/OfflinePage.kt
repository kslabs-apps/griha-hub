package com.ks.streamflix.plugins.offline

import com.ks.streamflix.api.Device
import com.ks.streamflix.api.OfflineCaps
import com.ks.streamflix.api.OfflineExpiry
import com.ks.streamflix.api.OfflineUnit
import com.ks.streamflix.server.http.SessionPrincipal
import com.ks.streamflix.server.http.postedForm
import com.ks.streamflix.server.http.withCsrf
import com.ks.streamflix.server.lang.Language
import com.ks.streamflix.server.lang.Strings
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.LANG_COOKIE
import com.ks.streamflix.server.plugin.SESSION_AUTH
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** One device's offline downloads, for the administrator on the server computer: caps and expiry, each a drop-down. */
internal class OfflinePage(private val core: Core, private val strings: Strings, private val policies: OfflinePolicies) {
    companion object {
        const val PATH = "/plugins/offline/devices/{id}"

        /** The values the cap drop-downs offer (a saved one that is not among them is added). */
        val CAP_CHOICES = listOf(0, 1, 2, 3, 5, 10, 15, 20, 25, 50, 100)

        private val PRESETS = listOf(
            "30d" to OfflineExpiry(amount = 30, unit = OfflineUnit.DAYS),
            "3m" to OfflineExpiry(amount = 3, unit = OfflineUnit.MONTHS),
            "1y" to OfflineExpiry(amount = 1, unit = OfflineUnit.YEARS),
            "never" to OfflineExpiry(never = true),
        )

        fun choiceOf(expiry: OfflineExpiry) = if (expiry.never) "never" else PRESETS.firstOrNull { it.second == expiry }?.first ?: "custom"

        /** The expiry a posted form asks for; null when it is not a valid one. */
        fun expiryOf(form: Parameters): OfflineExpiry? {
            val choice = form["expiry"]
            if (choice != "custom") return PRESETS.firstOrNull { it.first == choice }?.second
            val amount = form["amount"]?.trim()?.toIntOrNull()?.takeIf { it in OfflineExpiry.MIN_AMOUNT..OfflineExpiry.MAX_AMOUNT } ?: return null
            val unit = OfflineUnit.entries.firstOrNull { it.name == form["unit"] } ?: return null
            return OfflineExpiry(amount = amount, unit = unit)
        }

        /** The caps a posted form asks for; null when one is not a valid number. */
        fun capsOf(form: Parameters): OfflineCaps? {
            fun cap(name: String) = form[name]?.toIntOrNull()?.takeIf { it in 0..OfflineCaps.MAX }
            return OfflineCaps(cap("movies") ?: return null, cap("seasons") ?: return null, cap("albums") ?: return null, cap("documents") ?: return null)
        }
    }

    fun routes(route: Route) = with(route) {
        authenticate(SESSION_AUTH, optional = true) {
            get(PATH) {
                if (!call.admin()) return@get
                val device = call.device() ?: return@get
                call.page(device)
            }
            post(PATH) {
                if (!call.admin()) return@post
                // The CSRF token and a same-origin Origin (specs/plan-phase1-security.md).
                val form = call.postedForm() ?: return@post
                val device = call.device() ?: return@post
                val caps = capsOf(form)
                val expiry = expiryOf(form)
                val link = PATH.replace("{id}", device.id.toString())
                if (caps == null || expiry == null) return@post call.respondRedirect("$link?error=1")
                policies.update(device) { it.copy(caps = caps, expiry = expiry) }
                call.respondRedirect("$link?saved=1")
            }
        }
    }

    private suspend fun ApplicationCall.admin(): Boolean {
        val principal = principal<SessionPrincipal>()
        if (principal == null) respondRedirect("/login")
        else if (!principal.admin) respondText("", status = HttpStatusCode.Forbidden)
        return principal?.admin == true
    }

    private suspend fun ApplicationCall.device(): Device? {
        val id = parameters["id"]?.toLongOrNull()
        val found = core.auth.devices().firstOrNull { it.id == id }
        if (found == null) respondText("", status = HttpStatusCode.NotFound)
        return found
    }

    private suspend fun ApplicationCall.page(device: Device) {
        val lang = Language.resolve(request.cookies[LANG_COOKIE], request.headers[HttpHeaders.AcceptLanguage])
        fun t(key: String, params: Map<String, Any> = emptyMap()) = esc(strings.get(lang, key, params))
        val rules = policies.of(device)
        val choice = choiceOf(rules.expiry)
        fun option(value: String, label: String, selected: String) = "<option value=\"$value\"${if (value == selected) " selected" else ""}>$label</option>"
        fun row(id: String, label: String, control: String) = "<div class=row><label for=$id>$label</label>$control</div>"
        fun cap(name: String, value: Int) = row(
            name, t("offline.page.$name"),
            "<select id=$name name=$name>" + (CAP_CHOICES + value).distinct().sorted().joinToString("") { option("$it", "$it", "$value") } + "</select>",
        )
        val html = buildString {
            append("<!doctype html><html lang=${lang.code}><head><meta charset=utf-8><meta name=viewport content=\"width=device-width, initial-scale=1\">")
            append("<title>${t("offline.page.title")} · Griha Hub</title><style>$CSS</style></head><body>")
            append("<p><a href=\"/\">← ${t("common.back")}</a></p><h1>${t("offline.page.title")}</h1>")
            append("<p class=m>${esc(device.name)} · ${esc(device.userName)}</p>")
            if (request.queryParameters["saved"] != null) append("<p role=status>${t("offline.page.saved")}</p>")
            if (request.queryParameters["error"] != null) append("<p class=e role=alert>${t("offline.page.badValue")}</p>")
            append("<form method=post action=\"${PATH.replace("{id}", device.id.toString())}\">")
            append("<section><h2>${t("offline.page.caps")}</h2><p class=m>${t("offline.page.capsHelp")}</p>")
            append(cap("movies", rules.caps.movies) + cap("seasons", rules.caps.seasons) + cap("albums", rules.caps.albums) + cap("documents", rules.caps.documents))
            append("</section><section><h2>${t("offline.page.expiry")}</h2><p class=m>${t("offline.page.expiryHelp")}</p>")
            append(row("expiry", t("offline.page.keep"), "<select id=expiry name=expiry>" +
                option("30d", t("offline.page.days30"), choice) + option("3m", t("offline.page.months3"), choice) +
                option("1y", t("offline.page.year1"), choice) + option("never", t("offline.page.never"), choice) +
                option("custom", t("offline.page.custom"), choice) + "</select>"))
            append(row("amount", t("offline.page.amount"), "<input id=amount name=amount type=number min=1 max=999 value=\"${rules.expiry.amount}\">"))
            append(row("unit", t("offline.page.unit"), "<select id=unit name=unit>" +
                OfflineUnit.entries.joinToString("") { option(it.name, t("offline.page.unit.${it.name.lowercase()}"), rules.expiry.unit.name) } + "</select>"))
            val seen = rules.lastCheckIn?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag(lang.code)).format(Date(it)) }
            append("<p class=m>${if (seen == null) t("offline.page.noCheckIn") else t("offline.page.lastCheckIn", mapOf("time" to seen))}</p>")
            append("</section><button>${t("common.save")}</button></form></body></html>")
        }
        response.header("X-Content-Type-Options", "nosniff")
        response.header("Cache-Control", "no-store")
        response.header("Content-Security-Policy", "default-src 'self'; style-src 'unsafe-inline'")
        respondText(withCsrf(html), ContentType.Text.Html.withParameter("charset", "utf-8"))
    }
}

private val CSS = """
:root{color-scheme:light dark;--b:#e4e4e7;--m:#71717a}@media(prefers-color-scheme:dark){:root{--b:#27272a;--m:#a1a1aa}}
body{font:15px/1.5 ui-sans-serif,system-ui,-apple-system,"Segoe UI","Noto Sans Devanagari",sans-serif;max-width:640px;margin:2rem auto;padding:0 1rem}
a{color:inherit}h2{font-size:1.05rem;margin:0 0 .25rem}section{border:1px solid var(--b);border-radius:12px;padding:14px;margin:14px 0}
.row{display:flex;flex-wrap:wrap;gap:.5rem;align-items:center;justify-content:space-between;padding:10px 0;border-top:1px solid var(--b)}
input,select{height:2.25rem;padding:0 .75rem;border:1px solid var(--b);border-radius:8px;background:transparent;color:inherit;font:inherit;min-width:12rem;box-sizing:border-box}
button{height:2.25rem;border:0;border-radius:8px;background:#18181b;color:#fafafa;font:inherit;font-weight:500;padding:0 1rem}
@media(prefers-color-scheme:dark){button{background:#fafafa;color:#18181b}option{background:#18181b}}
.m{color:var(--m);font-size:13px}.e{color:#dc2626}
""".trimIndent().replace("\n", "")

private fun esc(s: String) = buildString {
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
}
