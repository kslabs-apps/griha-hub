package com.ks.streamflix.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ks.streamflix.client.downloads.DownloadsPage
import com.ks.streamflix.client.plugin.SearchPage
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_downloads_title
import com.ks.streamflix.client.resources.client_home_heading
import com.ks.streamflix.client.resources.client_nav_libraries
import com.ks.streamflix.client.resources.client_nav_server_switch
import com.ks.streamflix.client.resources.client_search_title
import com.ks.streamflix.client.resources.client_servers_heading
import com.ks.streamflix.client.resources.common_settings
import org.jetbrains.compose.resources.stringResource

/** Minimum viewport width for showing the slim left navigation rail on non-TV devices. */
internal val NAV_RAIL_MIN_WIDTH: Dp = 840.dp

/** True when [StreamflixApp] is currently rendering the slim left navigation rail alongside screens. */
internal val LocalNavRailVisible = staticCompositionLocalOf { false }

/** True for authenticated browsing screens where the left navigation rail is appropriate. */
internal fun isNavRailScreen(screen: Screen): Boolean = when (screen) {
    Screen.Home,
    is Screen.LibraryPage,
    is Screen.Series,
    is Screen.Detail,
    Screen.Settings,
    Screen.Servers,
    Screen.ReportProblem,
    Screen.ProblemsList -> true
    is Screen.Page -> !screen.page.fullScreen
    Screen.Loading,
    Screen.Connect,
    Screen.SignIn,
    Screen.Pair,
    is Screen.PairLink,
    Screen.Profiles,
    is Screen.Document,
    is Screen.Photo,
    is Screen.Playing -> false
}

/** Shows the slim left rail on wide viewports (`>= 840.dp`) or Google TV, never on narrow phones. */
internal fun shouldShowNavRail(maxWidth: Dp, isTv: Boolean, screen: Screen): Boolean =
    isNavRailScreen(screen) && (isTv || maxWidth >= NAV_RAIL_MIN_WIDTH)

/** Active rail destination derived strictly from [screen]. */
internal enum class NavRailTab { HOME, LIBRARIES, SEARCH, DOWNLOADS, SETTINGS, OTHER }

internal fun activeNavRailTab(screen: Screen): NavRailTab = when (screen) {
    Screen.Home -> NavRailTab.HOME
    is Screen.LibraryPage, is Screen.Series, is Screen.Detail -> NavRailTab.LIBRARIES
    is Screen.Page -> when (screen.page) {
        is SearchPage -> NavRailTab.SEARCH
        is DownloadsPage -> NavRailTab.DOWNLOADS
        else -> NavRailTab.OTHER
    }
    Screen.Settings, Screen.ReportProblem, Screen.ProblemsList -> NavRailTab.SETTINGS
    else -> NavRailTab.OTHER
}

/**
 * Slim Jellyfin/Swiftfin-inspired left navigation rail for wide Desktop (`>= 840.dp`) and Google TV.
 * Contains `Home`, `Libraries`, `Search`, `Downloads`, `Settings`, and a 1-click Server Switcher pill at bottom.
 */
@Composable
internal fun SlimNavRail(
    vm: AppViewModel,
    state: UiState,
    modifier: Modifier = Modifier,
) {
    val isTv = vm.host.isTv
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fontScale = maxOf(1f, LocalDensity.current.fontScale)
    val railWidth = when {
        fontScale > 1.3f -> 188.dp
        isTv -> 156.dp
        else -> 168.dp
    }
    val activeTab = activeNavRailTab(state.screen)
    val surfaceBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.55f else 0.72f)
    val hairline = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    var librariesMenuOpen by remember { mutableStateOf(false) }

    Row(modifier = modifier.width(railWidth).fillMaxHeight().testTag("slim-nav-rail")) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(surfaceBg)
                .padding(
                    start = if (isTv) 16.dp else 10.dp,
                    end = 10.dp,
                    top = if (isTv) 27.dp else 16.dp,
                    bottom = if (isTv) 27.dp else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NavRailItem(
                    label = stringResource(Res.string.client_home_heading),
                    selected = activeTab == NavRailTab.HOME,
                    isTv = isTv,
                    tag = "nav-rail-home",
                    icon = { tint -> NavHomeIcon(tint) },
                    onClick = vm::openHomeTab,
                )

                Box {
                    NavRailItem(
                        label = stringResource(Res.string.client_nav_libraries),
                        selected = activeTab == NavRailTab.LIBRARIES,
                        isTv = isTv,
                        enabled = state.rows.isNotEmpty(),
                        tag = "nav-rail-libraries",
                        icon = { tint -> NavLibrariesIcon(tint) },
                        onClick = {
                            if (state.rows.size == 1) vm.openLibrary(state.rows.first().library)
                            else if (state.rows.size > 1) librariesMenuOpen = true
                        },
                    )
                    DropdownMenu(
                        expanded = librariesMenuOpen,
                        onDismissRequest = { librariesMenuOpen = false },
                    ) {
                        state.rows.forEach { row ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        libraryTitle(row.library),
                                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    librariesMenuOpen = false
                                    vm.openLibrary(row.library)
                                },
                                modifier = Modifier.heightIn(min = 44.dp),
                            )
                        }
                    }
                }

                if (vm.plugins.searchPage != null) {
                    NavRailItem(
                        label = stringResource(Res.string.client_search_title),
                        selected = activeTab == NavRailTab.SEARCH,
                        isTv = isTv,
                        tag = "nav-rail-search",
                        icon = { tint -> SearchMagnifierIcon(tint = tint, size = 18.dp) },
                        onClick = {
                            if (activeTab != NavRailTab.SEARCH) vm.openSearch()
                        },
                    )
                }

                val canOpenDownloads = vm.plugins.downloadsOpener != null && (vm.plugins.downloadsAvailable?.invoke() == true)
                if (canOpenDownloads) {
                    NavRailItem(
                        label = stringResource(Res.string.client_downloads_title),
                        selected = activeTab == NavRailTab.DOWNLOADS,
                        isTv = isTv,
                        tag = "nav-rail-downloads",
                        icon = { tint -> NavDownloadsIcon(tint) },
                        onClick = {
                            if (activeTab != NavRailTab.DOWNLOADS) vm.plugins.downloadsOpener?.invoke()
                        },
                    )
                }

                NavRailItem(
                    label = stringResource(Res.string.common_settings),
                    selected = activeTab == NavRailTab.SETTINGS,
                    isTv = isTv,
                    tag = "nav-rail-settings",
                    icon = { tint -> SettingsGearIcon(tint = tint, size = 18.dp) },
                    onClick = {
                        if (state.screen != Screen.Settings) vm.openSettings()
                    },
                )
            }

            HorizontalDivider(color = hairline, modifier = Modifier.padding(vertical = 4.dp))

            ServerSwitcherPill(
                serverName = state.serverName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.client_servers_heading),
                link = state.link,
                offline = state.offline,
                isTv = isTv,
                active = state.screen == Screen.Servers,
                onClick = vm::changeServer,
            )
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(hairline))
    }
}

private val NavItemShape = RoundedCornerShape(10.dp)

@Composable
private fun NavRailItem(
    label: String,
    selected: Boolean,
    isTv: Boolean,
    tag: String,
    enabled: Boolean = true,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) CinemaAccentDark else CinemaAccentLight
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val container = when {
        selected -> accent.copy(alpha = if (isDark) 0.16f else 0.12f)
        hovered && enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        selected -> if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val iconTint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        selected -> accent
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (isTv) 42.dp else 48.dp)
            .clip(NavItemShape)
            .background(container, NavItemShape)
            .focusRing(NavItemShape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(tag)
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon(iconTint)
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ServerSwitcherPill(
    serverName: String,
    link: ServerLink,
    offline: Boolean,
    isTv: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val statusColor = when {
        offline || link == ServerLink.LOST -> MaterialTheme.colorScheme.error
        link == ServerLink.SEARCHING -> Color(if (isDark) 0xFFE0A33A else 0xFFB45309)
        else -> Color(if (isDark) 0xFF4CC38A else 0xFF16A34A)
    }
    val bg = if (active) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.55f else 0.90f)
    }
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (isTv) 42.dp else 46.dp)
            .clip(PillShape)
            .background(bg, PillShape)
            .border(1.dp, borderColor, PillShape)
            .focusRing(PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("nav-rail-server-pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                serverName,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 17.sp),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(Res.string.client_nav_server_switch),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 14.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("▾", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NavHomeIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = this.size.minDimension * 0.11f
        val roof = Path().apply {
            moveTo(w * 0.14f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.86f, h * 0.48f)
        }
        drawPath(roof, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val body = Path().apply {
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.24f, h * 0.84f)
            lineTo(w * 0.76f, h * 0.84f)
            lineTo(w * 0.76f, h * 0.44f)
        }
        drawPath(body, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun NavLibrariesIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = this.size.minDimension * 0.105f
        val cellW = w * 0.31f
        val cellH = h * 0.31f
        val r = CornerRadius(w * 0.08f, h * 0.08f)
        for (row in 0..1) {
            for (col in 0..1) {
                val x = w * (0.14f + col * 0.41f)
                val y = h * (0.14f + row * 0.41f)
                drawRoundRect(tint, topLeft = Offset(x, y), size = Size(cellW, cellH), cornerRadius = r, style = Stroke(sw))
            }
        }
    }
}

@Composable
private fun NavDownloadsIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = this.size.minDimension * 0.11f
        drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.30f, h * 0.46f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.70f, h * 0.46f)
        }
        drawPath(arrow, tint, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.20f, h * 0.82f), Offset(w * 0.80f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}
