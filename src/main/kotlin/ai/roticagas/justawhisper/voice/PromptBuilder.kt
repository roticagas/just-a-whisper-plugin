package ai.roticagas.justawhisper.voice

/**
 * Builds the whisper.cpp identifier-biasing prompt (D22): the code identifiers near the caret,
 * ranked by frequency then first occurrence, so the STT model is primed to recognize them.
 */
object PromptBuilder {
    private val IDENTIFIER = Regex("""\b[A-Za-z_][A-Za-z0-9_]{2,}\b""")

    /** Camel/snake identifiers within [radius] lines of [caretLine0] (0-indexed), by frequency. */
    fun identifiers(text: CharSequence, caretLine0: Int, radius: Int = 100, max: Int = 50): List<String> {
        val lines = text.toString().split("\n")
        val from = (caretLine0 - radius).coerceAtLeast(0)
        val to = (caretLine0 + radius).coerceAtMost(lines.size - 1)
        if (from > to) return emptyList()
        val window = lines.subList(from, to + 1).joinToString("\n")
        return rank(window, max)
    }

    /** Camel/snake identifiers within the 0-indexed line range [startLine0, endLine0] (inclusive), by frequency. */
    fun identifiersInRange(text: CharSequence, startLine0: Int, endLine0: Int, max: Int = 50): List<String> {
        val lines = text.toString().split("\n")
        val from = startLine0.coerceAtLeast(0)
        val to = endLine0.coerceAtMost(lines.size - 1)
        if (from > to) return emptyList()
        val window = lines.subList(from, to + 1).joinToString("\n")
        return rank(window, max)
    }

    private fun rank(window: CharSequence, max: Int): List<String> {
        val counts = LinkedHashMap<String, Int>()
        for (match in IDENTIFIER.findAll(window)) {
            val token = match.value
            if (!isIdentifierLike(token)) continue
            counts[token] = (counts[token] ?: 0) + 1
        }
        return counts.entries
            .sortedByDescending { it.value } // stable: ties keep first-occurrence (insertion) order
            .map { it.key }
            .take(max)
    }

    private fun isIdentifierLike(token: String): Boolean =
        token.contains('_') || token.drop(1).any { it.isUpperCase() }

    fun prompt(ids: List<String>): String = ids.joinToString(", ")
}
