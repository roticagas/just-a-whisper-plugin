package ai.roticagas.justawhisper.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {
    @Test
    fun `picks camel and snake identifiers near caret by frequency`() {
        val text = """
            fun handle() {
                val x = TokenService.create()
                val it = TokenService.find(doc_no)
                TokenService.send(doc_no)
            }
        """.trimIndent()

        val result = PromptBuilder.identifiers(text, caretLine0 = 2)

        assertEquals(listOf("TokenService", "doc_no"), result)
    }

    @Test
    fun `respects radius`() {
        val lines = (0 until 20).map { i -> if (i == 0) "FarIdentifier" else "near_token$i" }
        val text = lines.joinToString("\n")

        val result = PromptBuilder.identifiers(text, caretLine0 = 15, radius = 2)

        assertEquals(false, result.contains("FarIdentifier"))
        assertEquals(true, result.contains("near_token14"))
        assertEquals(true, result.contains("near_token16"))
    }

    @Test
    fun `caps at max`() {
        val lines = (0 until 10).map { i -> "identifier_$i identifier_$i" } // each appears twice
        val text = lines.joinToString("\n")

        val result = PromptBuilder.identifiers(text, caretLine0 = 5, radius = 10, max = 3)

        assertEquals(3, result.size)
    }

    @Test
    fun `identifiersInRange only scans the given lines, ignoring code outside it`() {
        val text = """
            fun outsideBefore() { val NotIncluded = 1 }
            fun targetMethod() {
                val TokenService = lookup()
                val docNo = TokenService.docNo
            }
            fun outsideAfter() { val AlsoNotIncluded = 2 }
        """.trimIndent()
        val result = PromptBuilder.identifiersInRange(text, startLine0 = 1, endLine0 = 4)
        assertTrue(result.containsAll(listOf("TokenService", "docNo")))
        assertFalse(result.contains("NotIncluded"))
        assertFalse(result.contains("AlsoNotIncluded"))
    }

    @Test
    fun `identifiersInRange caps at max like identifiers does`() {
        val lines = (1..60).joinToString("\n") { "val snake_case_$it = $it" }
        val result = PromptBuilder.identifiersInRange(lines, startLine0 = 0, endLine0 = 59, max = 50)
        assertEquals(50, result.size)
    }

    @Test
    fun `identifiersInRange on a selection with no identifiers returns empty, and prompt() of that is blank`() {
        val text = "// just a comment\n// another comment\n"
        val result = PromptBuilder.identifiersInRange(text, startLine0 = 0, endLine0 = 1)
        assertEquals(emptyList<String>(), result)
        assertEquals("", PromptBuilder.prompt(result))
    }
}
