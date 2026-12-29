package com.ks.streamflix.client

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.ConnectScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Size tests (specs/responsive-ui.md): the Connect screen, with the explanation of the local network
 * question, at a compact, a medium and an expanded size and at 200% scale; the address field and
 * Connect stay reachable and nothing sticks out of the window sideways.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ConnectScreenSizeTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private val apps = TestApps()
    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    /** ProvideLanguage changes it for the whole JVM, and other tests read English. */
    private val locale = java.util.Locale.getDefault()
    @AfterTest fun tearDown() {
        java.util.Locale.setDefault(locale)
        apps.release(main)
    }

    /** The client pairs; the server app does not, and its Connect screen does not say what the client is for. */
    private class ClientHost : PlatformHost by LocalNetworkHost() {
        override val pairing = object : DevicePairing {
            override val deviceName = "Test"
            override fun trust(serverId: String) = Unit
            override fun trustOnly(serverId: String?) = Unit
            override fun transport(serverId: String): HttpTransport = error("not used")
            override suspend fun begin(server: String) = Unit
            override suspend fun pair(client: com.ks.streamflix.client.net.StreamflixClient, pin: String, name: String): PairedServer = error("not used")
        }
    }

    private fun check(widthDp: Int, heightDp: Int, scale: Float, needsAsking: Boolean, error: String? = null, host: PlatformHost = LocalNetworkHost()) = runDesktopComposeUiTest((widthDp * scale).toInt(), (heightDp * scale).toInt()) {
        val vm = apps.keep(AppViewModel(host, emptyList()))
        val state = UiState(searchNeedsAsking = needsAsking, error = error)
        setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(scale, fontScale = 1f)) {
                StreamflixTheme(isTv = false) { ConnectScreen(vm, state) }
            }
        }
        val root = widthDp * scale
        for (text in listOf("Connect to a server", "Server address", "Connect", if (needsAsking) "Find servers" else "Search again")) {
            val node = onNodeWithText(text, useUnmergedTree = true)
            node.performScrollTo().assertIsDisplayed()
            val bounds = node.getBoundsInRoot()
            assertTrue(bounds.left.value >= 0f && bounds.right.value <= widthDp.toFloat() + 0.5f, "$text sticks out sideways at ${widthDp}x$heightDp dp, scale $scale: $bounds (root $root)")
        }
    }

    // issue: SF-023
    @Test fun compactMediumAndExpandedSizesKeepEverythingReachable() {
        for (needs in listOf(false, true)) {
            check(360, 640, 1f, needs)   // a phone
            check(360, 640, 1f, needs, host = ClientHost())
            check(480, 360, 1.5f, needs, host = ClientHost())
            check(320, 480, 2f, needs)   // a small phone at 200% scale
            check(700, 900, 1f, needs)   // a tablet or a small window
            check(1280, 720, 1f, needs)  // a TV, a window
            check(1280, 360, 1f, needs)  // a phone held sideways
            check(480, 360, 1f, needs, error = "client.error.serverAppOnly")  // the desktop minimum, with the longest error
            check(480, 360, 1.5f, needs, error = "client.error.serverAppOnly")  // Windows at 150%
        }
    }

    // issue: SF-065
    @Test fun connectButtonFitsWithoutScrollingAt125And150PercentInSmallWindows() {
        for (host in listOf(LocalNetworkHost(), ClientHost())) for (language in listOf("en", "hi")) for (scale in listOf(1f, 1.25f, 1.5f)) runDesktopComposeUiTest((480 * scale).toInt(), (360 * scale).toInt()) {
            val vm = apps.keep(AppViewModel(host, emptyList()))
            val state = UiState(searchNeedsAsking = false)
            setContent {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(scale, fontScale = 1f)) {
                    ProvideLanguage(language) { StreamflixTheme(isTv = false) { ConnectScreen(vm, state) } }
                }
            }
            val connect = onNodeWithText(if (language == "hi") "कनेक्ट करें" else "Connect", useUnmergedTree = true)
            connect.assertIsDisplayed()
            val bounds = connect.getBoundsInRoot()
            assertTrue(bounds.bottom.value <= 360f + 0.5f, "Connect clipped at scale $scale in $language (${host::class.simpleName}): bottom=${bounds.bottom}")
        }
    }

    // issue: SF-110
    @Test fun theClientSaysWhatItIsForAndTheServerAppDoesNot() {
        for ((host, shown) in listOf(ClientHost() to 1, LocalNetworkHost() to 0)) runDesktopComposeUiTest(800, 700) {
            val vm = apps.keep(AppViewModel(host, emptyList()))
            setContent { ProvideLanguage("en") { StreamflixTheme(isTv = false) { ConnectScreen(vm, UiState()) } } }
            onAllNodesWithText("Griha Hub Client plays films and music from your home server.").assertCountEquals(shown)
            onAllNodesWithText("Griha Hub Server on the computer with your films", substring = true).assertCountEquals(1)
        }
    }

    @Test fun settingsFromConnectOpensWithoutSignOutAndReturnsToConnect() = runDesktopComposeUiTest(900, 700) {
        val vm = apps.keep(AppViewModel(ClientHost(), emptyList()))
        setContent {
            ProvideLanguage("en") {
                StreamflixTheme(isTv = false) {
                    com.ks.streamflix.client.ui.StreamflixApp(vm)
                }
            }
        }
        // Start directly at Connect screen (as on an unpaired TV/phone).
        vm.changeServer()
        waitForIdle()
        onNodeWithText("Settings").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithText("Appearance").assertIsDisplayed()
        onAllNodesWithText("Sign out").assertCountEquals(0)
        onAllNodesWithText("Server and profile").assertCountEquals(0)
        onNodeWithText("← Back").performClick()
        waitForIdle()
        onNodeWithText("Connect to a server").assertIsDisplayed()
    }
}
