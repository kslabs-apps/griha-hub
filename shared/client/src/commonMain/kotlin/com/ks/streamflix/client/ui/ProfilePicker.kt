package com.ks.streamflix.client.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Profile
import com.ks.streamflix.api.ProfileNames
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_profiles_add
import com.ks.streamflix.client.resources.client_profiles_edit
import com.ks.streamflix.client.resources.client_profiles_edit_choose_photo
import com.ks.streamflix.client.resources.client_profiles_edit_hindi_name
import com.ks.streamflix.client.resources.client_profiles_edit_initials
import com.ks.streamflix.client.resources.client_profiles_edit_name
import com.ks.streamflix.client.resources.client_profiles_edit_owner_pin
import com.ks.streamflix.client.resources.client_profiles_edit_photo_selected
import com.ks.streamflix.client.resources.client_profiles_edit_picture
import com.ks.streamflix.client.resources.client_profiles_edit_sanskrit_name
import com.ks.streamflix.client.resources.client_profiles_edit_save
import com.ks.streamflix.client.resources.client_profiles_edit_server_only
import com.ks.streamflix.client.resources.client_profiles_edit_title
import com.ks.streamflix.client.resources.client_profiles_heading
import com.ks.streamflix.client.resources.client_profiles_kids
import com.ks.streamflix.client.resources.client_profiles_owner
import com.ks.streamflix.client.resources.client_profiles_pin_label
import com.ks.streamflix.client.resources.client_settings_change_server
import com.ks.streamflix.client.resources.common_cancel
import com.ks.streamflix.client.resources.common_ok
import com.ks.streamflix.client.resources.common_retry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        val selected = 100.dp * scale
        // Keep enough horizontal room for the selected ring + card padding so the circle is never squeezed.
        val cell = maxOf(112.dp * scale, selected + 28.dp)
        PickerSizes(85.dp * scale, selected, cell, 28.dp * scale, Int.MAX_VALUE)
    }
    width < 600.dp -> {
        val cell = minOf((width - 16.dp) / 3, 120.dp)
        val selected = minOf(108.dp, cell)
        PickerSizes(selected * (96f / 108f), selected, cell, 8.dp, 3)
    }
    else -> PickerSizes(140.dp, 160.dp, 168.dp, 32.dp, Int.MAX_VALUE)
}

private const val ADD = Long.MIN_VALUE
private val ProfileCardShape = RoundedCornerShape(16.dp)

/** Edits requested for a profile's name, localized display names, avatar preset/cleared state, uploaded photo, and owner PIN. */
internal data class ProfileEditRequest(
    val profileId: Long,
    val name: String,
    val displayNames: Map<String, String>,
    val avatar: String?,
    val ownerPin: String? = null,
    val avatarBytes: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProfileEditRequest) return false
        return profileId == other.profileId &&
            name == other.name &&
            displayNames == other.displayNames &&
            avatar == other.avatar &&
            ownerPin == other.ownerPin &&
            (avatarBytes == null && other.avatarBytes == null ||
                (avatarBytes != null && other.avatarBytes != null && avatarBytes.contentEquals(other.avatarBytes)))
    }

    override fun hashCode(): Int {
        var result = profileId.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + displayNames.hashCode()
        result = 31 * result + (avatar?.hashCode() ?: 0)
        result = 31 * result + (ownerPin?.hashCode() ?: 0)
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        return result
    }
}

/** Who is watching (phase 2, train B): a profile, then its PIN if it has one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfilesScreen(
    vm: AppViewModel,
    state: UiState,
    onSaveProfile: (suspend (ProfileEditRequest) -> Result<Unit>)? = null,
    onPickPhoto: (() -> ByteArray?)? = null,
) {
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
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    val addFocus = remember { FocusRequester() }
    val editFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // The arrows move between the cards on every platform (Android does it for a remote by itself, a desktop keyboard does not).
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
        val isPhone = sizes.perRow == 3
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = if (isPhone) 4.dp else 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isPhone) 20.dp else 28.dp, Alignment.CenterVertically),
        ) {
            Text(
                stringResource(Res.string.client_profiles_heading), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
            )
            if (state.profiles.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(sizes.gap, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(if (isPhone) 14.dp else 24.dp),
                    maxItemsInEachRow = sizes.perRow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    state.profiles.forEach { profile ->
                        key(profile.id) {
                            ProfileCircle(
                                profile, sizes, selected == profile.id,
                                focusHere = isTv && profile.id == start,
                                focusStart = start,
                                profileCount = state.profiles.size,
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
                                    Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface)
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (viewer?.owner == true && state.profiles.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { editingProfile = state.profiles.firstOrNull { it.id == selected } ?: viewer },
                        modifier = Modifier.focusRequester(editFocus).focusRing(PillShape).testTag("profileEdit"),
                    ) { Text(stringResource(Res.string.client_profiles_edit)) }
                }
                TextButton(onClick = vm::changeServer, modifier = Modifier.focusRing(PillShape)) { Text(stringResource(Res.string.client_settings_change_server)) }
            }
        }
    }
    if (manage) ManageProfilesDialog {
        manage = false
        runCatching { addFocus.requestFocus() }
    }
    editingProfile?.let { initial ->
        val ownerHasPin = state.profiles.firstOrNull { it.owner }?.pin == true
        EditProfileDialog(
            profiles = state.profiles.ifEmpty { listOf(initial) },
            initialProfile = initial,
            ownerHasPin = ownerHasPin,
            onSave = onSaveProfile,
            onPickPhoto = onPickPhoto,
            onDismiss = {
                editingProfile = null
                runCatching { editFocus.requestFocus() }
            },
        )
    }
}

@Composable
private fun ProfileCircle(
    profile: Profile,
    sizes: PickerSizes,
    isSelected: Boolean,
    focusHere: Boolean,
    focusStart: Long?,
    profileCount: Int,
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
        if (labels.isNotEmpty()) {
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f), PillShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, PillShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                CircleLine(labels)
            }
        }
    }
    LaunchedEffect(focusHere, focusStart, profileCount) { if (focusHere) focusWhenPlaced(requester) }
}

/** A distinct rounded card with its circular avatar and lines below. The card keeps the selected size, so nothing shifts on focus. */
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
    val isPhone = sizes.perRow == 3
    val interaction = remember { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(isHovered) { onHover(isHovered) }
    val cardBg = if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    val borderWidth = if (isSelected) 2.5.dp else 1.dp
    Column(
        modifier
            .width(sizes.cell)
            .clip(ProfileCardShape)
            .background(cardBg, ProfileCardShape)
            .border(borderWidth, borderColor, ProfileCardShape)
            .onFocusChanged { onFocus(it.isFocused) }
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (isPhone) 4.dp else 10.dp, vertical = if (isPhone) 10.dp else 16.dp)
            .semantics { selected = isSelected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isPhone) 4.dp else 6.dp),
    ) {
        Box(Modifier.requiredSize(sizes.selected).aspectRatio(1f), contentAlignment = Alignment.Center) {
            if (isSelected) {
                Box(Modifier.requiredSize(sizes.selected).aspectRatio(1f).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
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
        Column(
            Modifier.heightIn(min = if (isPhone) 54.dp else 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isPhone) 2.dp else 4.dp),
        ) {
            lines()
        }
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

/**
 * Dialog for previewing and editing a profile's name and avatar preset (reusing [ProfilesApi.AVATAR_PRESETS]).
 * On paired devices ([onSave] is null), edits stay read-only and explain that profile changes are saved on
 * the server computer's dashboard (specs/viewing-profiles.md).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditProfileDialog(
    profiles: List<Profile>,
    initialProfile: Profile,
    onSave: (suspend (ProfileEditRequest) -> Result<Unit>)?,
    onDismiss: () -> Unit,
    ownerHasPin: Boolean = profiles.firstOrNull { it.owner }?.pin == true,
    onPickPhoto: (() -> ByteArray?)? = null,
) {
    var selectedId by remember(initialProfile.id) { mutableStateOf(initialProfile.id) }
    val current = profiles.firstOrNull { it.id == selectedId } ?: initialProfile
    var name by remember(current.id) { mutableStateOf(current.name) }
    var hindiName by remember(current.id) { mutableStateOf(current.displayNames["hi"].orEmpty()) }
    var sanskritName by remember(current.id) { mutableStateOf(current.displayNames["sa"].orEmpty()) }
    var avatar by remember(current.id) { mutableStateOf(current.avatar) }
    var stagedPhoto by remember(current.id) { mutableStateOf<ByteArray?>(null) }
    var stagedPreview by remember(current.id) { mutableStateOf<ImageBitmap?>(null) }
    var ownerPin by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val editable = onSave != null
    val preview = current.copy(
        name = name.trim().ifEmpty { current.name },
        avatar = avatar,
        displayNames = buildMap {
            hindiName.trim().takeIf { it.isNotEmpty() }?.let { put("hi", it) }
            sanskritName.trim().takeIf { it.isNotEmpty() }?.let { put("sa", it) }
        },
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.client_profiles_edit_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().widthIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (profiles.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        profiles.forEach { p ->
                            FilterChip(
                                selected = p.id == current.id,
                                onClick = { selectedId = p.id; error = null },
                                label = { Text(p.shownName(LocalAppLanguage.current), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("editProfileChip-${p.id}"),
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    val localImg = stagedPreview
                    if (localImg != null) {
                        Box(Modifier.size(68.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                            Image(localImg, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    } else {
                        ProfileAvatar(preview, 68.dp)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.client_profiles_edit_picture), style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(
                                        width = if (stagedPhoto == null && avatar == null) 2.5.dp else 1.dp,
                                        color = if (stagedPhoto == null && avatar == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    )
                                    .clickable(enabled = editable) {
                                        stagedPhoto = null
                                        stagedPreview = null
                                        avatar = null
                                    }
                                    .testTag("avatarPreset-none"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Aa", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            ProfilesApi.AVATAR_PRESETS.forEach { (presetId, rgb) ->
                                val picked = stagedPhoto == null && avatar == presetId
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF000000L or rgb.toLong()))
                                        .border(
                                            width = if (picked) 2.5.dp else 1.dp,
                                            color = if (picked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.4f),
                                            shape = CircleShape,
                                        )
                                        .clickable(enabled = editable) {
                                            stagedPhoto = null
                                            stagedPreview = null
                                            avatar = presetId
                                        }
                                        .testTag("avatarPreset-${presetId.removePrefix("preset:")}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (picked) Text("✓", style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (editable && onPickPhoto != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val bytes = withContext(Dispatchers.Default) { onPickPhoto() }
                                            if (bytes != null) {
                                                if (bytes.size > ProfilesApi.AVATAR_MAX_BYTES) {
                                                    error = "client.profiles.edit.photoTooLarge"
                                                } else {
                                                    stagedPhoto = bytes
                                                    stagedPreview = decodeImageBitmap(bytes)
                                                    error = null
                                                }
                                            }
                                        } catch (e: Throwable) {
                                            error = e.message ?: "client.profiles.edit.photoError"
                                        }
                                    }
                                },
                                enabled = !saving,
                                modifier = Modifier.focusRing(PillShape).testTag("editProfileChoosePhoto"),
                            ) {
                                Text(stringResource(Res.string.client_profiles_edit_choose_photo))
                            }
                        }
                        if (stagedPhoto != null) {
                            Text(
                                stringResource(Res.string.client_profiles_edit_photo_selected),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("editProfilePhotoSelected"),
                            )
                        } else if (avatar == null) {
                            Text(stringResource(Res.string.client_profiles_edit_initials), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= ProfileNames.MAX_LENGTH) name = it },
                    label = { Text(stringResource(Res.string.client_profiles_edit_name)) },
                    singleLine = true,
                    enabled = editable && !current.owner,
                    modifier = Modifier.fillMaxWidth().testTag("editProfileName"),
                )
                OutlinedTextField(
                    value = hindiName,
                    onValueChange = { if (it.length <= ProfileNames.MAX_LENGTH) hindiName = it },
                    label = { Text(stringResource(Res.string.client_profiles_edit_hindi_name)) },
                    singleLine = true,
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth().testTag("editProfileHindiName"),
                )
                OutlinedTextField(
                    value = sanskritName,
                    onValueChange = { if (it.length <= ProfileNames.MAX_LENGTH) sanskritName = it },
                    label = { Text(stringResource(Res.string.client_profiles_edit_sanskrit_name)) },
                    singleLine = true,
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth().testTag("editProfileSanskritName"),
                )
                if (editable && ownerHasPin) {
                    OutlinedTextField(
                        value = ownerPin,
                        onValueChange = { v -> ownerPin = v.filter { it in '0'..'9' }.take(ProfilesApi.PIN_MAX) },
                        label = { Text(stringResource(Res.string.client_profiles_edit_owner_pin)) },
                        singleLine = true,
                        enabled = !saving,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("editProfileOwnerPin"),
                    )
                }
                if (!editable) {
                    Text(
                        stringResource(Res.string.client_profiles_edit_server_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("editProfileServerOnly"),
                    )
                }
                ErrorText(error)
            }
        },
        dismissButton = if (editable) {
            {
                TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.focusRing(PillShape)) {
                    Text(stringResource(Res.string.common_cancel))
                }
            }
        } else null,
        confirmButton = {
            if (editable) {
                Button(
                    onClick = {
                        val trimmedName = name.trim()
                        if (trimmedName.isEmpty()) return@Button
                        if (ownerHasPin && ownerPin.length < ProfilesApi.PIN_MIN) {
                            error = "profiles.error.pinFormat"
                            return@Button
                        }
                        saving = true
                        error = null
                        val request = ProfileEditRequest(
                            profileId = current.id,
                            name = trimmedName,
                            displayNames = mapOf("hi" to hindiName.trim(), "sa" to sanskritName.trim()),
                            avatar = if (stagedPhoto != null) null else avatar,
                            ownerPin = ownerPin.takeIf { it.isNotEmpty() },
                            avatarBytes = stagedPhoto,
                        )
                        scope.launch {
                            val result = onSave(request)
                            saving = false
                            result.onSuccess { onDismiss() }.onFailure { error = it.message ?: "common.error.generic" }
                        }
                    },
                    enabled = !saving && name.trim().isNotEmpty(),
                    modifier = Modifier.focusRing(PillShape).testTag("editProfileSave"),
                ) {
                    Text(stringResource(Res.string.client_profiles_edit_save))
                }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.focusRing(PillShape).testTag("editProfileClose")) {
                    Text(stringResource(Res.string.common_ok))
                }
            }
        },
    )
}
