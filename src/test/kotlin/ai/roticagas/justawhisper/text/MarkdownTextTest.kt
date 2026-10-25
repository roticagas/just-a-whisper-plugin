package ai.roticagas.justawhisper.text

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownTextTest {
    @Test
    fun codeSpans() {
        assertEquals("`docNo`", MarkdownText.codeSpan("docNo"))
        assertEquals("``a`b``", MarkdownText.codeSpan("a`b"))
        assertEquals("`` `x ``", MarkdownText.codeSpan("`x"))
    }

    @Test
    fun toPlain() = assertEquals(
        "bold it code link img item",
        MarkdownText.toPlain("**bold** _it_ `code` [link](https://x.y) ![img](https://t/p.png)\n- item"),
    )

    @Test
    fun `toPlain shows inline html as literal text`() {
        assertEquals("use <b> here", MarkdownText.toPlain("use <b> here"))
    }

    @Test
    fun `toPlain shows html block as literal text`() {
        assertEquals("<div> needs a key prop", MarkdownText.toPlain("<div> needs a key prop"))
    }

    @Test
    fun `stripImageSyntax keeps only the alt text`() {
        assertEquals("t", MarkdownText.stripImageSyntax("![t](https://example.com/p.png)"))
        assertEquals("before t after", MarkdownText.stripImageSyntax("before ![t](https://x/p.png) after"))
        assertEquals("plain text", MarkdownText.stripImageSyntax("plain text"))
    }
}
