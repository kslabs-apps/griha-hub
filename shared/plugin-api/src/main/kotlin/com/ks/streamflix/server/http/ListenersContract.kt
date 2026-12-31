package com.ks.streamflix.server.http

import com.ks.streamflix.api.User
import io.ktor.server.application.ApplicationCall
import io.ktor.server.routing.Route
import io.ktor.util.AttributeKey
import java.net.InetAddress
import java.security.PrivateKey
import java.security.cert.X509Certificate

/** What the remote port allows (specs/remote-listener.md). */
data class RemoteLimits(
    /** Connections in all, those among them that have not yet shown a good credential, and from one address. */
    val connections: Int = 128,
    val unadmitted: Int = 48,
    val perAddress: Int = 32,
    /** A connection without an accepted request within this time is closed, the TLS handshake included. */
    val admitMillis: Long = 15_000,
    /** A connection on which nothing is read or written for this long is closed. */
    val idleMillis: Long = 5L * 60 * 1000,
    val requestsPerMinute: Int = 1_200,
    /** Refused requests from one address before it is locked out, and for how long (doubling). */
    val failures: Int = 20,
    val lockMillis: Long = 60_000,
    val longestLockMillis: Long = 60L * 60 * 1000,
    /** How often it is asked again whether connected devices may still connect. */
    val checkMillis: Long = 5_000,
    val bodyBytes: Long = 64L * 1024,
)

/**
 * One API route that also answers on the remote listener: `METHOD /path`, with `{id}` for digits,
 * `{name}` for a word and `{file}` for a file name. [device] names the device behind a request that
 * carries a key in its address and no credential.
 */
class RemoteRoute(spec: String, val device: (suspend (ApplicationCall, List<String>) -> Long?)? = null) {
    val method: String = spec.substringBefore(' ')
    val template: String = spec.substringAfter(' ')
    private val pattern: Regex = Regex(
        PLACE.split(template).map(Regex::escape).let { fixed ->
            val places = PLACE.findAll(template).map {
                when (it.groupValues[1]) {
                    "id" -> "([0-9]{1,18})"
                    "name" -> "([A-Za-z0-9_-]{1,128})"
                    else -> "([A-Za-z0-9_-]{1,64}(?:\\.[A-Za-z0-9]{1,8})?)"
                }
            }.toList()
            fixed.indices.joinToString("") { fixed[it] + places.getOrElse(it) { "" } }
        },
    )

    /** The values of the path's places, or null when this route is not [path]. */
    fun match(method: String, path: String): List<String>? =
        if (method != this.method) null else pattern.matchEntire(path)?.groupValues?.drop(1)

    private companion object {
        val PLACE = Regex("""\{(id|name|file)\}""")
    }
}

/** The addresses to try for the remote port, given the home listener's [host]. */
fun bindHosts(host: String): List<String> = if (host == "0.0.0.0") listOf("::", host) else listOf(host)

/**
 * What the limits count a caller as: an IPv4 address, or the first 64 bits of an IPv6 one, since
 * one caller usually has all the addresses behind them.
 */
fun countedAs(address: InetAddress): String =
    if (address is java.net.Inet6Address) address.address.take(8).joinToString("") { "%02x".format(it) } + "/64" else address.hostAddress

/** An address written as numbers (never a name, so nothing is looked up), or null. */
fun literalAddress(text: String): InetAddress? {
    val t = text.trim().removePrefix("[").removeSuffix("]")
    val numbers = IPV4.matches(t) && t.split('.').all { it.toInt() <= 255 }
    // With a colon, Java reads the text as an IPv6 address or refuses it; it never asks a name server.
    val six = ':' in t && IPV6.matches(t)
    return if (numbers || six) runCatching { InetAddress.getByName(t) }.getOrNull() else null
}

private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
private val IPV6 = Regex("""[0-9A-Fa-f:.]{2,45}""")

/** Remote listener contract implemented in `:shared:server`. */
interface RemoteListener {
    val port: Int?
    val listensIpv6: Boolean
    val openConnections: Int
    var trustedProxies: Set<InetAddress>

    fun onAccepted(listener: (InetAddress) -> Unit)
    fun onEnded(listener: (Set<Long>?) -> Unit)
    fun start(port: Int): Int
    fun stop()
    fun disconnect(holders: Set<Long>)
}

/** The browser pages' paths on the browser listener (specs/browser-remote.md). */
object BrowserPaths {
    const val HOME = "/browser"
    /** A page request that changes nothing needs none; an API request that changes something carries it. */
    const val CSRF_HEADER = "X-StreamFlix-CSRF"
}

/** A certificate browsers trust, with its key; [chain] starts with the server's own certificate. */
class BrowserCertificate(val key: PrivateKey, val chain: List<X509Certificate>)

/** A browser that signed in: [session] names the sign-in (never its token); [csrf] is repeated in its changes. */
class BrowserVisitor(val session: String, val user: User, val csrf: String)

/** Who is signed in, as the plugin with the browser sign-ins knows it. */
interface BrowserGate {
    /** The visitor of the session cookie [token], or null. */
    suspend fun visitor(token: String): BrowserVisitor?

    /** Whether the sign-in [session] still lasts. */
    suspend fun stillSignedIn(session: String): Boolean
}

/**
 * What the plugin puts on the browser listener: the certificate's [name] (the only host answered),
 * the pages for everyone ([openPaths], signing in) and for a signed-in browser ([paths]), as
 * `METHOD /browser…` with `{id}` for digits, and their [pages].
 */
class BrowserSite(
    val name: String,
    val certificate: BrowserCertificate,
    val sessionCookie: String,
    val gate: BrowserGate,
    val openPaths: List<String>,
    val paths: List<String>,
    val pages: Route.() -> Unit,
) {
    init {
        require((openPaths + paths).all { it.substringAfter(' ').let { p -> p == BrowserPaths.HOME || p.startsWith(BrowserPaths.HOME + "/") } }) {
            "Only the browser pages' own paths"
        }
    }
}

private val BrowserCall = AttributeKey<Boolean>("streamflix.browser")
private val Visitor = AttributeKey<BrowserVisitor>("streamflix.browserVisitor")

/** True when the request came to the browser listener (phase 2, train D; [BrowserListener]). */
val ApplicationCall.isBrowser: Boolean get() = attributes.getOrNull(BrowserCall) == true

/** The signed-in browser of a request on the browser listener; null elsewhere, or when nobody is signed in. */
val ApplicationCall.browserVisitor: BrowserVisitor? get() = attributes.getOrNull(Visitor)

/** Marks [this] call as handled by the browser listener (server core only). */
fun ApplicationCall.markBrowser() = attributes.put(BrowserCall, true)

/** Sets [visitor] on [this] call (server core only). */
fun ApplicationCall.setBrowserVisitor(visitor: BrowserVisitor) = attributes.put(Visitor, visitor)

/** Browser listener contract implemented in `:shared:server`. */
interface BrowserListener {
    val port: Int?
    val listensIpv6: Boolean
    val openConnections: Int
    val bindAddresses: List<String>

    fun onEnded(listener: (Set<String>?) -> Unit)
    fun start(port: Int, site: BrowserSite): Int
    fun renew(certificate: BrowserCertificate)
    fun stop()
    fun disconnect(holders: Set<String>)
}
