import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// macOS entry point: the server with its window (shared/desktop). The installer comes in stage 6.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin { jvmToolchain(17) }

// Browser remote access (specs/browser-remote.md) exists only when phase 2 train D and the BROWSER flag are on: without
// it this app compiles an empty list and carries no ACME library.
val browserRemote = findProject(":shared:plugins:browser-remote") != null
sourceSets.main { kotlin.srcDir(rootProject.file("shared/browser-remote-wiring/" + if (browserRemote) "on" else "off")) }

val desktopModules = listOf("java.desktop", "java.instrument", "java.management", "java.net.http", "java.prefs", "java.sql", "java.xml", "jdk.unsupported", "jdk.crypto.ec")

// The same exclusions as shared/server (see there).
configurations.matching { it.name in setOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath") }.configureEach {
    listOf("ktor-client-core", "ktor-client-core-jvm").forEach { exclude(group = "io.ktor", module = it) }
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
    // Compose Desktop brings Material 2; the apps use Material 3 only.
    exclude(group = "org.jetbrains.compose.material", module = "material")
    exclude(group = "org.jetbrains.compose.material", module = "material-desktop")
}

dependencies {
    implementation(project(":shared:desktop"))
    implementation(compose.desktop.currentOs)
    // The plugins this app includes (specs/media-server-plan.md); each one left out is left out of the app.
    implementation(project(":shared:plugins:web"))
    implementation(project(":shared:plugins:watch-state"))
    implementation(project(":shared:plugins:discovery"))
    implementation(project(":shared:plugins:local-metadata"))
    implementation(project(":shared:plugins:frame-posters"))
    implementation(project(":shared:plugins:photos"))
    implementation(project(":shared:plugins:songs"))
    implementation(project(":shared:plugins:documents"))
    implementation(project(":shared:plugins:playback-marks"))
    implementation(project(":shared:plugins:tmdb"))
    implementation(project(":shared:plugins:media-info"))
    implementation(project(":shared:plugins:subtitles"))
    implementation(project(":shared:plugins:transcode"))
    implementation(project(":shared:plugins:users"))
    implementation(project(":shared:plugins:qr-pairing"))
    implementation(project(":shared:plugins:network-admin"))
    implementation(project(":shared:plugins:backup"))
    implementation(project(":shared:plugins:offline"))
    implementation(project(":shared:plugins:problems"))
    implementation(project(":shared:plugins:remote-access"))
    implementation(project(":shared:plugins:folder-watch"))
    if (browserRemote) implementation(project(":shared:plugins:browser-remote"))
    runtimeOnly(libs.slf4j.simple)
    testImplementation(kotlin("test"))
    testImplementation(testFixtures(project(":shared:ffmpeg")))
}

tasks.test { useJUnitPlatform() }

// FFmpeg (LGPL), built from its source and bundled in the app (gradle/bundled-ffmpeg.gradle.kts).
apply(from = rootProject.file("gradle/bundled-ffmpeg.gradle.kts"))

// jpackage needs MAJOR >= 1; untagged development builds package as 1.0.0.
val versionName = (rootProject.extra["appVersionName.mac"] as String).substringBefore('-')
val installerVersion = versionName.takeIf { (it.substringBefore('.').toIntOrNull() ?: 0) >= 1 } ?: "1.0.0"

// The DEV variant (specs/dev-variant.md): its own name, identity and icon.
val dev = rootProject.extra["ksDev"] as Boolean

compose.desktop {
    application {
        mainClass = "com.ks.streamflix.mac.MainKt"
        jvmArgs += listOf(
            "-Dstreamflix.version=${rootProject.extra["appReportedVersion.mac"]}",
            "-Dstreamflix.variant=${if (dev) "dev" else "prod"}",
            "-Dapple.awt.application.appearance=system",
            "-XX:+UseG1GC",
            "-Xms64m",
            "-Xmx512m",
            "-XX:MinHeapFreeRatio=20",
            "-XX:MaxHeapFreeRatio=40",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            // With the desktop client a separate app (phase 2, train A) this one is the server; its identity stays.
            val product = if (rootProject.extra["ksTrainA"] as Boolean) "Griha Hub Server" else "Griha Hub"
            packageName = if (dev) "$product DEV" else product
            packageVersion = installerVersion
            description = "Griha Hub, a home media server"
            vendor = "KS Labs"
            // The Java modules the server and its window use (checked with suggestRuntimeModules).
            modules(*desktopModules.toTypedArray())
            // build/ffmpeg-resources/<os>/ffmpeg: ffmpeg, ffprobe and their libraries.
            appResourcesRootDir.set(layout.buildDirectory.dir("ffmpeg-resources"))
            macOS {
                bundleID = if (dev) "com.ks.streamflix.dev" else "com.ks.streamflix"
                appCategory = "public.app-category.video"
                iconFile.set(project.file(if (dev) "packaging/icon-dev.icns" else "packaging/icon.icns"))
                // What macOS shows when it asks to let the server open a media folder.
                infoPlist {
                    extraKeysRawXml = listOf("Desktop", "Documents", "Downloads", "RemovableVolumes", "NetworkVolumes").joinToString("\n") {
                        val key = if (it.endsWith("Volumes")) "NS${it}UsageDescription" else "NS${it}FolderUsageDescription"
                        "<key>$key</key><string>Griha Hub Server needs this to scan and play the media folders you add as libraries.</string>"
                    }
                }
            }
        }
        buildTypes.release.proguard {
            isEnabled.set(true)
            obfuscate.set(false)
            optimize.set(false)
            configurationFiles.from(
                rootProject.file("ks-utility/kotlin/desktop/proguard-desktop.pro"),
                rootProject.file("shared/proguard/streamflix-desktop.pro"),
            )
        }
    }
}

// Apple silicon only: no Intel code in the app.
apply(from = rootProject.file("gradle/apple-silicon-only.gradle.kts"))
// Keep signed JCE JARs (Bouncy Castle) verbatim after ProGuard so JarVerifier digests stay valid.
apply(from = rootProject.file("gradle/preserve-signed-jars.gradle.kts"))

// Temurin 25 for the bundled Mac runtime (hardware AES/SHA on Apple silicon) and CDS archive.
apply(from = rootProject.file("ks-utility/kotlin/desktop/mac-runtime.gradle.kts"))
apply(from = rootProject.file("ks-utility/kotlin/desktop/class-sharing.gradle.kts"))
