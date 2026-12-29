package com.ks.streamflix.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerCardTest {
    @Test fun serverCardStartsCollapsedUnlessKeysUnprotectedOrRenaming() {
        assertFalse(serverCardInitialExpanded(keysUnprotected = false, renaming = false))
        assertTrue(serverCardInitialExpanded(keysUnprotected = true, renaming = false))
        assertTrue(serverCardInitialExpanded(keysUnprotected = false, renaming = true))
    }

    // G3: Hide/Details button disappears when collapsing is locked.
    @Test fun serverCardCannotCollapseWhileUnprotectedOrRenaming() {
        assertTrue(serverCardCanCollapse(keysUnprotected = false, renaming = false))
        assertFalse(serverCardCanCollapse(keysUnprotected = true, renaming = false))
        assertFalse(serverCardCanCollapse(keysUnprotected = false, renaming = true))
        assertFalse(serverCardCanCollapse(keysUnprotected = true, renaming = true))
    }

    @Test fun serverCardSummaryUsesFirstAddressOrEmpty() {
        assertEquals("192.168.1.20:8742", serverCardSummaryAddress(listOf("192.168.1.20:8742", "10.0.0.5:8742")))
        assertEquals("", serverCardSummaryAddress(emptyList()))
    }
}
