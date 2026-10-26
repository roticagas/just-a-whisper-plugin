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

/**
 * [onSubmit] reports success back via its callback instead of the caller assuming the save
 * landed — [ComposerBar] only clears the field on success, keeping the typed text on a failed
 * save (Phase 4 review I6), same contract the point/floating capture popup already honors.
 */
@Composable
fun ComposerBar(onSubmit: (String, (Boolean) -> Unit) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue("")) }

    TextField(
        value = value,
        onValueChange = { value = it },
        placeholder = { Text("☁ Floating whisper…") },
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                    val submitted = value.text
                    onSubmit(submitted) { success -> if (success) value = TextFieldValue("") }
                    true
                } else {
                    false
                }
            },
    )
}
