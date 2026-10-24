package ai.roticagas.justawhisper.breadcrumb

object SymbolAtCaret {
    /** Returns the maximal `[A-Za-z0-9_$]` run touching `offset`, or null if it starts with a digit or doesn't exist. */
    fun identifierAt(text: CharSequence, offset: Int): String? {
        if (offset < 0 || offset > text.length) return null

        var start = offset
        while (start > 0 && isIdentChar(text[start - 1])) start--
        var end = offset
        while (end < text.length && isIdentChar(text[end])) end++

        if (start == end) return null
        if (text[start].isDigit()) return null
        return text.substring(start, end)
    }

    private fun isIdentChar(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '$'
}
