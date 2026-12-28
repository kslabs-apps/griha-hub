package com.ks.streamflix.client.desktop

import com.ks.streamflix.client.GRIHA_HUB_MANIFEST_APP
import com.ks.streamflix.client.GRIHA_HUB_REPO
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.secrets.FakeStore
import com.ks.streamflix.client.DesktopVariant
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.UpdateManifest
import com.ks.utility.appupdate.UpdatePlatform
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientStorageTest {
    @Test fun theCredentialGoesIntoAFileOnlyItsOwnerReads() {
        val folder = Files.createTempDirectory("sf-client").resolve("data")
        val plain = MemorySettings()
        val file = folder.resolve("credential")
        val settings = ClientSettings(plain, PrivateFile(file))
        settings.putString(SettingKeys.SERVER, "https://host:8742")
        settings.putString(SettingKeys.TOKEN, "first")
        settings.putString(SettingKeys.TOKEN, "secret")
        assertEquals("secret", settings.getString(SettingKeys.TOKEN))
        assertEquals("https://host:8742", plain.getString(SettingKeys.SERVER))
        assertNull(plain.getString(SettingKeys.TOKEN), "never with the plain settings")
        if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder)))
        }
        assertEquals(listOf("credential"), Files.list(folder).use { s -> s.map { it.fileName.toString() }.toList() })
        settings.putString(SettingKeys.TOKEN, null)
        assertNull(settings.getString(SettingKeys.TOKEN))
        assertFalse(Files.exists(file))
    }

    @Test fun withASecureStoreTheCredentialFileIsMovedThere() {
        val folder = Files.createTempDirectory("sf-client")
        val store = FakeStore()
        val file = folder.resolve("credential-1")
        ClientSettings(MemorySettings(), PrivateFile(folder.resolve("credential"))).putString(SettingKeys.credential("1"), "secret")
        store.locked = true
        assertEquals("secret", clientSettings(MemorySettings(), folder, store).getString(SettingKeys.credential("1")))
        assertTrue(Files.exists(file), "kept while the store refuses")
        store.locked = false
        assertEquals("secret", clientSettings(MemorySettings(), folder, store).getString(SettingKeys.credential("1")))
        assertFalse(Files.exists(file))
        assertEquals("secret", clientSettings(MemorySettings(), folder, store).getString(SettingKeys.credential("1")))
    }

    @Test fun theClientSharesNoIdentityWithTheServer() {
        for (dev in listOf(false, true)) {
            val client = ClientApp(dev)
            val server = DesktopVariant(dev, trainA = true)
            assertTrue(client.name != server.appName || client.id != server.appName, "the data folder is the ID's")
            assertTrue(client.id != server.id)
            assertTrue(client.settingsNode != server.settingsNode)
            assertEquals(if (dev) "Griha Hub Server DEV" else "Griha Hub Server", server.displayName)
            // The server's data folder and start-at-login names stay.
            assertEquals(if (dev) "KS StreamFlix DEV" else "KS StreamFlix", server.appName)
        }
        assertEquals("com.ks.streamflix.client.dev", ClientApp(true).id)
    }

    @Test fun eachAppTakesOnlyItsOwnManifestPart() {
        val json = """
            {"schema":1,"apps":{"griha-hub":{
                "client":{
                    "macos":{"version":"1.6.0","tag":"v1.6.0","asset":"ks-streamflix-v1.6.0-macos-arm64.dmg"},
                    "windows":{"version":"1.6.0","tag":"v1.6.0","asset":"ks-streamflix-v1.6.0-windows-x64.msi"}
                },
                "server":{
                    "macos":{"version":"1.6.0","tag":"v1.6.0","asset":"ks-streamflix-v1.6.0-server-macos-arm64.dmg"},
                    "windows":{"version":"1.6.0","tag":"v1.6.0","asset":"ks-streamflix-v1.6.0-server-windows-x64.msi"}
                }
            }}}
        """.trimIndent()
        val repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO))
        fun asset(platform: UpdatePlatform, server: Boolean) =
            UpdateManifest.read(json, repo, GRIHA_HUB_MANIFEST_APP, if (server) "server" else "client", platform)?.asset
        assertEquals("ks-streamflix-v1.6.0-server-macos-arm64.dmg", asset(UpdatePlatform.MACOS_ARM64, true))
        assertEquals("ks-streamflix-v1.6.0-macos-arm64.dmg", asset(UpdatePlatform.MACOS_ARM64, false))
        assertEquals("ks-streamflix-v1.6.0-server-windows-x64.msi", asset(UpdatePlatform.WINDOWS_X64, true))
        assertEquals("ks-streamflix-v1.6.0-windows-x64.msi", asset(UpdatePlatform.WINDOWS_X64, false))
    }

    // issue: SF-072
    @Test fun releaseFilesNamedAfterTheHomeHubRenameAreStillAcceptedByManifest() {
        val json = """
            {"schema":1,"apps":{"griha-hub":{
                "client":{
                    "macos":{"version":"1.11.0","tag":"v1.11.0","asset":"ks-homehub-v1.11.0-macos-arm64.dmg"},
                    "windows":{"version":"1.11.0","tag":"v1.11.0","asset":"ks-homehub-v1.11.0-windows-x64.msi"}
                },
                "server":{
                    "macos":{"version":"1.11.0","tag":"v1.11.0","asset":"ks-homehub-v1.11.0-server-macos-arm64.dmg"},
                    "windows":{"version":"1.11.0","tag":"v1.11.0","asset":"ks-homehub-v1.11.0-server-windows-x64.msi"}
                }
            }}}
        """.trimIndent()
        val repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO))
        fun asset(platform: UpdatePlatform, server: Boolean) =
            UpdateManifest.read(json, repo, GRIHA_HUB_MANIFEST_APP, if (server) "server" else "client", platform)?.asset
        assertEquals("ks-homehub-v1.11.0-server-macos-arm64.dmg", asset(UpdatePlatform.MACOS_ARM64, true))
        assertEquals("ks-homehub-v1.11.0-macos-arm64.dmg", asset(UpdatePlatform.MACOS_ARM64, false))
        assertEquals("ks-homehub-v1.11.0-server-windows-x64.msi", asset(UpdatePlatform.WINDOWS_X64, true))
        assertEquals("ks-homehub-v1.11.0-windows-x64.msi", asset(UpdatePlatform.WINDOWS_X64, false))
    }
}
