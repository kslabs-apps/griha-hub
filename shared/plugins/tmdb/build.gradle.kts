// Plugin `tmdb`: online details and posters from TMDB with the owner's own key; off until the owner turns it on.
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

// The same exclusions as shared/server (see there).
configurations.matching { it.name in setOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath") }.configureEach {
    listOf("ktor-client-core", "ktor-client-core-jvm").forEach { exclude(group = "io.ktor", module = it) }
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}

dependencies {
    implementation(project(":shared:plugin-api"))
    implementation(project(":shared:ffmpeg"))
    testImplementation(kotlin("test"))
    testImplementation(testFixtures(project(":shared:server")))
    testImplementation(testFixtures(project(":shared:secrets")))
}

tasks.test {
    useJUnitPlatform()
}

// Optional build-time TMDB key from the release environment (empty/omitted by default; never logged or committed).
val builtInTmdbKeyOut = layout.buildDirectory.dir("generated/tmdb-key")
val builtInTmdbKeyValue = providers.environmentVariable("KS_TMDB_API_KEY").orElse("")
val generateBuiltInTmdbKey = tasks.register("generateBuiltInTmdbKey") {
    description = "Writes the optional build-time TMDB key resource when KS_TMDB_API_KEY is set."
    inputs.property("keySha256", builtInTmdbKeyValue.map { raw ->
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            ""
        } else {
            MessageDigest.getInstance("SHA-256")
                .digest(trimmed.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    })
    outputs.dir(builtInTmdbKeyOut)
    val keyProvider = builtInTmdbKeyValue
    val outDirProvider = builtInTmdbKeyOut
    doLast {
        val outDir = outDirProvider.get().asFile
        val target = outDir.resolve("tmdb/built-in-key.txt")
        val value = keyProvider.get().trim()
        if (value.isNotEmpty()) {
            target.parentFile.mkdirs()
            target.writeText(value)
        } else if (target.exists()) {
            target.delete()
        }
    }
}

// Language files, packed at lang/tmdb (the plugin's id) and checked.
val langTool = rootProject.file("ks-utility/typescript/tools/lang.mjs")
val langDir = layout.projectDirectory.dir("src/main/lang")
tasks.processResources {
    dependsOn(generateBuiltInTmdbKey)
    from(langDir) { into("lang/tmdb") }
    from(builtInTmdbKeyOut)
}
val checkLanguageFiles = tasks.register<Exec>("checkLanguageFiles") {
    description = "Checks the language files with the KS-Suite language-file check."
    inputs.dir(langDir)
    commandLine("node", langTool.path, "check", langDir.asFile.path, rootProject.file("shared/api/lang").path)
}
tasks.named("check") { dependsOn(checkLanguageFiles) }
