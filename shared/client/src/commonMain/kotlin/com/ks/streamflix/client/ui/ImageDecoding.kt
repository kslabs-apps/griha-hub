package com.ks.streamflix.client.ui

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/** Bounds concurrent image decodes so scrolling fast does not starve memory or GC on a TV. */
private val decodeSlots = Semaphore(3)

/** Hints the platform graphics layer to upload/prepare a decoded bitmap before first draw. */
internal expect fun prepareBitmapForDisplay(bitmap: ImageBitmap)

/** Downscales [source] to a tiny thumbnail (default 24 px wide) for blurred card sides without live blur passes. */
internal expect fun downscaleBitmap(source: ImageBitmap, targetWidth: Int = 24): ImageBitmap

/** Decodes encoded image bytes off the main thread with bounded concurrency; returns null on decode failure. */
internal suspend fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = decodeSlots.withPermit {
    withContext(Dispatchers.Default) {
        try {
            bytes.decodeToImageBitmap().also(::prepareBitmapForDisplay)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}
