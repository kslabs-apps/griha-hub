package com.ks.streamflix.client.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ks.utility.theme.ThemeMode

// Soothing cinema dark slate palette and crisp calm light palette (inspired by modern TV media UIs;
// our own tokens, zero copied assets or code).
val CinemaAccentDark = Color(0xFF38BDF8)
val CinemaAccentLight = Color(0xFF0284C7)
val StarGold = Color(0xFFFBBF24)

internal val StreamflixLightBackground = Color(0xFFF8FAFC)
internal val StreamflixDarkBackground = Color(0xFF101318)

private val Slate50 = StreamflixLightBackground
private val Slate100 = Color(0xFFF1F5F9)
private val Slate200 = Color(0xFFE2E8F0)
private val Slate300 = Color(0xFFCBD5E1)
private val Slate400 = Color(0xFF94A3B8)
private val Slate600 = Color(0xFF475569)
private val Slate700 = Color(0xFF2B3342)
private val Slate800 = Color(0xFF232A36)
private val Slate850 = Color(0xFF1A1F28)
private val Slate900 = Color(0xFF0F172A)
private val Slate950 = StreamflixDarkBackground

/** Whether Android status/navigation bar icons should be dark (light theme outside full-screen playback). */
internal fun systemBarDarkIcons(appDark: Boolean, playing: Boolean): Boolean = !playing && !appDark

private val Dark: ColorScheme = darkColorScheme(
    primary = Slate200, onPrimary = Slate900,
    secondary = Slate800, onSecondary = Slate100,
    background = Slate950, onBackground = Slate100,
    surface = Slate950, onSurface = Slate100,
    surfaceVariant = Slate850, onSurfaceVariant = Slate400,
    outline = Slate700, outlineVariant = Slate600,
    error = Color(0xFFF87171), onError = Slate950,
)

private val Light: ColorScheme = lightColorScheme(
    primary = Slate900, onPrimary = Slate50,
    secondary = Slate200, onSecondary = Slate900,
    background = Slate50, onBackground = Slate900,
    surface = Color.White, onSurface = Slate900,
    surfaceVariant = Slate100, onSurfaceVariant = Slate600,
    outline = Slate300, outlineVariant = Slate400,
    error = Color(0xFFDC2626), onError = Color.White,
)

val CardShape = RoundedCornerShape(10.dp)

/** The shape of a button, for its focus ring. */
val PillShape = RoundedCornerShape(percent = 50)

@Composable
fun StreamflixTheme(isTv: Boolean, mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    // The choice (System default, Light or Dark); System follows the OS, live. ks-utility decides, the colours are ours.
    val dark = mode.isDark(isSystemInDarkTheme())
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = CardShape, large = RoundedCornerShape(12.dp)),
    ) {
        // A remote needs no larger touch area, which would leave a gap inside the focus ring.
        if (isTv) CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content) else content()
    }
}

/** A 2 dp ring around the focused element, so the D-pad focus is always visible. */
fun Modifier.focusRing(shape: RoundedCornerShape = CardShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val ring = MaterialTheme.colorScheme.primary
    onFocusChanged { focused = it.isFocused || it.hasFocus }
        .border(if (focused) 2.dp else 0.dp, if (focused) ring else Color.Transparent, shape)
}

/** A crisp circular swatch showing what a [ThemeMode] looks like (split light/dark for System default). */
@Composable
internal fun ThemeSwatch(mode: ThemeMode, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.size(size).border(1.dp, outline, CircleShape)) {
        when (mode) {
            ThemeMode.LIGHT -> drawCircle(color = Color.White)
            ThemeMode.DARK -> drawCircle(color = Slate950)
            ThemeMode.SYSTEM -> {
                drawArc(color = Color.White, startAngle = 90f, sweepAngle = 180f, useCenter = true)
                drawArc(color = Slate950, startAngle = -90f, sweepAngle = 180f, useCenter = true)
            }
        }
    }
}
