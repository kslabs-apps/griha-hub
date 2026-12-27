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
import com.ks.streamflix.client.resources.client_problems_summary_annoying
import com.ks.streamflix.client.resources.client_problems_summary_cannot_use
import com.ks.streamflix.client.resources.client_problems_summary_crash
import com.ks.streamflix.client.resources.client_problems_summary_disconnect
import com.ks.streamflix.client.resources.client_problems_summary_disconnect_secs
import com.ks.streamflix.client.resources.client_problems_summary_does_not_start
import com.ks.streamflix.client.resources.client_problems_summary_dropped_many
import com.ks.streamflix.client.resources.client_problems_summary_dropped_one
import com.ks.streamflix.client.resources.client_problems_summary_first_frame
import com.ks.streamflix.client.resources.client_problems_summary_freeze
import com.ks.streamflix.client.resources.client_problems_summary_idea
import com.ks.streamflix.client.resources.client_problems_summary_idea_ver
import com.ks.streamflix.client.resources.client_problems_summary_jumping_slow
import com.ks.streamflix.client.resources.client_problems_summary_looks_wrong
import com.ks.streamflix.client.resources.client_problems_summary_playback_failed
import com.ks.streamflix.client.resources.client_problems_summary_playback_failed_step
import com.ks.streamflix.client.resources.client_problems_summary_playback_started
import com.ks.streamflix.client.resources.client_problems_summary_rebuffer_many
import com.ks.streamflix.client.resources.client_problems_summary_rebuffer_one
import com.ks.streamflix.client.resources.client_problems_summary_res_1080p
import com.ks.streamflix.client.resources.client_problems_summary_res_4k
import com.ks.streamflix.client.resources.client_problems_summary_res_720p
import com.ks.streamflix.client.resources.client_problems_summary_res_sd
import com.ks.streamflix.client.resources.client_problems_summary_something_else
import com.ks.streamflix.client.resources.client_problems_summary_sound_picture
import com.ks.streamflix.client.resources.client_problems_summary_stops_stutters
import com.ks.streamflix.client.resources.client_problems_summary_subtitles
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
 * Shared G3 "Report a problem" and "Problems and ideas" UI parts (Page 21 + Claude's reviews):
 * 1. Client-side localized summaries from structured fields (EN & HI); technical line strictly behind "Details ▸".
 * 2. No invented text: `ANNOYING` without a chosen TV symptom shows "Annoying" (HI: "परेशानी है"), never "Stopped or stuttered".
 * 3. Privacy copy: "Film titles and file names are never recorded by themselves. The name of this device and your own sentence are saved."
 * 4. Single title: "Report a problem"; "Problems and ideas" is its own page in Settings.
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

/** Client-side localized plain-language summary built from structured [entry] fields (EN & HI). */
@Composable
fun localizedProblemSummary(entry: ProblemEntry): String {
    val head = when {
        entry.tvChoice == TvProblemChoice.DOES_NOT_START -> stringResource(Res.string.client_problems_summary_does_not_start)
        entry.tvChoice == TvProblemChoice.STOPS_OR_STUTTERS -> stringResource(Res.string.client_problems_summary_stops_stutters)
        entry.tvChoice == TvProblemChoice.JUMPING_IS_SLOW -> stringResource(Res.string.client_problems_summary_jumping_slow)
        entry.tvChoice == TvProblemChoice.SOUND_AND_PICTURE -> stringResource(Res.string.client_problems_summary_sound_picture)
        entry.tvChoice == TvProblemChoice.SUBTITLES -> stringResource(Res.string.client_problems_summary_subtitles)
        entry.tvChoice == TvProblemChoice.LOOKS_WRONG -> stringResource(Res.string.client_problems_summary_looks_wrong)
        entry.tvChoice == TvProblemChoice.SOMETHING_ELSE -> stringResource(Res.string.client_problems_summary_something_else)
        entry.kind == ProblemKind.AUTO_PLAYBACK_FAILED ->
            entry.failureStep?.let { stringResource(Res.string.client_problems_summary_playback_failed_step, it) }
                ?: stringResource(Res.string.client_problems_summary_playback_failed)
        entry.kind == ProblemKind.AUTO_CRASH -> stringResource(Res.string.client_problems_summary_crash)
        entry.kind == ProblemKind.AUTO_FREEZE -> stringResource(Res.string.client_problems_summary_freeze)
        entry.kind == ProblemKind.AUTO_DISCONNECT -> {
            val ms = entry.disconnectMs
            if (ms != null && ms > 0) stringResource(Res.string.client_problems_summary_disconnect_secs, (ms / 1000).coerceAtLeast(1).toString())
            else stringResource(Res.string.client_problems_summary_disconnect)
        }
        entry.kind == ProblemKind.AUTO_PLAYBACK_START -> stringResource(Res.string.client_problems_summary_playback_started)
        entry.kind == ProblemKind.IDEA -> {
            val v = entry.appVersion
            if (v != null) stringResource(Res.string.client_problems_summary_idea_ver, prettyDeviceName(entry.deviceKind), v)
            else stringResource(Res.string.client_problems_summary_idea)
        }
        entry.kind == ProblemKind.ANNOYING -> stringResource(Res.string.client_problems_summary_annoying)
        else -> stringResource(Res.string.client_problems_summary_cannot_use)
    }
    val parts = mutableListOf(head)
    when (entry.resolution?.lowercase()) {
        "4k", "2160p" -> parts += stringResource(Res.string.client_problems_summary_res_4k)
        "1080p" -> parts += stringResource(Res.string.client_problems_summary_res_1080p)
        "720p" -> parts += stringResource(Res.string.client_problems_summary_res_720p)
        "sd", "480p" -> parts += stringResource(Res.string.client_problems_summary_res_sd)
    }
    entry.droppedFrames?.takeIf { it > 0 }?.let { d ->
        parts += if (d == 1) stringResource(Res.string.client_problems_summary_dropped_one)
        else stringResource(Res.string.client_problems_summary_dropped_many, d.toString())
    }
    entry.rebufferCount?.takeIf { it > 0 }?.let { r ->
        parts += if (r == 1) stringResource(Res.string.client_problems_summary_rebuffer_one)
        else stringResource(Res.string.client_problems_summary_rebuffer_many, r.toString())
    }
    if (entry.kind == ProblemKind.AUTO_PLAYBACK_START && entry.firstFrameMs != null && entry.firstFrameMs!! >= 0) {
        parts += stringResource(Res.string.client_problems_summary_first_frame, entry.firstFrameMs.toString())
    }
    return parts.joinToString(", ")
}

private fun prettyDeviceName(deviceKind: String?): String = when (deviceKind?.lowercase()) {
    "mac", "mac_desktop", "macos" -> "Mac"
    "windows", "windows_desktop" -> "Windows"
    "phone", "android_phone" -> "phone"
    "tv", "google_tv", "android_tv" -> "TV"
    else -> "Griha"
}

/**
 * Separate Settings page: "Problems and ideas" (Claude G3 changes).
 * Shows client-localized plain words by default; technical line is strictly behind "Details ▸".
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
                // Client-side localized plain words (never English-only server summary, never raw codes).
                Text(localizedProblemSummary(entry), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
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
