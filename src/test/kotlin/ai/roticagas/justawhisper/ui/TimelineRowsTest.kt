package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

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
    fun `anchor attached to note row and system group row`() {
        val h1 = h("h1", at(0))
        val s1 = s("s1", at(10), "Find Text: `foo`")
        val hAnchor = ResolvedAnchor(5, AnchorStatus.UNCHANGED)
        val sAnchor = ResolvedAnchor(12, AnchorStatus.SHIFTED)

        val rows = TimelineRows.build(listOf(h1, s1), mapOf("h1" to hAnchor, "s1" to sAnchor), emptySet())

        assertEquals(hAnchor, (rows[0] as NoteRow).anchor)
        assertEquals(sAnchor, (rows[1] as SystemGroupRow).anchors["s1"])
    }

    private fun anchored(id: String, filePath: String, line: Int, at: Instant) = Whisper(
        id = id,
        kind = WhisperKind.HUMAN,
        anchorType = AnchorType.POINT,
        where = Where(filePath = filePath, originalLine = line, lineContentSnapshot = "code"),
        what = "note $id",
        timestamp = at.toString(),
        who = "roticagas",
        how = How.TYPED,
    )

    @Test
    fun `timeline date dividers group rows into Today, Yesterday, and earlier dates`() {
        val today = LocalDate.of(2026, 10, 24)
        val prevYearNote = h("y1", Instant.parse("2025-12-01T10:00:00Z"))
        val sameYearNote = h("d1", Instant.parse("2026-10-20T10:00:00Z"))
        val yesterdayNote = h("d2", Instant.parse("2026-10-23T15:00:00Z"))
        val todayNote1 = h("t1", Instant.parse("2026-10-24T09:00:00Z"))
        val todayNote2 = h("t2", Instant.parse("2026-10-24T11:00:00Z"))

        val rows = TimelineRows.build(
            listOf(prevYearNote, sameYearNote, yesterdayNote, todayNote1, todayNote2),
            emptyMap(),
            emptySet(),
            includeDateDividers = true,
            zoneId = ZoneOffset.UTC,
            today = today,
        )

        val dividers = rows.filterIsInstance<DateDividerRow>()
        assertEquals(listOf("Dec 1, 2025", "Tue, Oct 20", "Yesterday", "Today"), dividers.map { it.label })
        assertEquals(9, rows.size) // 4 dividers + 5 notes (Today has 2 notes under 1 divider)
    }

    @Test
    fun `compact folder tree merges single-child directories, nests files, and handles collapse`() {
        val floating = h("f1", at(0))
        val sys = s("s1", at(5), "Find Usages: `x`")
        val rootNote = anchored("r1", "README.md", 3, at(10))
        val uiNote2 = anchored("u2", "src/main/kotlin/ui/Card.kt", 20, at(15))
        val uiNote1 = anchored("u1", "src/main/kotlin/ui/Card.kt", 5, at(20))
        val apiNote = anchored("a1", "src/main/kotlin/api/Client.kt", 10, at(25))

        val nodes = CompactFolderTree.build(
            listOf(floating, sys, rootNote, uiNote2, uiNote1, apiNote),
            emptyMap(),
            collapsedKeys = setOf("file:src/main/kotlin/ui/Card.kt"),
        )

        // src/main/kotlin is compacted into one folder at depth 0, with api and ui at depth 1
        val folderNames = nodes.filterIsInstance<FolderTreeNode>().map { "${it.depth}:${it.name}:${it.noteCount}" }
        assertEquals(
            listOf(
                "0:src/main/kotlin:3",
                "1:api:1",
                "1:ui:2",
                "0:Floating:1",
            ),
            folderNames,
        )

        val fileNames = nodes.filterIsInstance<FileTreeNode>().map { "${it.depth}:${it.fileName}:${it.expanded}" }
        assertEquals(
            listOf(
                "2:Client.kt:true",
                "2:Card.kt:false",
                "0:README.md:true",
            ),
            fileNames,
        )

        // Card.kt is collapsed so its 2 notes are omitted; Client.kt (1) + README.md (1) + Floating (1) = 3 notes
        val noteIds = nodes.filterIsInstance<NoteTreeNode>().map { it.note.whisper.id }
        assertEquals(listOf("a1", "r1", "f1"), noteIds)
    }

    @Test
    fun `compact folder tree includes system searches group only when includeSystem is true`() {
        val floating = h("f1", at(0))
        val sys = s("s1", at(5), "Find Usages: `x`")

        val withoutSys = CompactFolderTree.build(listOf(floating, sys), emptyMap(), emptySet(), includeSystem = false)
        assertEquals(listOf("Floating"), withoutSys.filterIsInstance<FolderTreeNode>().map { it.name })

        val withSys = CompactFolderTree.build(listOf(floating, sys), emptyMap(), emptySet(), includeSystem = true)
        val folders = withSys.filterIsInstance<FolderTreeNode>()
        assertEquals(listOf("Floating", "System Searches"), folders.map { it.name })
        assertTrue(folders[1].isSystem)
        assertEquals(listOf("f1", "s1"), withSys.filterIsInstance<NoteTreeNode>().map { it.note.whisper.id })
    }
}
