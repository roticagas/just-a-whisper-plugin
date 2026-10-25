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
}
