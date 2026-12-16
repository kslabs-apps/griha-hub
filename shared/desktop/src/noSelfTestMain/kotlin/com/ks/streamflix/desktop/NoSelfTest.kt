package com.ks.streamflix.desktop

import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.server.plugin.ServerPlugin

/** Production: there is no self-test (specs/self-test.md), whatever the environment says. */
@Suppress("UNUSED_PARAMETER")
internal fun selfTest(serverPlugins: () -> List<ServerPlugin>, clientPlugins: List<ClientPlugin>): Boolean = false
