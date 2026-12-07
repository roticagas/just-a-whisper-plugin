@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ai.roticagas.justawhisper.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.icons.AllIconsKeys

/**
 * [onSubmit] reports success back via its callback instead of the caller assuming the save
 * landed — [ComposerBar] only clears the field on success, keeping the typed text on a failed
 * save (Phase 4 review I6), same contract the point/floating capture popup already honors.
 */
@Composable
fun ComposerBar(onSubmit: (String, (Boolean) -> Unit) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue("")) }

    fun submit() {
        val submitted = value.text
        if (submitted.isBlank()) return
        onSubmit(submitted) { success -> if (success) value = TextFieldValue("") }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(JewelTheme.globalColors.borders.normal.copy(alpha = 0.55f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text("Floating whisper…") },
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                            submit()
                            true
                        } else {
                            false
                        }
                    },
            )
            Tooltip(tooltip = { Text("Send floating whisper (Enter)") }) {
                IconButton(
                    onClick = ::submit,
                    enabled = value.text.isNotBlank(),
                    modifier = Modifier
                        .size(28.dp)
                        .let { if (value.text.isNotBlank()) it.pointerHoverIcon(PointerIcon.Hand) else it },
                ) {
                    Icon(
                        key = AllIconsKeys.Actions.Forward,
                        contentDescription = "Send",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
