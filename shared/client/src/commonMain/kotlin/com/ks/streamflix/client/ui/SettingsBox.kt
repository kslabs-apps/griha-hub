package com.ks.streamflix.client.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The boxes' icons: a few line drawings of our own (no icon library), built only when Settings is first opened. */
internal object SettingsIcons {
    val appearance by lazy { line("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 3v18 M12 8h7 M12 12h9 M12 16h7") }
    val server by lazy { line("M4 4h16v7H4z M4 13h16v7H4z M8 7.5h.01 M8 16.5h.01") }
    val playback by lazy { line("M7 4l13 8l-13 8z") }
    val updates by lazy { line("M12 3v12 M7 11l5 5l5-5 M4 21h16") }
    val computer by lazy { line("M3 4h18v12H3z M8 21h8 M12 16v5") }

    private fun line(path: String): ImageVector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
}

/** One section of Settings: its own box, with an icon and a heading (specs/settings-page.md). */
@Composable
internal fun SettingsBox(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        }
        content()
    }
}

/** The rows of a box: about 10 dp apart with a hairline between. Each row has a name, so one that comes or goes leaves the others alone. */
@Composable
internal fun SettingsRows(rows: List<Pair<String, @Composable () -> Unit>>) {
    Column {
        rows.forEachIndexed { i, (name, row) ->
            key(name) {
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Box(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { row() } }
            }
        }
    }
}
