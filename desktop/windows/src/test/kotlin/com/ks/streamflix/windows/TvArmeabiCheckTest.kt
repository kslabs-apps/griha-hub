package com.ks.streamflix.windows

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies the TV APK armeabi-v7a check logic and its wiring in root build.gradle.kts. */
class TvArmeabiCheckTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ks-suite.json").exists() }

    /** Mirrors `VerifyTvArmeabiV7a.check(apk)` in root `build.gradle.kts`. */
    private fun checkTvArmeabiV7a(apk: File): List<String> = ZipFile(apk).use { zip ->
        val names = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
        val arm64 = names.filter { it.startsWith("lib/arm64-v8a/") && it.endsWith(".so") }
            .map { it.substringAfter("lib/arm64-v8a/") }.toSortedSet()
        val arm32 = names.filter { it.startsWith("lib/armeabi-v7a/") && it.endsWith(".so") }
            .map { it.substringAfter("lib/armeabi-v7a/") }.toSortedSet()
        val issues = mutableListOf<String>()
        if (arm32.isEmpty()) issues += "no .so files found in lib/armeabi-v7a/"
        val missing = arm64 - arm32
        if (missing.isNotEmpty()) issues += "missing in lib/armeabi-v7a/: " + missing.joinToString(", ")
        issues
    }

    private fun writeZip(target: File, entries: List<String>) {
        ZipOutputStream(target.outputStream()).use { zos ->
            for (name in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
                zos.closeEntry()
            }
        }
    }

    @Test fun validApkWithMatchingArm64AndArmeabiV7aPasses() {
        val dir = Files.createTempDirectory("tv-abi-ok").toFile()
        try {
            val apk = File(dir, "tv-release.apk")
            writeZip(
                apk,
                listOf(
                    "AndroidManifest.xml",
                    "lib/arm64-v8a/libffmpeg.so",
                    "lib/arm64-v8a/libandroidx.graphics.path.so",
                    "lib/armeabi-v7a/libffmpeg.so",
                    "lib/armeabi-v7a/libandroidx.graphics.path.so",
                ),
            )
            assertEquals(emptyList(), checkTvArmeabiV7a(apk))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun apkMissingArmeabiV7aOrSpecificLibraryFailsWithClearList() {
        val dir = Files.createTempDirectory("tv-abi-missing").toFile()
        try {
            val noArm32 = File(dir, "tv-no-arm32.apk")
            writeZip(
                noArm32,
                listOf(
                    "AndroidManifest.xml",
                    "lib/arm64-v8a/libffmpeg.so",
                    "lib/arm64-v8a/libfoo.so",
                ),
            )
            val issuesAll = checkTvArmeabiV7a(noArm32)
            assertTrue(issuesAll.any { "no .so files found in lib/armeabi-v7a/" in it }, "Expected missing folder issue: $issuesAll")
            assertTrue(issuesAll.any { "libffmpeg.so" in it && "libfoo.so" in it }, "Expected missing lib list: $issuesAll")

            val partial = File(dir, "tv-partial.apk")
            writeZip(
                partial,
                listOf(
                    "lib/arm64-v8a/libffmpeg.so",
                    "lib/arm64-v8a/libextra.so",
                    "lib/armeabi-v7a/libffmpeg.so",
                ),
            )
            val issuesPartial = checkTvArmeabiV7a(partial)
            assertEquals(listOf("missing in lib/armeabi-v7a/: libextra.so"), issuesPartial)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun buildGradleWiresVerifyTvArmeabiV7aOnDebugAndReleaseAssemble() {
        val gradle = File(root, "build.gradle.kts").readText()
        assertContains(gradle, "abstract class VerifyTvArmeabiV7a : DefaultTask()")
        assertContains(gradle, "verifyTvArmeabiV7a\${type.replaceFirstChar(Char::uppercase)}")
        assertContains(gradle, "project(\":tv:google-tv\")")
        assertContains(gradle, "for (type in listOf(\"debug\", \"release\"))")
        assertContains(gradle, "tasks.matching { it.name == assemble }.configureEach { finalizedBy(verify) }")
    }

    private fun checkNoX86Natives(apk: File): List<String> = ZipFile(apk).use { zip ->
        zip.entries().asSequence()
            .filterNot { it.isDirectory }
            .map { it.name }
            .filter { it.startsWith("lib/x86/") || it.startsWith("lib/x86_64/") }
            .sorted()
            .toList()
    }

    @Test fun verifyNoX86NativesRejectsX86AndPassesArmOnly() {
        val dir = Files.createTempDirectory("apk-x86-check").toFile()
        try {
            val clean = File(dir, "clean.apk")
            writeZip(clean, listOf("AndroidManifest.xml", "lib/arm64-v8a/libffmpegJNI.so", "lib/armeabi-v7a/libffmpegJNI.so"))
            assertEquals(emptyList(), checkNoX86Natives(clean))

            val dirty = File(dir, "dirty.apk")
            writeZip(dirty, listOf("lib/arm64-v8a/libffmpegJNI.so", "lib/x86/libandroidx.graphics.path.so", "lib/x86_64/libandroidx.graphics.path.so"))
            assertEquals(listOf("lib/x86/libandroidx.graphics.path.so", "lib/x86_64/libandroidx.graphics.path.so"), checkNoX86Natives(dirty))

            val gradle = File(root, "build.gradle.kts").readText()
            assertContains(gradle, "abiFilters += listOf(\"arm64-v8a\", \"armeabi-v7a\")")
            assertContains(gradle, "abstract class VerifyNoX86Natives : DefaultTask()")
            assertContains(gradle, "verifyNoX86Natives\${type.replaceFirstChar(Char::uppercase)}")
        } finally {
            dir.deleteRecursively()
        }
    }
}
