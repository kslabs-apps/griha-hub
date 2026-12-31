package com.ks.streamflix.server.http

import com.ks.streamflix.api.ApiError
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.PairingApi
import com.ks.streamflix.server.domain.ServerIdentity
import com.ks.streamflix.server.domain.StreamKeys
import com.ks.streamflix.server.plugin.Core
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The remote listener (phase 2, train D; specs/remote-listener.md): a third listener, on its own
 * port, closed until [start]. TLS with the server's own key, and nothing but the listed API routes
 * for paired devices the administrator allows to connect remotely. It is a server of its own, so
 * [stop] ends everything on it while this computer's and the home network's listeners go on.
 */
class NettyRemoteListener internal constructor(
    private val core: Core,
    private val identity: ServerIdentity,
    host: String,
    limits: RemoteLimits,
    homePorts: () -> Set<Int>,
    private val pluginRoutes: () -> List<Route.() -> Unit>,
    clock: () -> Long = System::currentTimeMillis,
) : GuardedListener<Long>(host, limits, homePorts, clock), RemoteListener {
    private val acceptListeners = CopyOnWriteArrayList<(InetAddress) -> Unit>()

    private val coreRoutes = listOf(
        RemoteRoute("GET ${ApiV1.INFO}"),
        RemoteRoute("GET ${ApiV1.LIBRARIES}"),
        RemoteRoute("GET ${ApiV1.LIBRARIES}/{id}"),
        RemoteRoute("GET ${ApiV1.ITEMS}"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/details"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/image/{name}"),
        RemoteRoute("POST ${ApiV1.ITEMS}/{id}/link"),
        RemoteRoute("GET ${ApiV1.ITEMS}/{id}/stream") { call, values ->
            call.request.queryParameters["key"]?.let { (core.streamKeys.holderOf(values[0].toLong(), it) as? StreamKeys.Holder.OfDevice)?.deviceId }
        },
    )

    init {
        core.auth.onDevicesRevoked { disconnect(it) }
    }

    override suspend fun stillAllowed(holder: Long): Boolean = core.mayConnectRemotely(holder)

    /**
     * Told the caller's address of every accepted request (a device allowed to connect remotely),
     * as the limits see it: behind a trusted proxy, the one the proxy names.
     */
    override fun onAccepted(listener: (InetAddress) -> Unit) {
        acceptListeners += listener
    }

    /**
     * Opens the port (0: any free one) and returns it. Fails when it is a port of another listener
     * or in use, or when nothing says which devices may connect (viewing profiles are off).
     */
    override fun start(port: Int): Int {
        check(core.deviceViewers != null) { "Nothing says which devices may connect remotely" }
        val routes = pluginRoutes()
        val tls = ListenerTls(identity.keyStore, ServerIdentity.ALIAS) { identity.keyStorePassword.copyOf() }
        return open(port, tls, {}) { coreModule(core, routes, { -1 }, { -1 }, this@NettyRemoteListener) }
    }

    /**
     * Whether [call], on the remote listener, may go on to its route; otherwise it is answered.
     * Everything not listed is refused, and every device it names must be allowed now.
     */
    internal suspend fun admit(call: ApplicationCall, openRoutes: List<RemoteRoute>): Boolean {
        val connection = connectionOf(call)
        if (connection == null) {
            call.respond(HttpStatusCode.NotFound, ApiError("common.error.notFound"))
            return false
        }
        val from = callerOf(connection.peer, call.request.headers.getAll(HttpHeaders.XForwardedFor).orEmpty())
        val caller = countedAs(from)
        suspend fun refuse(status: HttpStatusCode, code: String, counts: Boolean): Boolean {
            if (counts) failures.failed(caller)
            call.response.headers.append(HttpHeaders.Connection, "close")
            call.respond(status, ApiError(code))
            return false
        }
        if (failures.locked(caller) || tooMany(caller)) return refuse(HttpStatusCode.TooManyRequests, "auth.error.tooManyLater", counts = false)
        if (!bodyFits(call)) return refuse(HttpStatusCode.PayloadTooLarge, "api.error.badRequest", counts = true)
        // The path as sent: one written another way (encoded, doubled slashes) matches nothing.
        val method = call.request.local.method.value
        val path = call.request.local.uri.substringBefore('?')
        val token = call.sessionToken()
        val holder = token?.takeIf { it.startsWith(PairingApi.CREDENTIAL_PREFIX) }?.let { core.auth.principal(it)?.deviceId }
        val (route, values) = (coreRoutes + openRoutes).firstNotNullOfOrNull { r -> r.match(method, path)?.let { r to it } }
            // A paired device asking for something that is only at home is not guessing.
            ?: return refuse(HttpStatusCode.NotFound, "common.error.notFound", counts = holder == null)
        // A credential that is not good is refused, whatever else the request carries.
        if (token != null && holder == null) return refuse(HttpStatusCode.Unauthorized, "auth.error.signIn", counts = true)
        val devices = setOfNotNull(holder, route.device?.invoke(call, values))
        if (devices.isEmpty()) return refuse(HttpStatusCode.Unauthorized, "auth.error.signIn", counts = true)
        if (!devices.all { core.mayConnectRemotely(it) }) return refuse(HttpStatusCode.Forbidden, "remote.error.notAllowed", counts = false)
        accept(connection, devices)
        acceptListeners.forEach { runCatching { it(from) } }
        return true
    }
}
