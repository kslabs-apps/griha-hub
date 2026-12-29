package com.ks.streamflix.windows

import com.ks.streamflix.api.DiscoveryAnswer
import com.ks.streamflix.api.DiscoveryApi
import com.ks.streamflix.client.DesktopVariant
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The apps are called Griha Hub Client and Griha Hub Server; everything an installed copy is found by keeps its first name (specs/names.md): the data
 * stays, older clients find the server, and a new installer replaces the old program.
 */
class NamesTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ks-suite.json").exists() }
    private fun text(path: String) = File(root, path).text()

    // issue: SF-108
    @Test fun peopleSeeTheNewName() {
        for (dev in listOf(false, true)) {
            val suffix = if (dev) " DEV" else ""
            assertEquals("Griha Hub Server$suffix", DesktopVariant(dev, trainA = true).displayName)
            assertEquals("Griha Hub$suffix", DesktopVariant(dev, trainA = false).displayName)
        }
        for (app in listOf("mac", "windows")) {
            assertContains(text("desktop/$app/build.gradle.kts"), "\"Griha Hub Server\" else \"Griha Hub\"")
        }
        val languageFiles = File(root, "shared").walkTopDown().onEnter { it.name != "build" }.filter { it.parentFile.name == "lang" && it.extension == "json" }.toList()
        assertTrue(languageFiles.size > 10, "the language files are read")
        for (file in languageFiles) assertFalse("StreamFlix" in file.text(), "$file still has the old name")
    }

    // issue: SF-110
    @Test fun theClientSaysThatItIsTheClient() {
        for (app in listOf("mac", "windows")) {
            assertContains(text("desktop/$app/client/build.gradle.kts"), "packageName = if (dev) \"Griha Hub Client DEV\" else \"Griha Hub Client\"")
        }
        assertContains(text("shared/desktop-client/src/main/kotlin/com/ks/streamflix/client/desktop/ClientApp.kt"), "val name = if (dev) \"Griha Hub Client DEV\" else \"Griha Hub Client\"")
        // The phone and Google TV: the app's name, and a shorter one under its icon, which a launcher would cut.
        val android = text("build.gradle.kts")
        assertContains(android, "manifestPlaceholders[\"appLabel\"] = if (devVariant) \"Griha Hub Client DEV\" else \"Griha Hub Client\"")
        assertContains(android, "manifestPlaceholders[\"launcherLabel\"] = if (devVariant) \"Griha Client DEV\" else \"Griha Client\"")
        val manifest = text("shared/client/src/androidMain/AndroidManifest.xml")
        assertContains(manifest.substringAfter("<application").substringBefore('>'), "android:label=\"\${appLabel}\"")
        assertContains(manifest.substringAfter("<activity").substringBefore('>'), "android:label=\"\${launcherLabel}\"")
        val clientBuild = text("release-build-client.json")
        assertContains(clientBuild, "\"app\": \"griha-hub-client\"")
        assertContains(clientBuild, "Griha Hub Client.app")
        assertContains(clientBuild, ":desktop:mac:client:")
        assertContains(clientBuild, ":desktop:windows:client:")
    }

    // issue: SF-110
    @Test fun aTextThatSendsTheReaderToAnAppSaysWhichOne() {
        for (language in listOf("en", "hi")) {
            fun shown(file: String, key: String) = text("$file/$language.json").lines().single { it.trim().startsWith("\"$key\":") }
            val client = "shared/client/src/commonMain/lang"
            for (key in listOf("client.connect.purpose", "client.error.serverAppOnly", "client.error.updateApp", "client.player.engineMissing")) assertContains(shown(client, key), "Griha Hub Client")
            for (key in listOf("client.connect.none", "client.pair.intro", "client.error.updateServer", "client.error.oldServer")) assertContains(shown(client, key), "Griha Hub Server")
            for (key in listOf("qr.page.scan", "qr.page.linkHelp")) assertContains(shown("shared/plugins/qr-pairing/src/main/lang", key), "Griha Hub Client")
            assertContains(shown("shared/plugins/web/src/main/lang", "web.devices.enterPin"), "Griha Hub Client")
            assertContains(shown("shared/plugins/web/src/main/lang", "web.setup.intro"), "Griha Hub Server")
        }
    }

    // issue: SF-108
    @Test fun anInstalledServerKeepsItsDataAndSettings() {
        assertEquals("KS StreamFlix", DesktopVariant(dev = false).appName, "the data folder and the Windows start-at-login value")
        assertEquals("com.ks.streamflix", DesktopVariant(dev = false).id, "the Mac's start-at-login item")
        assertEquals("com/ks/streamflix/client", DesktopVariant(dev = false).settingsNode)
        assertContains(text("desktop/mac/src/main/kotlin/com/ks/streamflix/mac/Main.kt"), "\"Application Support\", DesktopVariant.current.appName")
        assertContains(text("desktop/windows/src/main/kotlin/com/ks/streamflix/windows/Main.kt"), "DesktopVariant.current.appName)")
        assertEquals("KS StreamFlix (home network)", WindowsFirewall.ruleName(false))
    }

    // issue: SF-108
    @Test fun anInstallerReplacesTheOldProgram() {
        assertContains(text("desktop/windows/build.gradle.kts"), "else \"b7e3c2d1-5a64-4f0e-9d8b-3c2a1f6e4b57\"")
        assertContains(text("desktop/windows/client/build.gradle.kts"), "else \"f2e638d9-310f-4d68-9e12-61ee0dbb62e1\"")
        assertContains(text("desktop/mac/build.gradle.kts"), "else \"com.ks.streamflix\"")
        assertContains(text("desktop/mac/client/build.gradle.kts"), "else \"com.ks.streamflix.client\"")
        val serverBuild = text("release-build.json")
        val clientBuild = text("release-build-client.json")
        assertContains(serverBuild, "\"renamedFrom\": \"KS StreamFlix Server\"")
        assertContains(serverBuild, "ks-streamflix-v{version}-server-")
        assertContains(clientBuild, "\"renamedFrom\": \"KS StreamFlix\"")
        assertContains(clientBuild, "ks-streamflix-v{version}-")
        val releaseYml = text(".github/workflows/release.yml")
        assertContains(releaseYml, "\n      app-name: ks-streamflix\n", message = "the release files' names")
        assertContains(releaseYml, "\n      renamed-from: \"KS StreamFlix, Griha Hub\"\n")
    }

    // issue: SF-108
    @Test fun anOlderClientStillFindsTheServer() {
        assertEquals("KS-STREAMFLIX-WHO-IS-THERE/1", DiscoveryApi.QUESTION)
        assertEquals(8742, DiscoveryApi.PORT)
        assertEquals("Home|8742|id", DiscoveryAnswer("Home", 8742, "2.0.0", serverId = "id").let { "${it.name}|${it.port}|${it.serverId}" })
    }
}
