package com.ks.streamflix.client.ui

import androidx.compose.runtime.Composable

/** True when the device prefers 24-hour clock display (Android reads `DateFormat.is24HourFormat`). */
@Composable
expect fun rememberIs24HourFormat(): Boolean

/** Formats [epochMs] in the device's local time zone, using 24-hour (`HH:mm`) or 12-hour (`h:mm AM/PM`). */
expect fun formatClockHHmm(epochMs: Long, is24Hour: Boolean = true): String
