package com.ks.streamflix.server.http

import io.ktor.server.application.ApplicationCall
import io.ktor.server.netty.NettyApplicationCall
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.RoutingPipelineCall
import io.netty.channel.Channel
import io.netty.handler.ssl.SslHandler
import io.netty.util.AttributeKey

/** Netty-backed implementation of [ConnectionAttributes], installed by `StreamflixServer`. */
internal object NettyConnectionAttributes : ConnectionAttributes {
    private val keys = java.util.concurrent.ConcurrentHashMap<String, AttributeKey<Any>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> keyFor(name: String): AttributeKey<T> =
        keys.computeIfAbsent(name) { AttributeKey.valueOf("streamflix.$it") } as AttributeKey<T>

    override fun <T : Any> put(call: ApplicationCall, name: String, value: T): Boolean {
        val channel = call.tlsChannel() ?: return false
        channel.attr(keyFor<T>(name)).set(value)
        return true
    }

    override fun <T : Any> take(call: ApplicationCall, name: String): T? =
        call.tlsChannel()?.attr(keyFor<T>(name))?.getAndSet(null)
}

private fun ApplicationCall.tlsChannel(): Channel? =
    nettyChannel()?.takeIf { it.pipeline().get(SslHandler::class.java) != null }

/** The connection [this] request came on. */
internal fun ApplicationCall.nettyChannel(): Channel? {
    var call: Any = this
    while (true) {
        call = when (call) {
            is RoutingCall -> call.pipelineCall
            is RoutingPipelineCall -> call.engineCall
            else -> break
        }
    }
    return (call as? NettyApplicationCall)?.context?.channel()
}
