package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.OfflineExpiry
import com.ks.streamflix.api.OfflineUnit
import com.ks.utility.file.crypto.ChunkedAesGcm
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** The rules of D73 (specs/offline-downloads.md), apart from any file or network. */
internal object DownloadRules {
    private const val GIB = 1L shl 30
    private const val DAY = 24L * 60 * 60 * 1000

    /** What a file of [size] bytes takes once encrypted. */
    fun encryptedSize(size: Long): Long {
        val chunk = ChunkedAesGcm.DEFAULT_CHUNK_SIZE.toLong()
        val chunks = maxOf(1L, (size + chunk - 1) / chunk)
        return ChunkedAesGcm.HEADER_SIZE + size + chunks * ChunkedAesGcm.TAG_SIZE_BYTES
    }

    /** What always stays free: 1 GiB or a tenth of the storage, whichever is more. */
    fun floor(totalSpace: Long): Long = maxOf(GIB, totalSpace / 10)

    fun fits(needed: Long, free: Long, totalSpace: Long): Boolean = needed <= free - floor(totalSpace)

    /** When downloads checked in at [lastCheckIn] stop being usable; null: never. Months and years by the calendar (UTC). */
    fun expiresAt(lastCheckIn: Long, expiry: OfflineExpiry): Long? {
        if (expiry.never) return null
        val amount = expiry.amount.coerceIn(OfflineExpiry.MIN_AMOUNT, OfflineExpiry.MAX_AMOUNT).toLong()
        val unit = when (expiry.unit) {
            OfflineUnit.DAYS -> ChronoUnit.DAYS
            OfflineUnit.WEEKS -> ChronoUnit.WEEKS
            OfflineUnit.MONTHS -> ChronoUnit.MONTHS
            OfflineUnit.YEARS -> ChronoUnit.YEARS
        }
        return Instant.ofEpochMilli(lastCheckIn).atZone(ZoneOffset.UTC).plus(amount, unit).toInstant().toEpochMilli()
    }

    /** Whole days left, a started one counting; 0 and no more once over. */
    fun daysLeft(expiresAt: Long, now: Long): Long = maxOf(0, (expiresAt - now + DAY - 1) / DAY)

    fun locked(expiresAt: Long?, now: Long): Boolean = expiresAt != null && now >= expiresAt
}
