package com.ks.streamflix.desktop

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * The built-in self-test (specs/self-test.md) is in a DEV compile only: in a production one neither its classes nor
 * ks-utility's helpers are there, so nothing can read `KS_SELFTEST`.
 */
class SelfTestBuildTest {
    private val dev = System.getProperty("streamflix.test.devBuild") == "true"

    // issue: SF-106
    @Test fun aProductionBuildContainsNoSelfTest() {
        for (name in listOf("com.ks.streamflix.desktop.SelfTestKt", "com.ks.streamflix.desktop.WindowDriver", "com.ks.utility.selftest.SelfTestEnvironment")) {
            if (dev) assertNotNull(Class.forName(name)) else assertFailsWith<ClassNotFoundException>("$name must not exist in production") { Class.forName(name) }
        }
    }

    // issue: SF-106
    @Test fun withoutTheVariableTheAppStartsAsAlways() {
        assertFalse(selfTest({ error("no plugin is made") }, emptyList()))
    }
}
