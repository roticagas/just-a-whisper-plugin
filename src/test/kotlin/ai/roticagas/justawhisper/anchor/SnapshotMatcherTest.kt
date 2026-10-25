package ai.roticagas.justawhisper.anchor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotMatcherTest {
    private val lines = listOf("fun a() {", "    val x = 1", "}", "fun b() {", "  val   x = 1", "}")

    @Test
    fun exactAtHint() = assertEquals(2, SnapshotMatcher.find(lines, "    val x = 1", hintLine = 2))

    @Test
    fun whitespaceInsensitiveNearestToHint() = assertEquals(5, SnapshotMatcher.find(lines, "val x = 1", hintLine = 5))

    @Test
    fun duplicatePicksNearest() = assertEquals(6, SnapshotMatcher.find(lines, "}", hintLine = 6))

    @Test
    fun fuzzyWithinWindow() = assertEquals(2, SnapshotMatcher.find(lines, "    val x = 10", hintLine = 2))

    @Test
    fun noneReturnsNull() = assertNull(SnapshotMatcher.find(lines, "class TokenService", hintLine = 1))

    @Test
    fun blankSnapshotKeepsHintIfInRange() {
        assertEquals(3, SnapshotMatcher.find(lines, "", hintLine = 3)); assertNull(SnapshotMatcher.find(lines, "  ", hintLine = 99))
    }

    @Test
    fun exactMatchFarOutsideFuzzyWindowIsStillFound() {
        // Phase 5 review C2: the exact pass must never be limited to the ±50-line fuzzy window —
        // only the fuzzy fallback is windowed.
        val farLines = (1..200).map { "line$it" }.toMutableList()
        farLines[119] = "val target = 1" // 1-based line 120, 70 lines from the hint below
        assertEquals(120, SnapshotMatcher.find(farLines, "val target = 1", hintLine = 50))
    }
}
