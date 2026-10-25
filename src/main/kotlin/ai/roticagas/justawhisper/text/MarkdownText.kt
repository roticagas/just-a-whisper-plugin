package ai.roticagas.justawhisper.text

import org.commonmark.node.AbstractVisitor
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.Parser

object MarkdownText {
    private val parser: Parser = Parser.builder().build()

    /**
     * Fences [s] as inline code: one more backtick than the longest backtick run already in [s],
     * padded with a single space on both sides if [s] starts or ends with a backtick (the
     * standard CommonMark rule for disambiguating a code span's own fences from its content).
     */
    fun codeSpan(s: String): String {
        val longestRun = Regex("`+").findAll(s).maxOfOrNull { it.value.length } ?: 0
        val fence = "`".repeat(longestRun + 1)
        val content = if (s.startsWith("`") || s.endsWith("`")) " $s " else s
        return "$fence$content$fence"
    }

    /**
     * Renders [md] as plain text for surfaces that can't render Markdown (ghost text, group
     * summaries, balloons): link/image targets are dropped (keeping link text / image alt text),
     * block boundaries become a single space, and the result's whitespace is collapsed.
     */
    fun toPlain(md: String): String {
        val sb = StringBuilder()
        parser.parse(md).accept(
            object : AbstractVisitor() {
                override fun visit(text: Text) {
                    sb.append(text.literal)
                }

                override fun visit(code: Code) {
                    sb.append(code.literal)
                }

                // D24: "raw HTML is shown as text" applies to every plain-text surface, not only
                // the Jewel renderer — without these, an HTML node silently vanished instead.
                override fun visit(htmlInline: HtmlInline) {
                    sb.append(htmlInline.literal)
                }

                override fun visit(htmlBlock: HtmlBlock) {
                    sb.append(htmlBlock.literal).append(' ')
                }

                override fun visit(softLineBreak: SoftLineBreak) {
                    sb.append(' ')
                }

                override fun visit(hardLineBreak: HardLineBreak) {
                    sb.append(' ')
                }

                override fun visit(fencedCodeBlock: FencedCodeBlock) {
                    sb.append(fencedCodeBlock.literal).append(' ')
                }

                override fun visit(indentedCodeBlock: IndentedCodeBlock) {
                    sb.append(indentedCodeBlock.literal).append(' ')
                }

                override fun visit(paragraph: Paragraph) {
                    visitChildren(paragraph)
                    sb.append(' ')
                }

                override fun visit(heading: Heading) {
                    visitChildren(heading)
                    sb.append(' ')
                }

                override fun visit(blockQuote: BlockQuote) {
                    visitChildren(blockQuote)
                    sb.append(' ')
                }

                override fun visit(listItem: ListItem) {
                    visitChildren(listItem)
                    sb.append(' ')
                }
            }
        )
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    private val IMAGE_SYNTAX = Regex("""!\[([^\]]*)\]\([^)]*\)""")

    /**
     * Replaces every `![alt](src)` with its bare `alt` text. The platform-bundled Jewel
     * Markdown renderer has no image-fetching extension on its classpath here (D24's
     * "zero network" requirement), but without this it falls back to showing the raw
     * `![alt](src "title")` syntax verbatim instead of just `alt` (Phase 4 review I4) — this
     * runs on the source text [WhisperMarkdown] feeds to the renderer, not on already-rendered
     * output.
     */
    fun stripImageSyntax(md: String): String = IMAGE_SYNTAX.replace(md) { it.groupValues[1] }
}
