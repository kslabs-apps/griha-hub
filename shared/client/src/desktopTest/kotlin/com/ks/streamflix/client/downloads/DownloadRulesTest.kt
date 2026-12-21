package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.OfflineExpiry
import com.ks.streamflix.api.OfflineUnit
import com.ks.utility.file.crypto.ChunkedAesGcm
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadRulesTest {
    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    private fun after(from: String, amount: Int, unit: OfflineUnit) = DownloadRules.expiresAt(at(from), OfflineExpiry(amount = amount, unit = unit))

    @Test fun expiryCountsFromTheLastCheckInByTheCalendar() {
        assertEquals(at("2026-01-31T10:00:00Z"), after("2026-01-01T10:00:00Z", 30, OfflineUnit.DAYS))
        assertEquals(at("2026-01-15T10:00:00Z"), after("2026-01-01T10:00:00Z", 2, OfflineUnit.WEEKS))
        // A month is a calendar month: the end of January goes to the end of February.
        assertEquals(at("2026-02-28T10:00:00Z"), after("2026-01-31T10:00:00Z", 1, OfflineUnit.MONTHS))
        assertEquals(at("2026-04-01T00:00:00Z"), after("2026-01-01T00:00:00Z", 3, OfflineUnit.MONTHS))
        assertEquals(at("2029-02-28T00:00:00Z"), after("2028-02-29T00:00:00Z", 1, OfflineUnit.YEARS))
        assertNull(DownloadRules.expiresAt(at("2026-01-01T00:00:00Z"), OfflineExpiry(never = true)))
        // Out of range is held to 1..999.
        assertEquals(at("2026-01-02T00:00:00Z"), after("2026-01-01T00:00:00Z", 0, OfflineUnit.DAYS))
    }

    @Test fun daysLeftAndTheLock() {
        val end = at("2026-01-31T00:00:00Z")
        assertEquals(30, DownloadRules.daysLeft(end, at("2026-01-01T00:00:00Z")))
        assertEquals(1, DownloadRules.daysLeft(end, at("2026-01-30T23:00:00Z")))
        assertEquals(0, DownloadRules.daysLeft(end, end + 1))
        assertFalse(DownloadRules.locked(end, end - 1))
        assertTrue(DownloadRules.locked(end, end))
        assertFalse(DownloadRules.locked(null, Long.MAX_VALUE))
    }

    @Test fun theSpaceKeptFreeIsOneGibibyteOrATenthWhicheverIsMore() {
        val gib = 1L shl 30
        assertEquals(gib, DownloadRules.floor(8 * gib))
        assertEquals(gib, DownloadRules.floor(10 * gib))
        assertEquals(25 * gib, DownloadRules.floor(250 * gib))
        assertTrue(DownloadRules.fits(gib, 2 * gib, 8 * gib))
        assertFalse(DownloadRules.fits(gib + 1, 2 * gib, 8 * gib))
        assertFalse(DownloadRules.fits(1, 20 * gib, 250 * gib))
    }

    @Test fun theEncryptedSizeIsExact() {
        val dir = java.nio.file.Files.createTempDirectory("sf-size")
        val key = ChunkedAesGcm.generateKey()
        for (size in listOf(0, 1, ChunkedAesGcm.DEFAULT_CHUNK_SIZE, ChunkedAesGcm.DEFAULT_CHUNK_SIZE + 1, 200_000)) {
            val file = dir.resolve("$size")
            ChunkedAesGcm.encrypt(ByteArray(size).inputStream(), file, key)
            assertEquals(java.nio.file.Files.size(file), DownloadRules.encryptedSize(size.toLong()), "$size")
        }
    }
}
