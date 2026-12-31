// The thin plugin API contract shared by :shared:server and all :shared:plugins:* modules.
// Keeping plugins compiled against this contract (instead of :shared:server's implementation)
// prevents edits to :shared:server internals from invalidating all 22 plugins.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

configurations.matching { it.name in setOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath") }.configureEach {
    exclude(group = "io.ktor", module = "ktor-client-core")
    exclude(group = "io.ktor", module = "ktor-client-core-jvm")
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}

dependencies {
    api(project(":shared:api"))
    api(project(":shared:secrets"))
    api(libs.kotlinx.coroutines.core)
    api(libs.ktor.server.core)
    api(libs.ktor.server.auth)
    // ServerIdentity (certificate + key pair) exposed on Core.identity.
    api(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    // Plugins describe their databases (StoredDatabase) with SQLDelight's schema.
    api(libs.sqldelight.sqlite.driver)
    // Language-file look-up (Translator) used by Strings.
    implementation(libs.ks.utility)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
