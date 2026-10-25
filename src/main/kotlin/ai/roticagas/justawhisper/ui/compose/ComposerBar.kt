package ai.roticagas.justawhisper.ui.compose

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField

@Composable
fun ComposerBar(onSubmit: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue("")) }

    TextField(
        value = value,
        onValueChange = { value = it },
        placeholder = { Text("Whisper a thought…") },
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                    onSubmit(value.text)
                    value = TextFieldValue("")
                    true
                } else {
                    false
                }
            },
    )
}
