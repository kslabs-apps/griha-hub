// Shared server-free test helpers used by :shared:server testFixtures and plugin tests
// (Measurement, mediaFolder, pinnedContext). TestServer itself stays in :shared:server's
// testFixtures because it instantiates StreamflixServer directly.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(kotlin("test"))
}
