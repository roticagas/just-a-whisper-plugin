package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.text.MarkdownText
import ai.roticagas.justawhisper.ui.LinkPolicy
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.intellij.ide.BrowserUtil
import org.jetbrains.jewel.intui.markdown.bridge.ProvideMarkdownStyling
import org.jetbrains.jewel.markdown.Markdown

/**
 * Renders the D24 Markdown subset with the platform-bundled Jewel Markdown renderer. No images
 * extension module is depended on, so nothing is ever fetched over the network (D24's "zero
 * network" requirement) and raw inline HTML renders as literal text since Jewel has no HTML
 * engine to interpret it — but without an images extension, Jewel's default inline-content
 * fallback for an image is its *raw* `![alt](src)` syntax, not just `alt` (Phase 4 review I4),
 * so [MarkdownText.stripImageSyntax] runs first to turn it into plain `alt` text before this
 * ever reaches the renderer.
 */
@Composable
fun WhisperMarkdown(md: String, modifier: Modifier = Modifier) {
    ProvideMarkdownStyling {
        Markdown(
            markdown = MarkdownText.stripImageSyntax(md),
            modifier = modifier,
            selectable = true,
            onUrlClick = { url -> if (LinkPolicy.isOpenable(url)) BrowserUtil.browse(url) },
        )
    }
}
