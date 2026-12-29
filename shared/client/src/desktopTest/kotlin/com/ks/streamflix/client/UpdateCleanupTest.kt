package com.ks.streamflix.client

import com.ks.streamflix.client.settings.MemorySettings
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.HttpAnswer
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdateHttp
import com.ks.utility.appupdate.UpdateManifest
import com.ks.utility.appupdate.UpdatePlatform
import com.ks.utility.appupdate.VerifiedUpdate
import com.ks.utility.appupdate.ui.HandedTo
import com.ks.utility.appupdate.ui.SharedAppUpdates
import com.ks.utility.appupdate.ui.UpdateInstall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SF-026: old installers are removed at start (ks-utility KU-037); legacy `update.auto` migrates cleanly. */
class UpdateCleanupTest {
    private fun folder(vararg names: String): File = Files.createTempDirectory("upd").toFile().also { d -> names.forEach { File(d, it).writeText("x") } }

    private fun updater(version: String, dir: File, settings: MemorySettings = MemorySettings()): SharedAppUpdates {
        val http = object : UpdateHttp {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Int) = HttpAnswer(404, ByteArray(0))
            override fun download(url: String, to: File, progress: (Long, Long) -> Unit) = Unit
        }
        val engine = UpdateEngine(
            repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO)),
            app = GRIHA_HUB_MANIFEST_APP,
            part = "server",
            platform = UpdatePlatform.MACOS_ARM64,
            currentVersion = version,
            store = SettingsUpdateStore(settings),
            http = http,
        )
        val install = object : UpdateInstall {
            override fun downloadDir() = dir
            override fun install(update: VerifiedUpdate) = HandedTo.MacDiskImage
            override fun openLink(url: String) = Unit
        }
        return SharedAppUpdates(engine, install, scope = CoroutineScope(Dispatchers.Unconfined))
    }

    // issue: SF-026
    @Test fun installersOfTheRunningVersionAndOlderAreRemovedAtStartAndNewerOnesStay() {
        val dir = folder("ks-streamflix-v1.7.0-macos-arm64.dmg", "ks-streamflix-v1.8.0-macos-arm64.dmg", "ks-streamflix-v1.9.0-macos-arm64.dmg", "notes.txt")
        updater("1.8.0", dir).onAppOpened()
        assertEquals(setOf("ks-streamflix-v1.9.0-macos-arm64.dmg", "notes.txt"), dir.list()!!.toSet())
    }

    // issue: SF-026
    @Test fun aDevBuildRemovesNothing() {
        val dir = folder("ks-streamflix-v1.7.0-macos-arm64.dmg")
        updater("1.8.0-dev+abc1234", dir).onAppOpened()
        assertEquals(1, dir.list()!!.size)
    }

    @Test fun legacyUpdateAutoMigratesToUpdateAutomatic() {
        val settings = MemorySettings()
        settings.putString("update.auto", "true")
        val store = SettingsUpdateStore(settings)
        assertEquals("true", store.get(UpdateEngine.AUTOMATIC))
        store.put(UpdateEngine.AUTOMATIC, "false")
        assertEquals("false", settings.getString(UpdateEngine.AUTOMATIC))
        assertNull(settings.getString("update.auto"))
    }

    @Test fun manifestSeparatesServerAndClientParts() {
        val json = """
            {"schema":1,"apps":{"griha-hub":{
                "client":{"macos":{"version":"1.14.0","tag":"v1.14.0","asset":"ks-streamflix-v1.14.0-macos-arm64.dmg"}},
                "server":{"macos":{"version":"1.14.0","tag":"v1.14.0","asset":"ks-streamflix-v1.14.0-server-macos-arm64.dmg"}}
            }}}
        """.trimIndent()
        val repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO))
        val client = UpdateManifest.read(json, repo, GRIHA_HUB_MANIFEST_APP, "client", UpdatePlatform.MACOS_ARM64)
        val server = UpdateManifest.read(json, repo, GRIHA_HUB_MANIFEST_APP, "server", UpdatePlatform.MACOS_ARM64)
        assertNotNull(client)
        assertNotNull(server)
        assertEquals("ks-streamflix-v1.14.0-macos-arm64.dmg", client.asset)
        assertEquals("ks-streamflix-v1.14.0-server-macos-arm64.dmg", server.asset)
        assertTrue(client.asset != server.asset)
    }

    // issue: SF-103
    @Test fun failedAutomaticCheckDoesNotOverwriteLastSuccessTime() {
        var now = 1_000_000_000L
        val settings = MemorySettings()
        val store = SettingsUpdateStore(settings)
        store.put(UpdateEngine.AUTOMATIC, "true")
        val http = object : UpdateHttp {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Int) = HttpAnswer(503, ByteArray(0))
            override fun download(url: String, to: File, progress: (Long, Long) -> Unit) = Unit
        }
        val engine = UpdateEngine(
            repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO)),
            app = GRIHA_HUB_MANIFEST_APP,
            part = "client",
            platform = UpdatePlatform.ANDROID,
            currentVersion = "1.0.0",
            store = store,
            http = http,
            now = { now },
        )
        engine.checkAutomatically()
        assertNull(settings.getString(UpdateEngine.LAST_SUCCESS), "a failed attempt is not recorded as a success")
        assertNotNull(settings.getString(UpdateEngine.LAST_ATTEMPT), "attempt time is recorded to throttle retries")
    }
}
