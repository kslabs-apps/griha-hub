package com.ks.streamflix.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One calm, flat section of Settings: a quiet heading above its rows with no outer box border. */
@Composable
internal fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

/** The rows of a section separated by subtle hairlines, keyed so dynamic rows leave siblings undisturbed. */
@Composable
internal fun SettingsRows(rows: List<Pair<String, @Composable () -> Unit>>) {
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { i, (name, row) ->
            key(name) {
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { row() }
                }
            }
        }
    }
}
