package com.ks.streamflix.client.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

internal actual fun prepareBitmapForDisplay(bitmap: ImageBitmap) {}

internal actual fun downscaleBitmap(source: ImageBitmap, targetWidth: Int): ImageBitmap {
    if (source.width <= 0 || source.height <= 0 || targetWidth <= 0 || source.width <= targetWidth) return source
    val dstW = targetWidth.coerceAtLeast(1)
    val dstH = maxOf(1, (source.height.toLong() * dstW / source.width).toInt())
    val srcImage = Image.makeFromBitmap(source.asSkiaBitmap())
    val dst = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(dstW, dstH, ColorAlphaType.PREMUL))
    }
    try {
        Canvas(dst).drawImageRect(
            srcImage,
            Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
            Rect.makeWH(dstW.toFloat(), dstH.toFloat()),
            SamplingMode.LINEAR,
            null,
            true,
        )
    } finally {
        srcImage.close()
    }
    return dst.asComposeImageBitmap()
}
