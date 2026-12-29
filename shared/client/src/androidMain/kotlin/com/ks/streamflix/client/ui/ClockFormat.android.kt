package com.ks.streamflix.client.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
actual fun rememberIs24HourFormat(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

actual fun formatClockHHmm(epochMs: Long, is24Hour: Boolean): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return SimpleDateFormat(pattern, Locale.getDefault()).apply {
        timeZone = TimeZone.getDefault()
    }.format(Date(epochMs))
}
