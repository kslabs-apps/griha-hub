package com.ks.streamflix.client

import com.ks.utility.appupdate.DesktopInstaller
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.HttpAnswer
import com.ks.utility.appupdate.Sha256
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdateHttp
import com.ks.utility.appupdate.UpdateNotVerified
import com.ks.utility.appupdate.UpdatePlatform
import com.ks.utility.appupdate.UpdateStore
import com.ks.utility.appupdate.VerifiedUpdate
import com.ks.utility.appupdate.ui.DesktopUpdateInstall
import com.ks.utility.appupdate.ui.SharedAppUpdates
import com.ks.utility.appupdate.ui.UpdateProblem
import com.ks.utility.appupdate.ui.UpdateStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A desktop update is opened only when the release's SHA256SUMS is signed by a key the app trusts and
 * lists the file. Exercises ks-core's [UpdateEngine], [DesktopInstaller], [DesktopUpdateInstall],
 * and [SharedAppUpdates].
 */
// issue: SF-114, SF-115
class SignedUpdateTest {
    private val folder = Files.createTempDirectory("signed-update").toFile()
    private val root = File(folder, "aiDevTest").apply { mkdirs() }
    private val commands = mutableListOf<List<String>>()
    private var quits = 0
    private val key = newKey()

    @AfterTest fun clean() { folder.deleteRecursively() }

    private class Case(val platform: UpdatePlatform, val osName: String, val platformKey: String, val file: String, val opened: DesktopInstaller.Opened)

    private val cases = listOf(
        Case(UpdatePlatform.MACOS_ARM64, "Mac OS X", "macos", "ks-streamflix-v2.0.0-macos-arm64.dmg", DesktopInstaller.Opened.MAC),
        Case(UpdatePlatform.WINDOWS_X64, "Windows 11", "windows", "ks-streamflix-v2.0.0-windows-x64.msi", DesktopInstaller.Opened.WINDOWS),
    )

    private class MemoryStore : UpdateStore {
        private val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    private fun newKey(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private fun sign(sums: String, by: KeyPair): String = Base64.getEncoder().encodeToString(
        Signature.getInstance("Ed25519").run { initSign(by.private); update(sums.toByteArray()); sign() },
    )
    private fun sha(text: String) = Sha256.hex(File(root, "hash").apply { writeText(text) })

    private fun makeEngine(case: Case, files: Map<String, String>, trusted: KeyPair): UpdateEngine {
        val manifest = """
            {"schema":1,"apps":{"griha-hub":{"client":{"${case.platformKey}":{"version":"2.0.0","tag":"v2.0.0","asset":"${case.file}","sha256":"${sha(files[case.file] ?: "installer")}"}}}}}
        """.trimIndent()
        val http = object : UpdateHttp {
            override fun get(url: String, headers: Map<String, String>, maxBytes: Int): HttpAnswer {
                if (url.endsWith("updates.json")) return HttpAnswer(200, manifest.toByteArray())
                val name = url.substringAfterLast('/')
                val body = files[name] ?: return HttpAnswer(404, ByteArray(0))
                return HttpAnswer(200, body.toByteArray())
            }
            override fun download(url: String, to: File, progress: (Long, Long) -> Unit) {
                val content = files.getValue(url.substringAfterLast('/'))
                to.writeText(content)
                progress(content.length.toLong(), content.length.toLong())
            }
        }
        return UpdateEngine(
            repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO)),
            app = GRIHA_HUB_MANIFEST_APP,
            part = "client",
            platform = case.platform,
            currentVersion = "1.0.0",
            store = MemoryStore(),
            http = http,
            publicKeys = listOf(Base64.getEncoder().encodeToString(trusted.public.encoded)),
        )
    }

    private fun makeInstaller(case: Case) = DesktopInstaller(
        appName = "Griha Hub Client",
        beforeQuit = {},
        osName = case.osName,
        run = { command, _ -> commands += command },
        exit = { quits++ },
        later = { _, action -> action() },
        program = { null },
    )

    private fun updateViaShared(case: Case, files: Map<String, String>, trusted: KeyPair = key): UpdateStep {
        val downloads = File(root, "downloads")
        val install = DesktopUpdateInstall("com.ks.streamflix.client", "1.0.0", downloads, makeInstaller(case))
        val updater = SharedAppUpdates(makeEngine(case, files, trusted), install, scope = CoroutineScope(Dispatchers.Unconfined))
        updater.checkNow()
        assertEquals("2.0.0", updater.state.value.news?.version)
        updater.install()
        return updater.state.value.step
    }

    private fun refused(why: String, trusted: KeyPair = key, missingAsset: Boolean = false, files: (Case) -> Map<String, String>) {
        for (case in cases) {
            commands.clear()
            quits = 0
            val step = updateViaShared(case, files(case), trusted)
            val failed = assertIs<UpdateStep.Failed>(step, "$why, ${case.osName}")
            val expected = if (missingAsset) UpdateProblem.Download else UpdateProblem.NotVerified
            assertEquals(expected, failed.problem, "$why, ${case.osName}")
            assertEquals(emptyList(), commands, "$why, ${case.osName}: nothing may be opened or run")
            assertEquals(0, quits, "$why, ${case.osName}: the app stays open")
            assertFalse(File(root, "downloads/${case.file}").exists(), "$why, ${case.osName}: the file is not kept")
        }
    }

    private fun sums(case: Case, content: String = "installer") = "${sha(content)}  ${case.file}\n"

    @Test fun aReleaseWithoutChecksumsIsRefused() = refused("no SHA256SUMS", missingAsset = true) { mapOf(it.file to "installer") }

    @Test fun aSignatureWithoutChecksumsIsRefused() =
        refused("only the signature", missingAsset = true) { mapOf(it.file to "installer", "SHA256SUMS.sig" to sign(sums(it), key)) }

    @Test fun checksumsWithoutASignatureAreRefused() =
        refused("no SHA256SUMS.sig", missingAsset = true) { mapOf(it.file to "installer", "SHA256SUMS" to sums(it)) }

    @Test fun aSignatureByAnotherKeyIsRefused() {
        val stranger = newKey()
        refused("another key") { mapOf(it.file to "installer", "SHA256SUMS" to sums(it), "SHA256SUMS.sig" to sign(sums(it), stranger)) }
        refused("not a signature") { mapOf(it.file to "installer", "SHA256SUMS" to sums(it), "SHA256SUMS.sig" to "not a signature") }
    }

    @Test fun aFileThatIsNotTheOneSignedIsRefused() {
        refused("wrong hash") { mapOf(it.file to "swapped", "SHA256SUMS" to sums(it), "SHA256SUMS.sig" to sign(sums(it), key)) }
        val other = "${"0".repeat(64)}  another-file.dmg\n"
        refused("file not listed") { mapOf(it.file to "installer", "SHA256SUMS" to other, "SHA256SUMS.sig" to sign(other, key)) }
    }

    @Test fun aSignedUpdateIsOpened() {
        for (case in cases) {
            commands.clear()
            quits = 0
            val files = mapOf(case.file to "installer", "SHA256SUMS" to sums(case), "SHA256SUMS.sig" to sign(sums(case), key))
            val engine = makeEngine(case, files, key)
            val offer = (engine.checkNow() as com.ks.utility.appupdate.UpdateAnswer.Available).offer
            val verified = engine.download(offer, File(root, "downloads"))
            val trust = DesktopInstaller.Trust(listOf(Base64.getEncoder().encodeToString(key.public.encoded)), "com.ks.streamflix.client", "1.0.0")
            val result = makeInstaller(case).install(verified.file, verified.sums, verified.signature, trust, retryFailed = true)
            assertIs<DesktopInstaller.Installation.Handed>(result, case.osName)
            assertEquals(case.opened, result.how, case.osName)
            assertTrue(commands.isNotEmpty(), "${case.osName}: handed to the system")
            assertEquals(1, quits, "${case.osName}: the app quits to be replaced")
        }
    }

    /** What the app ships with trusts the suite's keys only, and has no way round the check. */
    @Test fun theShippedInstallerNeverOpensAnUncheckedFile() {
        val shipped = DesktopUpdateInstall(
            "com.ks.streamflix.client",
            "1.0.0",
            File(root, "downloads"),
            DesktopInstaller(appName = "Griha Hub Client", beforeQuit = { error("must not quit") }),
        )
        val file = File(root, "x.dmg").apply { writeText("installer") }
        val signed = "${sha("installer")}  x.dmg\n"
        assertTrue(runCatching { shipped.install(VerifiedUpdate(file, signed.toByteArray(), "")) }.exceptionOrNull() is UpdateNotVerified)
        assertTrue(runCatching { shipped.install(VerifiedUpdate(file, signed.toByteArray(), sign(signed, key))) }.exceptionOrNull() is UpdateNotVerified)
    }
}
