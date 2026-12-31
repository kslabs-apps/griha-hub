package com.ks.streamflix.server.http

import io.ktor.server.application.ApplicationCall

/**
 * Backend installed by `:shared:server` so [ConnectionValue] stays free of Netty in
 * `:shared:plugin-api`.
 */
interface ConnectionAttributes {
    fun <T : Any> put(call: ApplicationCall, name: String, value: T): Boolean
    fun <T : Any> take(call: ApplicationCall, name: String): T?
}

object ConnectionAttributesHolder {
    @Volatile
    var current: ConnectionAttributes = object : ConnectionAttributes {
        override fun <T : Any> put(call: ApplicationCall, name: String, value: T): Boolean = false
        override fun <T : Any> take(call: ApplicationCall, name: String): T? = null
    }
}

/**
 * One value kept on the TLS connection a request came on: only a later request on that same
 * connection reads it, and it goes when the connection closes.
 */
class ConnectionValue<T : Any>(private val name: String) {
    /** Keeps [value] on [call]'s connection (replacing one there); false when the request did not come over TLS. */
    fun put(call: ApplicationCall, value: T): Boolean = ConnectionAttributesHolder.current.put(call, name, value)

    /** The value kept on [call]'s connection, removed: it is read once. */
    fun take(call: ApplicationCall): T? = ConnectionAttributesHolder.current.take(call, name)
}
