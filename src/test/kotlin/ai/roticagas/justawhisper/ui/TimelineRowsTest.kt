package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TimelineRowsTest {
    private val t0: Instant = Instant.parse("2026-10-24T11:40:00Z")
    private fun at(seconds: Long): Instant = t0.plusSeconds(seconds)

    private fun h(id: String, at: Instant) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
        what = "note $id", timestamp = at.toString(), who = "roticagas", how = How.TYPED,
    )

    private fun s(id: String, at: Instant, what: String) = Whisper(
        id = id, kind = WhisperKind.SYSTEM, anchorType = AnchorType.FLOATING,
        what = what, timestamp = at.toString(), who = "roticagas", how = How.FIND_USAGES,
    )

    private fun m(id: String, at: Instant) = Whisper(
        id = id, kind = WhisperKind.MACHINE, anchorType = AnchorType.FLOATING,
        what = "machine note $id", timestamp = at.toString(), who = "claude-code",
    )

    @Test
    fun `sorted by when ascending regardless of input order`() {
        val h1 = h("h1", at(0))
        val h2 = h("h2", at(10))
        val h3 = h("h3", at(20))

        val rows = TimelineRows.build(listOf(h3, h1, h2), emptyMap(), emptySet())

        assertEquals(listOf("h1", "h2", "h3"), rows.map { it.key })
    }

    @Test
    fun `consecutive system whispers form one collapsed group keyed by first id`() {
        val h1 = h("h1", at(0))
        val s1 = s("s1", at(10), "Find Usages: `docNo`")
        val s2 = s("s2", at(20), "Find Text: `TokenService`")
        val h2 = h("h2", at(30))
        val s3 = s("s3", at(40), "Find Usages: `other`")

        val rows = TimelineRows.build(listOf(h1, s1, s2, h2, s3), emptyMap(), emptySet())

        assertEquals(4, rows.size)
        assertEquals(NoteRow(h1, null), rows[0])
        assertTrue(rows[1] is SystemGroupRow)
        assertEquals("s1", rows[1].key)
        assertEquals(listOf(s1, s2), (rows[1] as SystemGroupRow).whispers)
        assertFalse((rows[1] as SystemGroupRow).expanded)
        assertEquals(NoteRow(h2, null), rows[2])
        assertTrue(rows[3] is SystemGroupRow)
        assertEquals("s3", rows[3].key)
        assertEquals(listOf(s3), (rows[3] as SystemGroupRow).whispers)
    }

    @Test
    fun `expanded set expands only that group`() {
        val s1 = s("s1", at(0), "Find Usages: `docNo`")
        val h1 = h("h1", at(10))
        val s2 = s("s2", at(20), "Find Text: `TokenService`")

        val rows = TimelineRows.build(listOf(s1, h1, s2), emptyMap(), setOf("s1"))

        val group1 = rows.filterIsInstance<SystemGroupRow>().first { it.key == "s1" }
        val group2 = rows.filterIsInstance<SystemGroupRow>().first { it.key == "s2" }
        assertTrue(group1.expanded)
        assertFalse(group2.expanded)
    }

    @Test
    fun `appending a system whisper to the last run keeps the group key`() {
        val s1 = s("s1", at(0), "Find Usages: `docNo`")
        val s2 = s("s2", at(10), "Find Text: `TokenService`")
        val s3 = s("s3", at(20), "Find Usages: `other`")

        val before = TimelineRows.build(listOf(s1, s2), emptyMap(), emptySet())
        val after = TimelineRows.build(listOf(s1, s2, s3), emptyMap(), emptySet())

        assertEquals("s1", before.single().key)
        assertEquals("s1", after.single().key)
    }

    @Test
    fun `summary text`() {
        val group1 = TimelineRows.build(
            listOf(s("s1", at(0), "Find Usages: `docNo`")), emptyMap(), emptySet(),
        ).single() as SystemGroupRow
        assertEquals("🔍 1 search · Find Usages: docNo", group1.summary)

        val group3 = TimelineRows.build(
            listOf(
                s("s1", at(0), "Find Usages: `docNo`"),
                s("s2", at(10), "Find Text: `TokenService`"),
                s("s3", at(20), "Find Usages: `other`"),
            ),
            emptyMap(),
            emptySet(),
        ).single() as SystemGroupRow
        assertEquals("🔍 3 searches · Find Usages: docNo, Find Text: TokenService…", group3.summary)
    }

    @Test
    fun `machine whisper is an expanded NoteRow and splits system runs`() {
        val s1 = s("s1", at(0), "Find Usages: `docNo`")
        val m1 = m("m1", at(10))
        val s2 = s("s2", at(20), "Find Text: `TokenService`")

        val rows = TimelineRows.build(listOf(s1, m1, s2), emptyMap(), emptySet())

        assertEquals(3, rows.size)
        assertTrue(rows[0] is SystemGroupRow)
        assertEquals("s1", rows[0].key)
        assertEquals(NoteRow(m1, null), rows[1])
        assertTrue(rows[2] is SystemGroupRow)
        assertEquals("s2", rows[2].key)
    }

    @Test
    fun `anchor attached to note row`() {
        val h1 = h("h1", at(0))
        val anchor = ResolvedAnchor(5, AnchorStatus.UNCHANGED)

        val rows = TimelineRows.build(listOf(h1), mapOf("h1" to anchor), emptySet())

        assertEquals(anchor, (rows.single() as NoteRow).anchor)
    }
}
