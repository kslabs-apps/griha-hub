package com.ks.streamflix.client.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun prepareBitmapForDisplay(bitmap: ImageBitmap) {
    runCatching { bitmap.asAndroidBitmap().prepareToDraw() }
}

internal actual fun downscaleBitmap(source: ImageBitmap, targetWidth: Int): ImageBitmap {
    if (source.width <= 0 || source.height <= 0 || targetWidth <= 0 || source.width <= targetWidth) return source
    val dstW = targetWidth.coerceAtLeast(1)
    val dstH = maxOf(1, (source.height.toLong() * dstW / source.width).toInt())
    return Bitmap.createScaledBitmap(source.asAndroidBitmap(), dstW, dstH, true).asImageBitmap()
}
