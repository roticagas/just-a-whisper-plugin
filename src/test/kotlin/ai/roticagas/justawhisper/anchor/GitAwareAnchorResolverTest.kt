package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.HunkCache
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.Where
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

class GitAwareAnchorResolverTest : BasePlatformTestCase() {
    private val root: Path = Path.of("/proj")

    private fun content(total: Int, overrides: Map<Int, String> = emptyMap()): String =
        (1..total).joinToString("\n") { overrides[it] ?: "line$it" } + "\n"

    private fun whisper(
        id: String = "w-1",
        filePath: String = "A.kt",
        baseCommit: String? = "base1",
        originalLine: Int = 45,
        baseLine: Int? = 45,
        snapshot: String = "val x = 1",
    ) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "note", timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(
            filePath = filePath, baseCommit = baseCommit, originalLine = originalLine,
            baseLine = baseLine, lineContentSnapshot = snapshot,
        ),
    )

    private fun resolver(source: FakeGitContentSource, currentText: Map<String, String?>): GitAwareAnchorResolver =
        GitAwareAnchorResolver(
            projectRoot = root,
            git = source,
            cache = HunkCache(source),
            differ = ComparisonManagerLineDiffer,
            live = { null },
            currentText = { file -> currentText[root.relativize(file).toString()] },
        )

    fun testUnchangedWhenNothingChanged() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", text)
        source.setContent("head1", "A.kt", text)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to text)).resolve(whisper())
        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED), anchor)
    }

    fun testShiftedAfterCommitInsertingThreeLinesAbove() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(103, mapOf(48 to "val x = 1"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -1,0 +2,3 @@\n+x\n+y\n+z\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(whisper())
        assertEquals(ResolvedAnchor(48, AnchorStatus.SHIFTED), anchor)
    }

    fun testDeletedWhenCommitRemovesTheLine() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(99)
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -45,1 +44,0 @@\n-val x = 1\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(whisper())
        assertEquals(ResolvedAnchor(null, AnchorStatus.DELETED), anchor)
    }

    fun testUncommittedEditsOnTopOfHeadAreApplied() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("base1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        source.setDiff("base1", "base1", "A.kt", "")
        source.setRenames("base1", "base1", emptyMap())
        // Same content as baseText, but with 2 genuinely new lines inserted right before the
        // original line 45 — so "val x = 1" is now at line 47.
        val workingLines = baseText.trimEnd('\n').split("\n").toMutableList()
        workingLines.add(44, "inserted-b")
        workingLines.add(44, "inserted-a")
        val workingText = workingLines.joinToString("\n") + "\n"

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(whisper())
        assertEquals(ResolvedAnchor(47, AnchorStatus.SHIFTED), anchor)
    }

    fun testEditedInPlaceLineInsideHunkRelocatesBySnapshotWithinHunkRange() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        // old lines 44-46 (3 lines) replaced by new lines 44-47 (4 lines); "val x = 1" is the 3rd
        // of the 4 new lines, i.e. new line 46 — not a straight 1:1 shift inside the hunk.
        val headText = content(101, mapOf(44 to "before-edited", 45 to "extra-context", 46 to "val x = 1", 47 to "after-edited"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -44,3 +44,4 @@\n-before\n-val x = 1\n-after\n+before-edited\n+extra-context\n+val x = 1\n+after-edited\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(whisper())
        assertEquals(ResolvedAnchor(46, AnchorStatus.SHIFTED), anchor)
    }

    fun testDuplicateSnapshotLinesResolvedByBaseLineNotNearestMatch() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(20 to "}"))
        source.setContent("base1", "A.kt", baseText)
        // "}" also appears at head lines 10 and 30 — far outside the hunk's own range — to prove
        // those occurrences are never considered.
        val headText = content(101, mapOf(10 to "}", 19 to "extra", 20 to "}", 31 to "}"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -20 +19,2 @@\n-}\n+extra\n+}\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText))
            .resolve(whisper(originalLine = 20, baseLine = 20, snapshot = "}"))
        assertEquals(20, anchor?.line)
    }

    fun testBaseCommitUnreachableFallsBackToSnapshot() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        source.setDiff("base1", "head1", "A.kt", null)
        source.setRenames("base1", "head1", null)
        val workingText = content(100, mapOf(50 to "val x = 1"))

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(whisper())
        assertEquals(ResolvedAnchor(50, AnchorStatus.SHIFTED), anchor)
    }

    fun testRenameFollowedResolvesInsideTheNewPath() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(10 to "val x = 1"))
        source.setContent("base1", "a/Old.kt", text)
        source.setContent("head1", "a/New.kt", text)
        source.setDiff("base1", "head1", "a/New.kt", "")
        source.setRenames("base1", "head1", mapOf("a/Old.kt" to "a/New.kt"))

        val anchor = resolver(source, mapOf("a/New.kt" to text))
            .resolve(whisper(filePath = "a/Old.kt", originalLine = 10, baseLine = 10, snapshot = "val x = 1"))
        assertEquals(ResolvedAnchor(10, AnchorStatus.UNCHANGED), anchor)
    }

    fun testCrlfBaseVsLfDocumentStillUnchanged() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        val headTextCrlf = baseText.replace("\n", "\r\n")
        source.setContent("head1", "A.kt", headTextCrlf)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to baseText)).resolve(whisper())
        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED), anchor)
    }

    fun testReIndentedLineInWorkingCopyIsShiftedOrUnchangedNeverDeleted() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("base1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        source.setDiff("base1", "base1", "A.kt", "")
        source.setRenames("base1", "base1", emptyMap())
        val workingText = content(100, mapOf(45 to "    val x = 1"))

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(whisper())
        assertEquals(AnchorStatus.UNCHANGED, anchor?.status)
        assertEquals(45, anchor?.line)
    }

    fun testNoGitRepoUsesSnapshot() = runBlocking {
        val source = FakeGitContentSource(root)
        source.repoFound = false
        val workingText = content(100, mapOf(45 to "val x = 1"))

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(whisper())
        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED), anchor)
    }

    fun testBaseLineComputerMapsThroughUncommittedInsertionAndNullsWorkingCopyOnlyLine() {
        val baseText = content(10)
        val captureText = (1..5).joinToString("\n") { "line$it" } + "\nnew-a\nnew-b\n" +
            (6..10).joinToString("\n") { "line$it" } + "\n"

        val mappedBefore = BaseLineComputer.compute(baseText, captureText, 3, ComparisonManagerLineDiffer)
        assertEquals(3, mappedBefore)

        val onlyInCapture = BaseLineComputer.compute(baseText, captureText, 6, ComparisonManagerLineDiffer)
        assertNull(onlyInCapture)

        val mappedAfter = BaseLineComputer.compute(baseText, captureText, 8, ComparisonManagerLineDiffer)
        assertEquals(6, mappedAfter)
    }
}
