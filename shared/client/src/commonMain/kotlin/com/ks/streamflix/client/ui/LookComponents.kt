package com.ks.streamflix.client.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared G4 look tokens and components (specs/52-griha-and-jaiplayer-look.md, Round 2 approved):
 * white TV focus frame (dark on light theme), subtle scale + brighten without layout jump,
 * thin progress line, watched checkmark badge, and word quality chips.
 * Zero Delete controls anywhere.
 */
object LookTokens {
    val CardFocusScale = 1.04f
    val CardFocusScaleDesktop = 1.02f
    val FocusBorderTv = 3.dp
    val FocusBorderDefault = 2.dp
    val ProgressHeightTv = 5.dp
    val ProgressHeightDefault = 4.dp
    val CardShape = RoundedCornerShape(14.dp)
    val ArtShape = RoundedCornerShape(12.dp)
    val ChipShape = RoundedCornerShape(percent = 50)
}

/** Optional reduced-motion flag: 0 ms animations when the OS asks for less motion. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** True when rendered on a TV (Google TV / D-pad 10-foot experience). */
val LocalIsTv = staticCompositionLocalOf { false }

/** Optional per-item playback fraction (0f..1f) supplied once from watch-state (zero per-card fetches). */
val LocalCardProgress = staticCompositionLocalOf<(Long) -> Float?> { { null } }

/** Optional per-item remaining playback time in ms supplied once from watch-state (zero per-card fetches). */
val LocalCardRemainingMs = staticCompositionLocalOf<(Long) -> Long?> { { null } }

/** Optional per-item watched flag supplied once from watch-state (zero per-card fetches). */
val LocalCardWatched = staticCompositionLocalOf<(Long) -> Boolean> { { false } }

/** Real per-item [com.ks.streamflix.api.WatchProgress] (with `updatedAt` and `positionMs`) for R1. */
val LocalCardWatchProgress = staticCompositionLocalOf<(Long) -> com.ks.streamflix.api.WatchProgress?> { { null } }

/** True once a library's watch-state has arrived from the server (#13: hide counts/ticks until then). */
val LocalLibraryWatchedLoaded = staticCompositionLocalOf<(Long) -> Boolean> { { true } }

/** True when the loaded poster for [item] came from a video frame (`frame-posters`) rather than a real poster (C7). */
val LocalCardImageIsFrame = staticCompositionLocalOf<(com.ks.streamflix.api.Item) -> Boolean> { { false } }

/** Loads a tiny downscaled (~24 px) blurred poster backdrop from cache (C1, zero extra requests). */
val LocalCardBlurredImage = staticCompositionLocalOf<suspend (com.ks.streamflix.api.Item, Int) -> androidx.compose.ui.graphics.ImageBitmap?> { { _, _ -> null } }

/** Synchronously peeks a cached downscaled (~24 px) blurred poster backdrop (C1, zero I/O). */
val LocalPeekCardBlurredImage = staticCompositionLocalOf<(com.ks.streamflix.api.Item, Int) -> androidx.compose.ui.graphics.ImageBitmap?> { { _, _ -> null } }

/** Optional cached [com.ks.streamflix.api.ItemDetails] for rich Film page hero layout (no extra fetches). */
val LocalItemDetails = staticCompositionLocalOf<(Long) -> com.ks.streamflix.api.ItemDetails?> { { null } }

/** Optional cached [com.ks.streamflix.api.MediaInfo] for rich Film page meta line & chips above buttons. */
val LocalItemMediaInfo = staticCompositionLocalOf<(Long) -> com.ks.streamflix.api.MediaInfo?> { { null } }

/** Synchronously peeks an already-decoded card image from cache (null on miss; zero I/O). */
val LocalPeekCardImage = staticCompositionLocalOf<(com.ks.streamflix.api.Item, Int) -> androidx.compose.ui.graphics.ImageBitmap?> { { _, _ -> null } }

/** Synchronously peeks an already-decoded 16:9 backdrop/still from cache (null on miss; zero I/O). */
val LocalPeekCardBackdrop = staticCompositionLocalOf<(com.ks.streamflix.api.Item, Int) -> androidx.compose.ui.graphics.ImageBitmap?> { { _, _ -> null } }

/** Loads a transparent title logo for an item at a width in pixels (frameless hero title). */
val LocalCardLogo = staticCompositionLocalOf<suspend (com.ks.streamflix.api.Item, Int) -> androidx.compose.ui.graphics.ImageBitmap?> { { _, _ -> null } }

/** On-demand LRU-cached loader for [com.ks.streamflix.api.ItemDetails] (TV wall selected bar). */
val LocalLoadItemDetails = staticCompositionLocalOf<suspend (com.ks.streamflix.api.Item) -> com.ks.streamflix.api.ItemDetails?> { { null } }

/** On-demand LRU-cached loader for [com.ks.streamflix.api.MediaInfo] (TV wall selected bar). */
val LocalLoadItemMediaInfo = staticCompositionLocalOf<suspend (com.ks.streamflix.api.Item) -> com.ks.streamflix.api.MediaInfo?> { { null } }

/** Outer horizontal overscan/screen margin passed into full-bleed Home rows (0 dp when already inside outer padding). */
val LocalHomeHorizontalInset = staticCompositionLocalOf { 0.dp }

/** Optional current wall-clock ms provider (deterministic in tests/screenshots for "Ends at HH:mm"). */
val LocalClockMillis = staticCompositionLocalOf<() -> Long> { { com.ks.streamflix.client.currentMillis() } }

/**
 * Smooth 150 ms opacity fade when decoded artwork arrives (0 ms when [LocalReducedMotion] is on).
 * Call outside the `if (bitmap != null)` branch so a placeholder-to-image transition animates from 0 → 1
 * while an already-cached bitmap starts at 1 with zero blank frame.
 */
@Composable
internal fun Modifier.fadeInWhenLoaded(loaded: Boolean, skipFade: Boolean = false): Modifier {
    if (skipFade) return this
    val alpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = if (LocalReducedMotion.current) tween(0) else tween(durationMillis = 150),
        label = "imgFade",
    )
    return this.graphicsLayer { this.alpha = alpha }
}

/**
 * Frameless when unfocused (zero grey wireframe borders); on focus, applies a subtle
 * [graphicsLayer] scale-up and clean focus ring so neighboring cards never shift or jump.
 * Respects [LocalReducedMotion].
 */
fun Modifier.cardFocusFrame(
    focused: Boolean,
    isTv: Boolean = false,
    shape: Shape = LookTokens.CardShape,
): Modifier = composed {
    val reduced = LocalReducedMotion.current
    val targetScale = when {
        !focused -> 1f
        isTv -> LookTokens.CardFocusScale
        else -> LookTokens.CardFocusScaleDesktop
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (reduced) tween(0) else tween(durationMillis = 120),
        label = "cardFocusScale",
    )
    val borderWidth = when {
        !focused -> 0.dp
        isTv -> LookTokens.FocusBorderTv
        else -> LookTokens.FocusBorderDefault
    }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val borderColor = if (focused) {
        if (isTv) (if (isDark) Color.White else Color(0xFF0F172A))
        else MaterialTheme.colorScheme.primary
    } else Color.Transparent
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .border(borderWidth, borderColor, shape)
}

/**
 * Sleek floating progress pill inset along the bottom edge of card artwork (overlaid inside a Box
 * so there is zero layout jump when progress loads).
 */
@Composable
fun MediaProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = LookTokens.ProgressHeightDefault,
) {
    val clamped = progress.coerceIn(0f, 1f)
    if (clamped <= 0f) return
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fill = if (isDark) CinemaAccentDark else CinemaAccentLight
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .height(height)
            .clip(LookTokens.ChipShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .testTag("media-progress-bar"),
    ) {
        Box(
            Modifier
                .fillMaxWidth(clamped)
                .fillMaxHeight()
                .clip(LookTokens.ChipShape)
                .background(fill),
        )
    }
}

/**
 * Crisp watched checkmark badge overlaid in the top-right corner of card artwork
 * (zero layout jump).
 */
@Composable
fun WatchedBadge(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xD10A0C10)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "✓",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Sleek sky-blue circular/pill badge showing unwatched episode count.
 * Used ONLY on `SeriesCard`, never on films.
 */
@Composable
fun UnwatchedCountBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (isDark) CinemaAccentDark else CinemaAccentLight
    Box(
        modifier
            .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
            .height(24.dp)
            .clip(LookTokens.ChipShape)
            .background(bg)
            .padding(horizontal = 6.dp)
            .testTag("unwatched-count-badge"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = count.toString(),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Soft translucent tonal chip for quality labels (e.g. `4K Ultra HD`, `HDR`, `Dolby Atmos`).
 */
@Composable
fun QualityChip(
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(LookTokens.ChipShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f), LookTokens.ChipShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Soft tonal pill button for calm secondary actions (Start over, Watched, Previous/Next episode). */
@Composable
fun TonalActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val isTv = LocalIsTv.current
    val base = if (isTv) modifier else modifier.heightIn(min = 48.dp)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = PillShape,
        colors = ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        modifier = base.focusRing(PillShape),
        content = content,
    )
}

/** Drawn vector tick inside a rounded square (replaces Unicode `□` / `☐` / `☑` on the Watched button). */
@Composable
fun WatchedCheckIcon(
    checked: Boolean,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val fill = if (checked) MaterialTheme.colorScheme.primary else Color.Transparent
    val tick = if (checked) MaterialTheme.colorScheme.onPrimary else Color.Transparent
    val stroke = if (checked) MaterialTheme.colorScheme.primary else tint.copy(alpha = 0.78f)
    Canvas(modifier.size(size)) {
        val sw = this.size.minDimension * 0.11f
        val r = this.size.minDimension * 0.22f
        val corner = androidx.compose.ui.geometry.CornerRadius(r, r)
        if (checked) {
            drawRoundRect(color = fill, cornerRadius = corner)
        }
        drawRoundRect(color = stroke, cornerRadius = corner, style = Stroke(width = sw))
        if (checked) {
            val path = Path().apply {
                moveTo(this@Canvas.size.width * 0.24f, this@Canvas.size.height * 0.52f)
                lineTo(this@Canvas.size.width * 0.43f, this@Canvas.size.height * 0.71f)
                lineTo(this@Canvas.size.width * 0.78f, this@Canvas.size.height * 0.31f)
            }
            drawPath(path, color = tick, style = Stroke(width = sw * 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Drawn vector magnifying glass icon for Search (zero external icon font dependency). */
@Composable
fun SearchMagnifierIcon(
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val sw = this.size.minDimension * 0.12f
        val r = this.size.minDimension * 0.29f
        val center = Offset(this.size.width * 0.42f, this.size.height * 0.42f)
        drawCircle(color = tint, radius = r, center = center, style = Stroke(width = sw))
        drawLine(
            color = tint,
            start = Offset(center.x + r * 0.72f, center.y + r * 0.72f),
            end = Offset(this.size.width * 0.88f, this.size.height * 0.88f),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

/** Drawn vector gear icon for Settings on narrow phone Home headers (zero external icon font dependency). */
@Composable
fun SettingsGearIcon(
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val m = this.size.minDimension
        val sw = m * 0.11f
        val outerR = m * 0.44f
        val ringR = m * 0.30f
        val innerR = m * 0.14f
        for (i in 0 until 8) {
            val angle = i * (kotlin.math.PI / 4.0)
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + ringR * cos, cy + ringR * sin),
                end = Offset(cx + outerR * cos, cy + outerR * sin),
                strokeWidth = sw * 1.1f,
                cap = StrokeCap.Round,
            )
        }
        drawCircle(color = tint, radius = ringR, center = Offset(cx, cy), style = Stroke(width = sw))
        drawCircle(color = tint, radius = innerR, center = Offset(cx, cy), style = Stroke(width = sw * 0.9f))
    }
}

/** Compact vector TMDB wordmark badge for Settings About attribution (no external or GPL image asset). */
@Composable
fun TmdbAttributionBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF01B4E4))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "TMDB",
            color = Color(0xFF0D253F),
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
            maxLines = 1,
        )
    }
}
