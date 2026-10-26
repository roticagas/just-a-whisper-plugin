package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.ui.NoteRow
import ai.roticagas.justawhisper.ui.TimelineViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.intellij.openapi.keymap.KeymapUtil
import org.jetbrains.jewel.ui.component.Text

@Composable
fun TimelineScreen(vm: TimelineViewModel) {
    val rows by vm.rows.collectAsState()
    val listState = rememberLazyListState()

    LaunchedEffect(rows.size) {
        if (rows.isNotEmpty()) listState.animateScrollToItem(rows.size - 1)
    }

    val pendingReveal by vm.reveal.collectAsState()
    LaunchedEffect(pendingReveal, rows) {
        val id = pendingReveal ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it.key == id }
        if (index >= 0) {
            listState.animateScrollToItem(index)
            vm.consumeReveal()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (rows.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val shortcut = KeymapUtil.getFirstKeyboardShortcutText("JustAWhisper.Whisper")
                Text("No whispers yet — press $shortcut in the editor, or type below for a floating whisper.")
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), state = listState) {
                items(rows, key = { it.key }) { row ->
                    when (row) {
                        is NoteRow -> NoteCard(
                            whisper = row.whisper,
                            anchor = row.anchor,
                            paths = vm.paths,
                            project = vm.project,
                            onNavigate = vm::navigate,
                            onEdit = vm::edit,
                            onDelete = vm::delete,
                        )
                        is ai.roticagas.justawhisper.ui.SystemGroupRow -> SystemGroupRow(
                            row = row,
                            onToggle = { vm.toggleGroup(row.key) },
                            onNavigate = vm::navigate,
                        )
                    }
                }
            }
        }
        ComposerBar(onSubmit = { text, onResult -> vm.submitFloating(text, onResult) })
    }
}
