package com.ks.streamflix.client.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_ledger_cancel
import com.ks.streamflix.client.resources.client_ledger_empty_error
import com.ks.streamflix.client.resources.client_ledger_fault_toggle
import com.ks.streamflix.client.resources.client_ledger_kind_bug
import com.ks.streamflix.client.resources.client_ledger_kind_idea
import com.ks.streamflix.client.resources.client_ledger_kind_ux_polish
import com.ks.streamflix.client.resources.client_ledger_note_button
import com.ks.streamflix.client.resources.client_ledger_note_dialog_title
import com.ks.streamflix.client.resources.client_ledger_note_label
import com.ks.streamflix.client.resources.client_ledger_note_saved
import com.ks.streamflix.client.resources.client_ledger_open_count
import com.ks.streamflix.client.resources.client_ledger_privacy_hint
import com.ks.streamflix.client.resources.client_ledger_save
import com.ks.streamflix.client.resources.client_ledger_secret_rejected
import com.ks.streamflix.client.resources.client_ledger_title
import com.ks.streamflix.client.ui.OnOffDropDown
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.SettingRow
import com.ks.streamflix.client.ui.SettingsRows
import com.ks.streamflix.client.ui.SettingsSection
import com.ks.streamflix.client.ui.focusRing
import com.ks.streamflix.client.ui.focusWhenPlaced
import org.jetbrains.compose.resources.stringResource

private const val MAX_NOTE_LENGTH = 1024

/**
 * Spec 96 §2 offline issue ledger section for Settings.
 * Works 100% offline (even when no server is paired) and stays D-pad focusable on Google TV.
 */
@Composable
internal fun LocalLedgerSection(
    ledger: LocalLedger,
    isTv: Boolean,
    screenId: String = "settings",
) {
    var faultEnabled by remember(ledger) { mutableStateOf(ledger.faultJournalEnabled) }
    var openCount by remember(ledger) { mutableIntStateOf(ledger.openNotes().size) }
    var showDialog by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }
    val noteButtonFocus = remember { FocusRequester() }

    SettingsSection(stringResource(Res.string.client_ledger_title)) {
        SettingsRows(
            listOf(
                "ledgerFaultToggle" to {
                    SettingRow(stringResource(Res.string.client_ledger_fault_toggle)) {
                        OnOffDropDown(faultEnabled, tag = "settingLedgerFault") { enabled ->
                            faultEnabled = enabled
                            ledger.faultJournalEnabled = enabled
                        }
                    }
                    Text(
                        stringResource(Res.string.client_ledger_privacy_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                "ledgerNoteAction" to {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                savedBanner = false
                                showDialog = true
                            },
                            modifier = Modifier
                                .focusRequester(noteButtonFocus)
                                .focusRing(PillShape)
                                .heightIn(min = 48.dp)
                                .testTag("ledgerNoteButton"),
                        ) {
                            Text(stringResource(Res.string.client_ledger_note_button))
                        }
                        if (savedBanner) {
                            Text(
                                stringResource(Res.string.client_ledger_note_saved),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (openCount > 0) {
                            Text(
                                stringResource(Res.string.client_ledger_open_count, openCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            ),
        )
    }

    if (showDialog) {
        LocalLedgerNoteDialog(
            isTv = isTv,
            onDismiss = {
                showDialog = false
                runCatching { noteButtonFocus.requestFocus() }
            },
            onSubmit = { kind, text ->
                when (val result = ledger.submitNote(kind = kind, text = text, screenId = screenId)) {
                    is NoteSubmitResult.Saved -> {
                        openCount = ledger.openNotes().size
                        savedBanner = true
                        showDialog = false
                        runCatching { noteButtonFocus.requestFocus() }
                        result
                    }
                    else -> result
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalLedgerNoteDialog(
    isTv: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (LedgerNoteKind, String) -> NoteSubmitResult,
) {
    var selectedKind by remember { mutableStateOf(LedgerNoteKind.Bug) }
    var noteText by remember { mutableStateOf("") }
    var errorRes by remember { mutableStateOf<NoteSubmitResult?>(null) }
    val firstKindFocus = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.client_ledger_note_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        LedgerNoteKind.Bug to stringResource(Res.string.client_ledger_kind_bug),
                        LedgerNoteKind.UxPolish to stringResource(Res.string.client_ledger_kind_ux_polish),
                        LedgerNoteKind.Idea to stringResource(Res.string.client_ledger_kind_idea),
                    ).forEachIndexed { index, (kind, label) ->
                        val isSelected = selectedKind == kind
                        val mod = Modifier
                            .then(if (index == 0) Modifier.focusRequester(firstKindFocus) else Modifier)
                            .focusRing(PillShape)
                            .heightIn(min = 48.dp)
                            .testTag("ledgerKind_${kind.wireName}")
                        if (isSelected) {
                            Button(onClick = { selectedKind = kind }, modifier = mod) { Text(label) }
                        } else {
                            OutlinedButton(onClick = { selectedKind = kind }, modifier = mod) { Text(label) }
                        }
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = {
                        if (it.length <= MAX_NOTE_LENGTH) {
                            noteText = it
                            errorRes = null
                        }
                    },
                    label = { Text(stringResource(Res.string.client_ledger_note_label)) },
                    minLines = if (isTv) 2 else 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("ledgerNoteInput"),
                )
                when (errorRes) {
                    NoteSubmitResult.SecretRejected -> Text(
                        stringResource(Res.string.client_ledger_secret_rejected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    NoteSubmitResult.Empty -> Text(
                        stringResource(Res.string.client_ledger_empty_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> Unit
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val outcome = onSubmit(selectedKind, noteText)
                    if (outcome !is NoteSubmitResult.Saved) {
                        errorRes = outcome
                    }
                },
                modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp).testTag("ledgerNoteSave"),
            ) {
                Text(stringResource(Res.string.client_ledger_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.focusRing(PillShape).heightIn(min = 48.dp).testTag("ledgerNoteCancel"),
            ) {
                Text(stringResource(Res.string.client_ledger_cancel))
            }
        },
    )

    LaunchedEffect(Unit) {
        if (isTv) focusWhenPlaced(firstKindFocus)
    }
}
