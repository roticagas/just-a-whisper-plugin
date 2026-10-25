package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.ui.LinkPolicy
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.intellij.ide.BrowserUtil
import org.jetbrains.jewel.intui.markdown.bridge.ProvideMarkdownStyling
import org.jetbrains.jewel.markdown.Markdown

/**
 * Renders the D24 Markdown subset with the platform-bundled Jewel Markdown renderer. No images
 * extension module is depended on, so an image node falls back to its alt text with zero network
 * access, and raw HTML renders as literal text since Jewel has no HTML engine to interpret it —
 * both the default behavior of the bare `core` + `ideLafBridgeStyling` modules used here.
 */
@Composable
fun WhisperMarkdown(md: String, modifier: Modifier = Modifier) {
    ProvideMarkdownStyling {
        Markdown(
            markdown = md,
            modifier = modifier,
            selectable = true,
            onUrlClick = { url -> if (LinkPolicy.isOpenable(url)) BrowserUtil.browse(url) },
        )
    }
}
