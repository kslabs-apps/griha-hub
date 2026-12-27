package com.ks.streamflix.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains

/** G2 (Spec 17 B13, first half): all four desktop builds bound Java's heap and return free memory. */
class DesktopHeapFlagsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "desktop/mac").isDirectory }
    private val required = listOf("-XX:+UseG1GC", "-Xms64m", "-Xmx512m", "-XX:MinHeapFreeRatio=20", "-XX:MaxHeapFreeRatio=40")

    @Test fun allDesktopAppsSetHeapCapAndShrinkRatios() {
        val builds = listOf(
            "desktop/mac/build.gradle.kts",
            "desktop/mac/client/build.gradle.kts",
            "desktop/windows/build.gradle.kts",
            "desktop/windows/client/build.gradle.kts",
        )
        for (path in builds) {
            val text = File(root, path).readText()
            for (flag in required) assertContains(text, "\"$flag\"", message = "$path missing $flag")
        }
    }
}
