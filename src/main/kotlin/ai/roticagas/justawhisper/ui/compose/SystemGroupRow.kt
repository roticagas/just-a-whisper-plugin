package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.text.MarkdownText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.jewel.foundation.theme.LocalContentColor
import org.jetbrains.jewel.ui.component.Text

private typealias SystemGroupRowModel = ai.roticagas.justawhisper.ui.SystemGroupRow

@Composable
fun SystemGroupRow(row: SystemGroupRowModel, onToggle: () -> Unit, onNavigate: (Whisper) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.summary)
                Text(if (row.expanded) "⌄" else "›")
            }

            if (row.expanded) {
                row.whispers.forEach { w ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(w) }
                            .padding(start = 16.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(MarkdownText.toPlain(w.what))
                        Text("·")
                        Text(relativeTime(w.instant))
                        w.why?.let {
                            Text("·")
                            Text(MarkdownText.toPlain(it))
                        }
                    }
                }
            }
        }
    }
}
