package ai.roticagas.justawhisper.git

import org.junit.Assert.assertEquals
import org.junit.Test

class HunkTableTest {
    @Test
    fun insertion() {
        val t = UnifiedDiffParser.parse("@@ -10,0 +11,3 @@\n+a\n+b\n+c\n")
        assertEquals(LineMapping.Mapped(10), t.map(10))
        assertEquals(LineMapping.Mapped(14), t.map(11))
    }

    @Test
    fun deletion() {
        val t = UnifiedDiffParser.parse("@@ -5,2 +4,0 @@\n-x\n-y\n")
        assertEquals(LineMapping.InChangedHunk(4 until 4), t.map(5))
        assertEquals(LineMapping.Mapped(5), t.map(7))
        assertEquals(LineMapping.Mapped(4), t.map(4))
    }

    @Test
    fun replacement() {
        val t = UnifiedDiffParser.parse("@@ -20 +20,2 @@\n-a\n+b\n+c\n")
        assertEquals(LineMapping.InChangedHunk(20 until 22), t.map(20))
        assertEquals(LineMapping.Mapped(22), t.map(21))
    }

    @Test
    fun multipleHunksAccumulate() {
        val t = UnifiedDiffParser.parse("@@ -1,0 +2,2 @@\n+a\n+b\n@@ -10,3 +12,0 @@\n-x\n-y\n-z\n")
        assertEquals(LineMapping.Mapped(7), t.map(5))
        assertEquals(LineMapping.Mapped(12), t.map(13))
    }

    @Test
    fun emptyDiffIsIdentity() = assertEquals(LineMapping.Mapped(42), UnifiedDiffParser.parse("").map(42))

    @Test
    fun fromLineFragmentsConvertsInsertion() {
        val fragment = FakeLineFragment(startLine1 = 10, endLine1 = 10, startLine2 = 10, endLine2 = 13)
        val table = HunkTable.fromLineFragments(listOf(fragment))
        assertEquals(LineMapping.Mapped(10), table.map(10))
        assertEquals(LineMapping.Mapped(14), table.map(11))
    }
}
