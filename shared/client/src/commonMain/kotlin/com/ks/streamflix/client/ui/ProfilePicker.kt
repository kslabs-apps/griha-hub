package com.ks.streamflix.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_profiles_add
import com.ks.streamflix.client.resources.client_profiles_heading
import com.ks.streamflix.client.resources.client_profiles_kids
import com.ks.streamflix.client.resources.client_profiles_owner
import com.ks.streamflix.client.resources.client_profiles_pin_label
import com.ks.streamflix.client.resources.client_settings_change_server
import com.ks.streamflix.client.resources.common_retry
import org.jetbrains.compose.resources.stringResource

/**
 * The sizes of "Who's watching?" (specs/viewing-profiles.md). The TV numbers of the spec are pixels of a 1080p screen, which is
 * 960×540 dp at density 2: 170 px is 85 dp and 200 px is 100 dp. Tablet, desktop and phone numbers are dp.
 */
internal class PickerSizes(val avatar: Dp, val selected: Dp, val cell: Dp, val gap: Dp, val perRow: Int)

internal fun pickerSizes(width: Dp, isTv: Boolean): PickerSizes = when {
    isTv -> {
        // Follows the screen: 864 dp is what a 960 dp wide TV leaves inside its overscan margins.
        val scale = (width / 864.dp).coerceIn(0.8f, 2f)
        PickerSizes(85.dp * scale, 100.dp * scale, 112.dp * scale, 28.dp * scale, Int.MAX_VALUE)
    }
    width < 600.dp -> {
        val cell = minOf((width - 16.dp) / 3, 120.dp)
        val selected = minOf(108.dp, cell)
        PickerSizes(selected * (96f / 108f), selected, cell, 8.dp, 3)
    }
    else -> PickerSizes(140.dp, 160.dp, 168.dp, 32.dp, Int.MAX_VALUE)
}

private const val ADD = Long.MIN_VALUE

/** Who is watching (phase 2, train B): a profile, then its PIN if it has one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfilesScreen(vm: AppViewModel, state: UiState) {
    val asked = state.pinFor
    if (asked != null) return ProfilePin(vm, state, asked)
    val isTv = vm.host.isTv
    // The focus starts on the profile chosen last (or just left at its PIN), else the first.
    val remembered = (state.lastFocused["profiles"] ?: vm.lastProfile)?.takeIf { id -> state.profiles.any { it.id == id } }
    val start = remembered ?: state.profiles.firstOrNull()?.id
    var focused by remember { mutableStateOf<Long?>(null) }
    var hovered by remember { mutableStateOf<Long?>(null) }
    // On a TV the selected profile is the one the remote is on; elsewhere the one under the keyboard or pointer, else the last one.
    val selected = focused ?: hovered ?: remembered.takeIf { !isTv }
    // "Manage profiles" is for the owner only (specs/settings-page.md), so is the Add circle that says where to do it.
    val viewer = state.activeProfile ?: state.profiles.firstOrNull { it.id == vm.lastProfile }
    var manage by remember { mutableStateOf(false) }
    val addFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // The arrows move between the circles on every platform (Android does it for a remote by itself, a desktop keyboard does not).
    val arrows = Modifier.onPreviewKeyEvent { e ->
        val direction = when (e.key) {
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> null
        }
        direction != null && e.type == KeyEventType.KeyDown && focusManager.moveFocus(direction)
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(arrows)) {
        val sizes = pickerSizes(maxWidth, isTv)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
        ) {
            Text(
                stringResource(Res.string.client_profiles_heading), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
            )
            if (state.profiles.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(sizes.gap, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    maxItemsInEachRow = sizes.perRow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    state.profiles.forEach { profile ->
                        key(profile.id) {
                            ProfileCircle(
                                profile, sizes, selected == profile.id, focusHere = isTv && profile.id == start,
                                onFocus = { if (it) focused = profile.id else if (focused == profile.id) focused = null },
                                onHover = { if (it) hovered = profile.id else if (hovered == profile.id) hovered = null },
                            ) { vm.chooseProfile(profile) }
                        }
                    }
                    if (viewer?.owner == true) {
                        PickerCell(
                            sizes, focused == ADD || hovered == ADD, check = false, Modifier.focusRequester(addFocus).testTag("profileAdd"),
                            onFocus = { if (it) focused = ADD else if (focused == ADD) focused = null },
                            onHover = { if (it) hovered = ADD else if (hovered == ADD) hovered = null },
                            onClick = { manage = true },
                            circle = { size ->
                                Box(
                                    Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "+", fontSize = with(LocalDensity.current) { (size * 0.4f).toSp() },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {},
                                    )
                                }
                            },
                        ) { CircleName(stringResource(Res.string.client_profiles_add), sizes) }
                    }
                }
            }
            if (state.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            ErrorText(state.error)
            // Nothing to choose, or the list could not be read: another try.
            if (state.profiles.isEmpty() && !state.busy) {
                OutlinedButton(onClick = vm::onForeground, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.common_retry)) }
            }
            TextButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_settings_change_server)) }
        }
    }
    if (manage) ManageProfilesDialog {
        manage = false
        runCatching { addFocus.requestFocus() }
    }
}

@Composable
private fun ProfileCircle(
    profile: Profile,
    sizes: PickerSizes,
    isSelected: Boolean,
    focusHere: Boolean,
    onFocus: (Boolean) -> Unit,
    onHover: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    val shown = profile.shownName(LocalAppLanguage.current)
    // Sanskrit has no app language yet: its name is a second line under the shown one.
    val sanskrit = profile.displayNames["sa"]?.trim()?.takeIf { it.isNotEmpty() && it != shown }
    val labels = listOfNotNull(
        if (profile.owner) stringResource(Res.string.client_profiles_owner) else null,
        if (profile.kids) stringResource(Res.string.client_profiles_kids) else null,
        if (profile.pin) stringResource(Res.string.client_profiles_pin_label) else null,
    ).joinToString(" · ")
    PickerCell(
        sizes, isSelected, check = true,
        Modifier.focusRequester(requester).testTag("profile-${profile.id}"),
        onFocus, onHover, onClick,
        circle = { size -> ProfileAvatar(profile, size) },
    ) {
        CircleName(shown, sizes)
        sanskrit?.let { CircleLine(it) }
        if (labels.isNotEmpty()) CircleLine(labels)
    }
    if (focusHere) LaunchedEffect(Unit) { focusWhenPlaced(requester) }
}

/** A circle with its lines below. The cell keeps the selected size, so nothing moves when the selection does. */
@Composable
private fun PickerCell(
    sizes: PickerSizes,
    isSelected: Boolean,
    check: Boolean,
    modifier: Modifier,
    onFocus: (Boolean) -> Unit,
    onHover: (Boolean) -> Unit,
    onClick: () -> Unit,
    circle: @Composable (Dp) -> Unit,
    lines: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(isHovered) { onHover(isHovered) }
    Column(
        modifier
            .width(sizes.cell)
            .onFocusChanged { onFocus(it.isFocused) }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { selected = isSelected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(sizes.selected), contentAlignment = Alignment.Center) {
            if (isSelected) {
                Box(Modifier.size(sizes.selected).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    circle(sizes.selected - 10.dp)
                }
                if (check) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(sizes.selected * 0.26f).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary).border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "✓", fontSize = with(LocalDensity.current) { (sizes.selected * 0.14f).toSp() }, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }
            } else {
                circle(sizes.avatar)
            }
        }
        lines()
    }
}

@Composable
private fun CircleName(name: String, sizes: PickerSizes) = Text(
    name,
    style = if (sizes.cell >= 168.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 4.dp),
)

@Composable
private fun CircleLine(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
)
