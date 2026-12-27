package com.ks.streamflix.server

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.LibraryKind
import kotlinx.coroutines.runBlocking
import java.lang.management.ManagementFactory
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * G2 (Spec 17 B13, first half): measures real JVM heap usage of a 10,000-entry library when
 * `KS_G2_HEAP_BENCH` is set, so desktop `-Xmx` is chosen from measurement with generous headroom.
 */
class HeapNeedBenchTest {
    @Test fun measureTenThousandEntryLibraryHeap() {
        val rootPath = System.getenv("KS_G2_HEAP_BENCH")?.takeIf { it.isNotBlank() } ?: return
        val media = java.nio.file.Paths.get(rootPath)
        val mem = ManagementFactory.getMemoryMXBean()
        fun usedMb(): Double = mem.heapMemoryUsage.used / (1024.0 * 1024.0)
        fun committedMb(): Double = mem.heapMemoryUsage.committed / (1024.0 * 1024.0)
        fun maxMb(): Double = mem.heapMemoryUsage.max / (1024.0 * 1024.0)

        System.gc()
        Thread.sleep(100)
        val startUsed = usedMb()
        val startCommitted = committedMb()

        TestServer().use { s ->
            s.setupOwner()
            val lib = runBlocking { s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString()) }
            val scanStart = System.nanoTime()
            val scanned = runBlocking { s.server.libraries.scan(lib.id) }
            val scanMs = (System.nanoTime() - scanStart) / 1_000_000.0
            assertEquals(10_000, scanned.added, "expected 10,000 synthetic files")

            val afterScanUsed = usedMb()
            val afterScanCommitted = committedMb()

            val body = s.send("${ApiV1.ITEMS}?library=${lib.id}").body()
            val itemsCount = runBlocking { s.server.libraries.items(lib.id).size }
            assertEquals(10_000, itemsCount)
            assertTrue(body.length > 100_000)

            val peakUsed = usedMb()
            val peakCommitted = committedMb()

            System.gc()
            Thread.sleep(150)
            val liveUsed = usedMb()
            val liveCommitted = committedMb()

            println(
                "G2_HEAP max=${"%.1f".format(maxMb())}MB " +
                    "start=${"%.1f".format(startUsed)}/${"%.1f".format(startCommitted)}MB " +
                    "afterScan=${"%.1f".format(afterScanUsed)}/${"%.1f".format(afterScanCommitted)}MB " +
                    "afterApi=${"%.1f".format(peakUsed)}/${"%.1f".format(peakCommitted)}MB " +
                    "postGcLive=${"%.1f".format(liveUsed)}/${"%.1f".format(liveCommitted)}MB " +
                    "scanMs=${"%.0f".format(scanMs)} apiBytes=${body.length}"
            )
            assertTrue(Files.isDirectory(media))
        }
    }
}
