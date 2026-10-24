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
}
