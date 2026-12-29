package com.ks.streamflix.client.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

internal actual fun prepareBitmapForDisplay(bitmap: ImageBitmap) {
    runCatching { bitmap.asAndroidBitmap().prepareToDraw() }
}
