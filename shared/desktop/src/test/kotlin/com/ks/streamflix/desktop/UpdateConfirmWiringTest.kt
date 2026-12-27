package com.ks.streamflix.desktop

import com.ks.utility.appupdate.UpdateConfirm
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Both Mac desktop apps must tell mac-swap.sh that they started and confirm once their window opens
 * (specs/app-update.md, "Keeping the previous app").
 */
class UpdateConfirmWiringTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "shared/desktop").isDirectory }

    private fun checkWired(path: String, entrySignature: String, beforeCall: String) {
        val source = File(root, path).readText()
        assertTrue("import com.ks.utility.appupdate.UpdateConfirm" in source, "$path must import UpdateConfirm")
        val entry = source.indexOf(entrySignature)
        val onStart = source.indexOf("runCatching { UpdateConfirm.onStart() }", entry)
        val target = source.indexOf(beforeCall, entry)
        assertTrue(entry >= 0 && onStart > entry && target > onStart, "$path must call runCatching { UpdateConfirm.onStart() } inside $entrySignature before $beforeCall")

        val windowBlock = source.indexOf("Window(", entry)
        val launchEffect = source.indexOf("LaunchedEffect(Unit)", windowBlock)
        val confirm = source.indexOf("UpdateConfirm.confirmStartup()", launchEffect)
        assertTrue(windowBlock > entry && launchEffect > windowBlock && confirm > launchEffect, "$path must call UpdateConfirm.confirmStartup() in LaunchedEffect(Unit) inside Window { ... }")
    }

    // issue: SF-115
    @Test fun bothDesktopAppsConfirmMacUpdatesAtStartupAndFirstWindow() {
        checkWired(
            "shared/desktop/src/main/kotlin/com/ks/streamflix/desktop/DesktopApp.kt",
            "fun runDesktopApp(",
            "runDesktop(",
        )
        checkWired(
            "shared/desktop-client/src/main/kotlin/com/ks/streamflix/client/desktop/ClientWindow.kt",
            "fun runDesktopClient(",
            "application {",
        )
        // Confirm the server app's window block sits inside runDesktop, after the Window( call.
        val server = File(root, "shared/desktop/src/main/kotlin/com/ks/streamflix/desktop/DesktopApp.kt").readText()
        val runDesktopStart = server.indexOf("internal fun runDesktop(")
        val windowStart = server.indexOf("Window(", runDesktopStart)
        val confirmCall = server.indexOf("UpdateConfirm.confirmStartup()", windowStart)
        assertTrue(confirmCall > windowStart && server.indexOf("opened(OpenDesktop(", windowStart) > confirmCall, "server confirms before reporting the window open")
        // Verify UpdateConfirm linkage and safe no-op outside a macOS app bundle.
        assertFalse(UpdateConfirm.confirmStartup())
    }
}
