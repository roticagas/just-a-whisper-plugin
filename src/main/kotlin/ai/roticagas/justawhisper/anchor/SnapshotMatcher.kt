package ai.roticagas.justawhisper.anchor

object SnapshotMatcher {
    private const val FUZZY_WINDOW = 50
    private const val MIN_RATIO = 0.80

    fun normalize(s: String): String = s.trim().replace(Regex("\\s+"), " ")

    /** 1-based line number, or null if nothing matches. */
    fun find(lines: List<String>, snapshot: String, hintLine: Int): Int? {
        val normalizedSnapshot = normalize(snapshot)
        if (normalizedSnapshot.isEmpty()) {
            return hintLine.takeIf { it in 1..lines.size }
        }
        val windowStart = (hintLine - 1 - FUZZY_WINDOW).coerceAtLeast(0)
        val windowEnd = (hintLine - 1 + FUZZY_WINDOW).coerceAtMost(lines.size - 1)
        return bestMatch(lines, normalizedSnapshot, windowStart..windowEnd, hintLine)
    }

    /**
     * Same exact-then-fuzzy rule as [find], but bounded to [range0] (0-based, inclusive) with no
     * widening beyond it — used inside a diff hunk, where the candidate lines are already known
     * and a match should never be found outside them.
     */
    fun findInRange(lines: List<String>, snapshot: String, range0: IntRange): Int? {
        if (range0.isEmpty()) return null
        val clamped = range0.first.coerceAtLeast(0)..range0.last.coerceAtMost(lines.size - 1)
        if (clamped.isEmpty()) return null
        val normalizedSnapshot = normalize(snapshot)
        if (normalizedSnapshot.isEmpty()) return clamped.first + 1
        return bestMatch(lines, normalizedSnapshot, clamped, clamped.first + 1)
    }

    private fun bestMatch(lines: List<String>, normalizedSnapshot: String, window: IntRange, hintLine: Int): Int? {
        val normalizedLines = lines.map { normalize(it) }

        val exactMatches = window.filter { normalizedLines[it] == normalizedSnapshot }
        if (exactMatches.isNotEmpty()) {
            return exactMatches.minByOrNull { Math.abs((it + 1) - hintLine) }?.plus(1)
        }

        var bestLine: Int? = null
        var bestRatio = 0.0
        var bestDistance = Int.MAX_VALUE
        for (i in window) {
            val ratio = levenshteinRatio(normalizedLines[i], normalizedSnapshot)
            if (ratio < MIN_RATIO) continue
            val distance = Math.abs((i + 1) - hintLine)
            if (ratio > bestRatio || (ratio == bestRatio && distance < bestDistance)) {
                bestLine = i + 1
                bestRatio = ratio
                bestDistance = distance
            }
        }
        return bestLine
    }

    private fun levenshteinRatio(a: String, b: String): Double {
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        return 1 - levenshtein(a, b).toDouble() / maxLen
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                dp[i][j] = if (a[i - 1] == b[j - 1]) {
                    dp[i - 1][j - 1]
                } else {
                    1 + minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
                }
            }
        }
        return dp[a.length][b.length]
    }
}
