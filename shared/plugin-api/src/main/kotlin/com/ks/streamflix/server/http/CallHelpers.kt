package com.ks.streamflix.server.http

import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.User
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.domain.Principal
import com.ks.streamflix.server.domain.StreamKeys
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.SESSION_COOKIE
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.principal
import io.ktor.util.AttributeKey

/**
 * The signed-in user of a request, the token it used, and its paired device (null: a session on this
 * computer, or a [browser] on the browser listener).
 */
data class SessionPrincipal(val user: User, val token: String, val deviceId: Long? = null, val browser: Boolean = false) {
    /** Administration: the owner, on this computer only, never through a paired device or from outside. */
    val admin: Boolean get() = user.owner && deviceId == null && !browser
}

/** A paired device's request, before who watches on it is known ([DEVICE_AUTH]). */
data class DevicePrincipal(val deviceId: Long)

val LocalCall = AttributeKey<Boolean>("streamflix.local")
val HomePageCall = AttributeKey<Boolean>("streamflix.homePage")
val RemoteCall = AttributeKey<Boolean>("streamflix.remote")

/** True when the request came to the remote listener (phase 2, train D; [RemoteListener]). */
val ApplicationCall.isRemote: Boolean get() = attributes.getOrNull(RemoteCall) == true

/**
 * True when the request came to the loopback listener from this computer (plain HTTP: setup,
 * administration, the app's own window); false for the home-network TLS listener.
 */
val ApplicationCall.isLocal: Boolean get() = attributes.getOrNull(LocalCall) == true

/**
 * True when a page a plugin opened to the home network ([PluginContext.openToHomeNetwork]) is being
 * asked for there: on the home-network TLS listener, from a home address, while its gate is open.
 */
val ApplicationCall.isHomeNetworkPage: Boolean get() = attributes.getOrNull(HomePageCall) == true

/** Loopback, link-local and private addresses (RFC 1918, IPv6 unique local): never one from the internet. */
fun homeAddress(address: java.net.InetAddress): Boolean =
    address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
        address is java.net.Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc

/** Administration (the owner on this computer); everything else answers "owner only". */
fun ApplicationCall.requireAdmin() {
    if (principal<SessionPrincipal>()?.admin != true) throw DomainException("auth.error.ownerOnly", DomainException.Kind.FORBIDDEN)
}

/** The token of a request: `Authorization: Bearer <token>`, or the browser pages' cookie. */
fun ApplicationCall.sessionToken(): String? =
    request.headers[HttpHeaders.Authorization]?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
        ?.substring(7)?.trim()?.ifEmpty { null }
        ?: request.cookies[SESSION_COOKIE]?.ifEmpty { null }

/**
 * Returns [item] with cache-only summary fields ([Item.displayTitle], [Item.durationMs],
 * [Item.rating], [Item.genres] up to 2, [Item.plotLine] up to 120 chars) filled from provider
 * caches — zero network calls, zero ffprobe runs, zero blocking locks. Only checks [ItemKind.MOVIE]
 * and [ItemKind.EPISODE] so other libraries incur zero file I/O.
 */
suspend fun withDisplayTitle(core: Core, item: Item, knownPath: java.nio.file.Path? = null): Item {
    if ((!core.details.hasProviders && !core.details.hasCachedDurationProvider) || !item.available || (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE)) return item
    val file = knownPath ?: runCatching { core.libraries.storedPathOf(item.id) }.getOrNull() ?: return item
    val meta = if (core.details.hasProviders) core.details.cachedMeta(item, file) else null
    val duration = core.details.cachedDurationMs(item, file)
    if (meta == null && duration == null) return item
    val genres = meta?.genres?.take(2)?.takeIf { it.isNotEmpty() }
    val plotLine = meta?.plotLine?.let { com.ks.streamflix.server.details.normalizePlotLine(it, 120) }
    return item.copy(
        displayTitle = meta?.title ?: item.displayTitle,
        durationMs = duration ?: item.durationMs,
        rating = meta?.rating ?: item.rating,
        genres = genres ?: item.genres,
        plotLine = plotLine ?: item.plotLine,
    )
}

/**
 * The item [id] if the signed-in user may see it, else "not found". For plugins' routes inside
 * `authenticate(SESSION_AUTH)`, so every plugin keeps the same access rules as the core.
 */
suspend fun ApplicationCall.visibleItem(core: Core, id: Long): Item =
    core.access.item(principal<SessionPrincipal>()!!.user, id)

/**
 * Who may watch item [id] in this request: the signed-in principal, or the holder of the link's
 * `key` (a device still paired, a user still there), checked against the access rules now.
 */
suspend fun ApplicationCall.streamViewer(core: Core, id: Long): Principal {
    principal<SessionPrincipal>()?.let { p ->
        core.access.item(p.user, id)
        return Principal(p.user, p.deviceId)
    }
    val key = request.queryParameters["key"] ?: throw DomainException("auth.error.signIn", DomainException.Kind.UNAUTHORIZED)
    val viewer = when (val holder = core.streamKeys.holderOf(id, key)) {
        is StreamKeys.Holder.OfDevice -> core.deviceViewer(holder.deviceId, holder.userId)
        is StreamKeys.Holder.OfUser -> runCatching { core.auth.user(holder.userId) }.getOrNull()?.let { Principal(it, null) }
        null -> null
    } ?: throw DomainException("auth.error.signIn", DomainException.Kind.UNAUTHORIZED)
    // A device's link is good only on the home network; a session's only on this computer.
    if ((viewer.deviceId == null) != isLocal) throw DomainException("auth.error.signIn", DomainException.Kind.UNAUTHORIZED)
    core.access.item(viewer.user, id)
    return viewer
}

/** The MIME type of a video, photo or song file, by its extension. */
fun contentTypeOf(fileName: String): ContentType = when (fileName.substringAfterLast('.', "").lowercase()) {
    "mp4", "m4v" -> ContentType("video", "mp4")
    "mkv" -> ContentType("video", "x-matroska")
    "webm" -> ContentType("video", "webm")
    "mov" -> ContentType("video", "quicktime")
    "avi" -> ContentType("video", "x-msvideo")
    "ts", "m2ts", "mts" -> ContentType("video", "mp2t")
    "wmv" -> ContentType("video", "x-ms-wmv")
    "mpg", "mpeg" -> ContentType("video", "mpeg")
    "flv" -> ContentType("video", "x-flv")
    "ogv" -> ContentType("video", "ogg")
    "3gp" -> ContentType("video", "3gpp")
    "jpg", "jpeg" -> ContentType.Image.JPEG
    "png" -> ContentType.Image.PNG
    "gif" -> ContentType.Image.GIF
    "bmp" -> ContentType("image", "bmp")
    "mp3" -> ContentType("audio", "mpeg")
    "m4a" -> ContentType("audio", "mp4")
    "aac" -> ContentType("audio", "aac")
    "flac" -> ContentType("audio", "flac")
    "ogg", "opus" -> ContentType("audio", "ogg")
    "wav" -> ContentType("audio", "wav")
    "pdf" -> ContentType.Application.Pdf
    "txt", "log", "md" -> ContentType.Text.Plain
    "csv" -> ContentType.Text.CSV
    "json" -> ContentType.Application.Json
    "xml" -> ContentType.Application.Xml
    "html", "htm" -> ContentType.Text.Html
    "zip" -> ContentType.Application.Zip
    "doc" -> ContentType("application", "msword")
    "docx" -> ContentType("application", "vnd.openxmlformats-officedocument.wordprocessingml.document")
    "xls" -> ContentType("application", "vnd.ms-excel")
    "xlsx" -> ContentType("application", "vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    "ppt" -> ContentType("application", "vnd.ms-powerpoint")
    "pptx" -> ContentType("application", "vnd.openxmlformats-officedocument.presentationml.presentation")
    "epub" -> ContentType("application", "epub+zip")
    else -> ContentType.Application.OctetStream
}
