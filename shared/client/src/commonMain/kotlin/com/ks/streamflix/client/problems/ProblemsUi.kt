package com.ks.streamflix.client.problems

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ProblemEntry
import com.ks.streamflix.api.ProblemKind
import com.ks.streamflix.api.ProblemsApi
import com.ks.streamflix.api.TvProblemChoice
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_problems_cancel
import com.ks.streamflix.client.resources.client_problems_delete
import com.ks.streamflix.client.resources.client_problems_delete_all
import com.ks.streamflix.client.resources.client_problems_details
import com.ks.streamflix.client.resources.client_problems_empty
import com.ks.streamflix.client.resources.client_problems_enabled
import com.ks.streamflix.client.resources.client_problems_hide_details
import com.ks.streamflix.client.resources.client_problems_kind_annoying
import com.ks.streamflix.client.resources.client_problems_kind_cannot_use
import com.ks.streamflix.client.resources.client_problems_kind_idea
import com.ks.streamflix.client.resources.client_problems_list_title
import com.ks.streamflix.client.resources.client_problems_note_label
import com.ks.streamflix.client.resources.client_problems_privacy_body
import com.ks.streamflix.client.resources.client_problems_privacy_title
import com.ks.streamflix.client.resources.client_problems_report_title
import com.ks.streamflix.client.resources.client_problems_save
import com.ks.streamflix.client.resources.client_problems_tv_does_not_start
import com.ks.streamflix.client.resources.client_problems_tv_hint
import com.ks.streamflix.client.resources.client_problems_tv_jumping_slow
import com.ks.streamflix.client.resources.client_problems_tv_looks_wrong
import com.ks.streamflix.client.resources.client_problems_tv_something_else
import com.ks.streamflix.client.resources.client_problems_tv_sound_picture
import com.ks.streamflix.client.resources.client_problems_tv_stops_stutters
import com.ks.streamflix.client.resources.client_problems_tv_subtitles
import com.ks.streamflix.client.ui.LookTokens
import com.ks.streamflix.client.ui.PillShape
import com.ks.streamflix.client.ui.focusRing
import org.jetbrains.compose.resources.stringResource

/**
 * Shared G3 "Report a problem" and "Problems and ideas" UI parts (Page 21 + Claude's 3 review changes):
 * 1. List shows plain words; technical line appears only after opening "Details".
 * 2. Privacy copy: "Titles and names are never recorded by themselves. Your own sentence is saved as you write it."
 * 3. Single title on computer/phone/TV: "Report a problem"; "Problems and ideas" is its own page in Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportProblemForm(
    isTv: Boolean,
    onSubmit: (kind: ProblemKind, tvChoice: TvProblemChoice?, note: String?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            stringResource(Res.string.client_problems_report_title),
            style = if (isTv) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (isTv) {
            Text(stringResource(Res.string.client_problems_tv_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val options = listOf(
                TvProblemChoice.DOES_NOT_START to stringResource(Res.string.client_problems_tv_does_not_start),
                TvProblemChoice.STOPS_OR_STUTTERS to stringResource(Res.string.client_problems_tv_stops_stutters),
                TvProblemChoice.JUMPING_IS_SLOW to stringResource(Res.string.client_problems_tv_jumping_slow),
                TvProblemChoice.SOUND_AND_PICTURE to stringResource(Res.string.client_problems_tv_sound_picture),
                TvProblemChoice.SUBTITLES to stringResource(Res.string.client_problems_tv_subtitles),
                TvProblemChoice.LOOKS_WRONG to stringResource(Res.string.client_problems_tv_looks_wrong),
                TvProblemChoice.SOMETHING_ELSE to stringResource(Res.string.client_problems_tv_something_else),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                options.forEach { (choice, label) ->
                    OutlinedButton(
                        onClick = { onSubmit(ProblemKind.ANNOYING, choice, null) },
                        modifier = Modifier.focusRing(PillShape),
                    ) { Text(label) }
                }
            }
            ProblemPrivacyBox()
            OutlinedButton(onClick = onCancel, modifier = Modifier.focusRing(PillShape)) {
                Text(stringResource(Res.string.client_problems_cancel))
            }
        } else {
            var kind by remember { mutableStateOf(ProblemKind.CANNOT_USE) }
            var note by remember { mutableStateOf("") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ProblemKind.CANNOT_USE to stringResource(Res.string.client_problems_kind_cannot_use),
                    ProblemKind.ANNOYING to stringResource(Res.string.client_problems_kind_annoying),
                    ProblemKind.IDEA to stringResource(Res.string.client_problems_kind_idea),
                ).forEach { (k, label) ->
                    val selected = kind == k
                    if (selected) {
                        Button(onClick = { kind = k }, modifier = Modifier.focusRing(PillShape)) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { kind = k }, modifier = Modifier.focusRing(PillShape)) { Text(label) }
                    }
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= ProblemsApi.MAX_NOTE_CHARS) note = it },
                label = { Text(stringResource(Res.string.client_problems_note_label)) },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            ProblemPrivacyBox()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onSubmit(kind, null, note.trim().takeIf { it.isNotEmpty() }) },
                    modifier = Modifier.focusRing(PillShape),
                ) { Text(stringResource(Res.string.client_problems_save)) }
                OutlinedButton(onClick = onCancel, modifier = Modifier.focusRing(PillShape)) {
                    Text(stringResource(Res.string.client_problems_cancel))
                }
            }
        }
    }
}

@Composable
fun ProblemPrivacyBox(modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(LookTokens.CardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, LookTokens.CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(Res.string.client_problems_privacy_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(Res.string.client_problems_privacy_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Separate Settings page: "Problems and ideas" (Claude G3 changes #1 and #3).
 * Shows plain words by default; technical line is strictly behind the "Details" toggle.
 */
@Composable
fun ProblemsListPage(
    entries: List<ProblemEntry>,
    enabled: Boolean,
    usedBytes: Long,
    onToggleEnabled: (Boolean) -> Unit,
    onDeleteOne: (String) -> Unit,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.client_problems_list_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (entries.isNotEmpty()) {
                OutlinedButton(onClick = onDeleteAll, modifier = Modifier.focusRing(PillShape)) {
                    Text(stringResource(Res.string.client_problems_delete_all))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.client_problems_enabled), style = MaterialTheme.typography.bodyMedium)
                Text("${(usedBytes / 1024).coerceAtLeast(0)} KB / 5 MB · 30 days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = enabled, onCheckedChange = onToggleEnabled)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (entries.isEmpty()) {
            Text(stringResource(Res.string.client_problems_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            entries.forEach { entry ->
                ProblemEntryRow(entry, onDelete = { onDeleteOne(entry.id) })
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
internal fun ProblemEntryRow(
    entry: ProblemEntry,
    onDelete: () -> Unit,
) {
    var showDetails by remember(entry.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    listOfNotNull(entry.deviceName ?: entry.deviceKind, entry.appVersion?.let { "v$it" }).joinToString(" · ").ifEmpty { "Griha Hub" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Claude G3 rule #1: plain words in the list by default!
                Text(entry.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                entry.note?.let { note ->
                    Text("“$note”", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = onDelete, modifier = Modifier.focusRing(PillShape)) {
                Text(stringResource(Res.string.client_problems_delete))
            }
        }
        Row(
            Modifier.clickable { showDetails = !showDetails }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (showDetails) stringResource(Res.string.client_problems_hide_details) else stringResource(Res.string.client_problems_details),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showDetails) {
            Text(
                entry.details,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
