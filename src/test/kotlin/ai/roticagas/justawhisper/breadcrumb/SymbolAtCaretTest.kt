package ai.roticagas.justawhisper.breadcrumb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SymbolAtCaretTest {
    @Test
    fun identifierInMiddle() = assertEquals("docNo", SymbolAtCaret.identifierAt("val x = docNo.trim()", 10))

    @Test
    fun identifierAtEnd() = assertEquals("ttl", SymbolAtCaret.identifierAt("a + ttl", 7))

    @Test
    fun noneOnOperator() = assertNull(SymbolAtCaret.identifierAt("a + b", 2))
}
