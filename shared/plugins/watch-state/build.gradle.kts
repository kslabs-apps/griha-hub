// Plugin `watch-state`: watch progress, watched, continue watching; per user, in its own database.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.sqldelight)
}

kotlin { jvmToolchain(17) }

// The same exclusions as shared/server (see there).
configurations.matching { it.name in setOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath") }.configureEach {
    listOf("ktor-client-core", "ktor-client-core-jvm").forEach { exclude(group = "io.ktor", module = it) }
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}

dependencies {
    implementation(project(":shared:plugin-api"))
    implementation(libs.sqldelight.sqlite.driver)
    testImplementation(kotlin("test"))
    testImplementation(testFixtures(project(":shared:server")))
    // HomeQueriesTest seeds and asks every Home and Library endpoint.
    testImplementation(project(":shared:ffmpeg"))
    testImplementation(project(":shared:plugins:media-info"))
    testImplementation(project(":shared:plugins:songs"))
    testImplementation(project(":shared:plugins:photos"))
}

tasks.test { useJUnitPlatform() }

sqldelight {
    databases {
        create("WatchStateDb") {
            packageName.set("com.ks.streamflix.plugins.watchstate")
            schemaOutputDirectory.set(file("src/main/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}
