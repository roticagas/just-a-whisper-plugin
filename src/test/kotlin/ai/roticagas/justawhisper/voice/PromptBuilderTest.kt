package ai.roticagas.justawhisper.voice

import org.junit.Assert.assertEquals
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
}
