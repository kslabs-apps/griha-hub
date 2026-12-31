package com.ks.streamflix.server.http

import com.ks.streamflix.api.ApiError
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.server.plugin.Core
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.netty.channel.ChannelPipeline
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslHandler
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The browser listener (phase 2, train D; specs/browser-remote.md): its own port, closed until
 * [start], with a publicly trusted certificate. Nothing answers but the plugin's pages and the API
 * routes listed for browsing and playing, for a browser that signed in there: no administration,
 * setup, pairing, password sign-in or home addresses, and no paired device's credential.
 */
class NettyBrowserListener internal constructor(
    private val core: Core,
    host: String,
    limits: RemoteLimits,
    homePorts: () -> Set<Int>,
    private val pluginRoutes: () -> List<Route.() -> Unit>,
    clock: () -> Long = System::currentTimeMillis,
) : GuardedListener<String>(host, limits, homePorts, clock), BrowserListener {
    private val coreRoutes = listOf(
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/details"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/image/{name}"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/stream"),
    )

    private class Open(val site: BrowserSite) {
        val open = site.openPaths.map { RemoteRoute(it) }
        val signedIn = site.paths.map { RemoteRoute(it) }
        @Volatile var tls: SslContext = context(site.certificate)
    }

    @Volatile private var current: Open? = null

    /** The addresses this listener binds, in the order it tries them: for what else must be reachable. */
    override val bindAddresses: List<String> = bindHosts(host)

    override suspend fun stillAllowed(holder: String): Boolean = current?.site?.gate?.stillSignedIn(holder) == true

    /** Opens the port (0: any free one) for [site] and returns it. */
    @Synchronized
    override fun start(port: Int, site: BrowserSite): Int {
        stop()
        val opened = Open(site)
        val password = ByteArray(24).also(SecureRandom()::nextBytes).let { Base64.getEncoder().encodeToString(it).toCharArray() }
        // Only in memory, and only to start the listener: each connection takes [Open.tls].
        val store = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(ALIAS, site.certificate.key, password, site.certificate.chain.toTypedArray())
        }
        current = opened
        val routes = pluginRoutes() + site.pages
        val pipeline: ChannelPipeline.() -> Unit = {
            // The certificate as it is now, so a renewal needs no restart and ends no connection.
            replace("ssl", "ssl", SslHandler(opened.tls.newEngine(channel().alloc())))
        }
        return open(port, ListenerTls(store, ALIAS) { password.copyOf() }, pipeline) {
            coreModule(core, routes, { -1 }, { -1 }, browser = this@NettyBrowserListener)
        }
    }

    /** New connections get [certificate]; open ones go on with the one they have. */
    @Synchronized
    override fun renew(certificate: BrowserCertificate) {
        current?.tls = context(certificate)
    }

    private fun RemoteRoute.matches(method: String, path: String) = match(method, path) != null

    /**
     * Whether [call] may go on to its route; otherwise it is answered. Deny by default: the host
     * must be the certificate's name, the path listed, the sign-in good, and a change must come
     * from this very site.
     */
    internal suspend fun admit(call: ApplicationCall, openRoutes: List<RemoteRoute>): Boolean {
        val connection = connectionOf(call)
        val opened = current
        if (connection == null || opened == null) {
            call.respond(HttpStatusCode.NotFound, ApiError("common.error.notFound"))
            return false
        }
        val caller = countedAs(connection.peer)
        suspend fun refuse(status: HttpStatusCode, code: String, counts: Boolean = true): Boolean {
            if (counts) failures.failed(caller)
            call.response.headers.append(HttpHeaders.Connection, "close")
            call.respond(status, ApiError(code))
            return false
        }
        if (failures.locked(caller) || tooMany(caller)) return refuse(HttpStatusCode.TooManyRequests, "auth.error.tooManyLater", counts = false)
        if (!bodyFits(call)) return refuse(HttpStatusCode.PayloadTooLarge, "api.error.badRequest")
        // Only the certificate's own name, so another site's name that leads here gets nothing.
        val authority = call.request.headers[HttpHeaders.Host]?.lowercase()
        if (authority == null || !sameHost(hostOf(authority), opened.site.name)) return refuse(HttpStatusCode.Forbidden, "auth.error.host")
        val method = call.request.local.method.value
        val path = call.request.local.uri.substringBefore('?')
        // A change comes only from a page of this very site.
        val changes = method != "GET" && method != "HEAD"
        if (changes && call.request.headers[HttpHeaders.Origin]?.lowercase() != "https://$authority") {
            return refuse(HttpStatusCode.Forbidden, "auth.error.host")
        }
        if (method == "GET" && path == "/") {
            call.respondRedirect(BrowserPaths.HOME)
            return false
        }
        val token = call.request.cookies[opened.site.sessionCookie]?.ifEmpty { null }
        // Never an owner here: nothing may be managed from outside.
        val visitor = token?.let { opened.site.gate.visitor(it) }
            ?.let { BrowserVisitor(it.session, it.user.copy(owner = false), it.csrf) }
        if (opened.open.any { it.matches(method, path) }) {
            visitor?.let { call.setBrowserVisitor(it) }
            return true
        }
        val page = opened.signedIn.any { it.matches(method, path) }
        if (!page && (coreRoutes + openRoutes).none { it.matches(method, path) }) {
            return refuse(HttpStatusCode.NotFound, "common.error.notFound", counts = visitor == null)
        }
        if (visitor == null) {
            // An ended sign-in is not guessing: a page leads to the sign-in page.
            if (page && method == "GET") call.respondRedirect("${BrowserPaths.HOME}/sign-in")
            else call.respond(HttpStatusCode.Unauthorized, ApiError("auth.error.signIn"))
            return false
        }
        // Pages check the token in their form; the API in this header.
        if (changes && !page) {
            val sent = call.request.headers[BrowserPaths.CSRF_HEADER]
            if (sent == null || !MessageDigest.isEqual(sent.toByteArray(), visitor.csrf.toByteArray())) {
                return refuse(HttpStatusCode.Forbidden, "auth.error.host")
            }
        }
        call.setBrowserVisitor(visitor)
        accept(connection, setOf(visitor.session))
        return true
    }

    private companion object {
        const val ALIAS = "browser"

        /** The host of a `Host` header, without port or brackets. */
        fun hostOf(authority: String): String =
            if (authority.startsWith("[")) authority.substringAfter('[').substringBefore(']')
            else authority.substringBefore(':')

        /** The same name, or the same address however it is written (a browser shortens IPv6). */
        fun sameHost(asked: String, name: String): Boolean =
            asked.equals(name, ignoreCase = true) || literalAddress(name)?.let { it == literalAddress(asked) } == true

        fun context(certificate: BrowserCertificate): SslContext =
            SslContextBuilder.forServer(certificate.key, *certificate.chain.toTypedArray()).protocols("TLSv1.3", "TLSv1.2").build()
    }
}
