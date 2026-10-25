package ai.roticagas.justawhisper.ui

object LinkPolicy {
    private val OPENABLE_SCHEMES = setOf("http", "https", "mailto")

    fun isOpenable(url: String): Boolean {
        val scheme = url.substringBefore(':', missingDelimiterValue = "")
        return scheme.isNotEmpty() && scheme.lowercase() in OPENABLE_SCHEMES
    }
}
