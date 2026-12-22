package com.ks.streamflix.windows

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SF-058: the release workflow took the trains only from a manual run, so a tag (trains empty) built the single desktop
 * app with profiles, several servers and the client switched off. A tag now builds from gradle.properties (A and B on),
 * with both desktop apps. SF-104: a DEV build packages the servers only, unless its input asks for the client.
 */
class ReleaseTagPathTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, ".github/workflows/release.yml").exists() }
    private val workflow = File(root, ".github/workflows/release.yml").text()

    // issue: SF-058
    @Test fun gradlePropertiesSwitchOnTrainsAToDAndNoFlag() {
        val props = File(root, "gradle.properties").readLines().filter { !it.trim().startsWith("#") }
        assertTrue("streamflix.trains=A,B,C,D" in props, "a tag builds from gradle.properties: trains A to D (D73)")
        assertTrue(props.any { it.trim() == "streamflix.flags=" }, "QR and browser remote access stay off")
    }

    /** The right side of a `name: ${{ … }}` line of release.yml. */
    private fun expression(name: String) =
        workflow.lines().single { it.startsWith("      $name: \${{ ") }.substringAfter("\${{ ").substringBeforeLast(" }}")

    // issue: SF-058
    // issue: SF-104
    @Test fun aTagAndAProductionRehearsalShipBothDesktopAppsAndADevBuildOnlyWhenAsked() {
        val both = "(github.event_name != 'workflow_dispatch' || inputs.desktop-client || inputs.production-commit != '')"
        assertTrue(expression("desktop-apps").startsWith("$both && '["), "a tag, a production rehearsal or the input: both apps")
        assertEquals("!$both && ':desktop:mac' || ''", expression("mac-module"), "any other DEV build: the server only")
        assertEquals("!$both && ':desktop:windows' || ''", expression("windows-module"))
        assertContains(expression("desktop-apps"), "\"mac-module\":\":desktop:mac:client\"")
        assertContains(expression("desktop-apps"), "\"windows-module\":\":desktop:windows:client\"")
    }

    // issue: SF-104
    @Test fun theDesktopClientInputIsOffByDefault() {
        val input = workflow.substringAfter("\n      desktop-client:\n").lineSequence().takeWhile { it.startsWith("        ") }.map { it.trim() }.toList()
        assertContains(input, "default: false")
        assertContains(input, "type: boolean")
    }

    // issue: SF-109
    @Test fun ciChecksMainAndEveryPullRequest() {
        for (name in listOf("ci.yml", "ci-phase2.yml")) {
            val text = File(root, ".github/workflows/$name").text()
            assertContains(text, "  push:\n    branches: [main]\n")
            assertContains(text, "\n  pull_request:\n")
            assertTrue("pull_request.head" !in text.substringBefore("\njobs:\n"), "$name: no pull request trigger is filtered")
            for (line in text.substringAfter("\njobs:\n").lines().filter { it.trimStart().startsWith("if:") }) {
                assertTrue("pull_request.head" !in line, "$name: no pull request is skipped: $line")
            }
        }
    }

    // issue: SF-106
    @Test fun theServersDevBuildMustPassItsSelfTest() {
        // Self-tests run on real devices before the tag, never on GitHub (specs/self-test.md).
        assertFalse(Regex("(?m)^\\s*self-test").containsMatchIn(workflow))
        assertFalse("self-test" in expression("desktop-apps"))
        val required = Regex("\"([^\"]+)\"").findAll(File(root, "selftest-required.json").text()).map { it.groupValues[1] }.toList()
        val source = File(root, "shared/desktop/src/selfTestMain/kotlin/com/ks/streamflix/desktop/SelfTest.kt").text()
        val steps = Regex("\\bstep\\(\"([^\"]+)\"\\)").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals(steps, required.toSet(), "every step of the self-test is required")
        assertEquals(required.size, required.toSet().size)
    }

    // issue: SF-105
    @Test fun noPushOrPullRequestStartsAMacJob() {
        for (name in listOf("ci.yml", "ci-phase2.yml")) {
            val jobs = File(root, ".github/workflows/$name").text().substringAfter("\njobs:\n").split(Regex("(?m)^(?=  [a-z0-9-]+:$)"))
            val mac = jobs.filter { job -> job.lines().any { l -> l.trimStart().startsWith("runs-on:") && "macos-" in l } }
            assertTrue(mac.isNotEmpty(), "$name still has its macOS job for a manual run")
            for (job in mac) assertTrue(job.lines().any { it == "    if: github.event_name == 'workflow_dispatch'" }, "$name: ${job.lines().first()}")
        }
    }

    // issue: SF-058
    @Test fun typedTrainsStillOverrideTheFileOnAManualRun() {
        assertContains(workflow, "inputs.trains != '' && format('streamflix.trains={0}', inputs.trains)")
    }
}
