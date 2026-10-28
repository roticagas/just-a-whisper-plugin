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

    private fun blockWhisper(
        id: String = "w-1",
        filePath: String = "A.kt",
        baseCommit: String? = "base1",
        originalLine: Int = 45,
        baseLine: Int? = originalLine,
        snapshot: String = "val x = 1",
        endLine: Int = 47,
        baseEndLine: Int? = endLine,
        endSnapshot: String = "val y = 2",
    ) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.BLOCK,
        what = "note", timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(
            filePath = filePath, baseCommit = baseCommit, originalLine = originalLine,
            baseLine = baseLine, lineContentSnapshot = snapshot,
            endLine = endLine, baseEndLine = baseEndLine, endLineContentSnapshot = endSnapshot,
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

    // --- Phase 5 review fix-pass regression tests ---

    fun testProjectRootNestedInsideRepoUsesRepoRelativePath() = runBlocking {
        // Review I1: where.filePath is project-relative; a monorepo subfolder project means
        // projectRoot != repoRoot, and the repo-relative path git needs is different again.
        val repoRoot = Path.of("/monorepo")
        val projectRoot = Path.of("/monorepo/services/api")
        val source = FakeGitContentSource(repoRoot)
        source.setHead("head1")
        val text = content(50, mapOf(10 to "val x = 1"))
        source.setContent("base1", "services/api/Main.kt", text)
        source.setContent("head1", "services/api/Main.kt", text)
        source.setDiff("base1", "head1", "services/api/Main.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val nestedResolver = GitAwareAnchorResolver(
            projectRoot = projectRoot, git = source, cache = HunkCache(source), differ = ComparisonManagerLineDiffer,
            live = { null }, currentText = { text },
        )
        val w = whisper(filePath = "Main.kt", originalLine = 10, baseLine = 10, snapshot = "val x = 1")

        assertEquals(ResolvedAnchor(10, AnchorStatus.UNCHANGED), nestedResolver.resolve(w))
    }

    fun testWrongStoredBaseLineFallsBackToSnapshotInsteadOfTrustingIt() = runBlocking {
        // Review I3: an externally-written (or corrupted) baseLine that doesn't actually match
        // the base commit's content at that line must not be trusted blindly.
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        source.setContent("head1", "A.kt", baseText)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())
        val workingText = content(100, mapOf(50 to "val x = 1"))
        // baseLine=99 is wrong: base1's own line 99 is "line99", not the snapshot.
        val w = whisper(originalLine = 45, baseLine = 99, snapshot = "val x = 1")

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(w)
        assertEquals(ResolvedAnchor(50, AnchorStatus.SHIFTED), anchor)
    }

    fun testLiveGoneFallsThroughInsteadOfAlwaysDeleted() = runBlocking {
        // Review I4: a collapsed/invalid RangeMarker (e.g. delete-then-undo) must not pin the
        // result to DELETED forever when git/snapshot evidence says the line is still there.
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", text)
        source.setContent("head1", "A.kt", text)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val goneResolver = GitAwareAnchorResolver(
            projectRoot = root, git = source, cache = HunkCache(source), differ = ComparisonManagerLineDiffer,
            live = { LiveLine.Gone }, currentText = { text },
        )

        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED), goneResolver.resolve(whisper()))
    }

    fun testHunkMissFallsBackToWholeFileSearchBeforeDeleted() = runBlocking {
        // Review I4: a line cut from inside a changed hunk and pasted elsewhere in the same file
        // is not actually deleted — only a whole-file search (not just the hunk's own range) can
        // find it, and must be tried before giving up.
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(100, mapOf(45 to "replaced-line", 80 to "val x = 1"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -45 +45 @@\n-val x = 1\n+replaced-line\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(whisper())
        assertEquals(ResolvedAnchor(80, AnchorStatus.SHIFTED), anchor)
    }

    // --- BLOCK anchors: both boundaries resolved through the same pipeline as a POINT ---

    fun testBlockUnchangedWhenNothingChanged() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
        source.setContent("base1", "A.kt", text)
        source.setContent("head1", "A.kt", text)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to text)).resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED, endLine = 47), anchor)
    }

    fun testBlockShiftedAfterCommitInsertingThreeLinesAbove() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(103, mapOf(48 to "val x = 1", 50 to "val y = 2"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -1,0 +2,3 @@\n+x\n+y\n+z\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(48, AnchorStatus.SHIFTED, endLine = 50), anchor)
    }

    fun testBlockDeletedWhenBothLinesRemoved() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1", 46 to "val y = 2"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(98)
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -45,2 +44,0 @@\n-val x = 1\n-val y = 2\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(blockWhisper(originalLine = 45, endLine = 46))
        assertEquals(ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null), anchor)
    }

    fun testBlockDeletedWhenOnlyStartLineRemoved() = runBlocking {
        // The end boundary still maps cleanly (47 -> 46), but the start boundary is gone: one
        // missing boundary is enough to call the whole block DELETED.
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val baseText = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
        source.setContent("base1", "A.kt", baseText)
        val headText = content(99, mapOf(46 to "val y = 2"))
        source.setContent("head1", "A.kt", headText)
        source.setDiff("base1", "head1", "A.kt", "@@ -45,1 +44,0 @@\n-val x = 1\n")
        source.setRenames("base1", "head1", emptyMap())

        val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null), anchor)
    }

    fun testBlockDeletedWhenBoundariesResolveInverted() = runBlocking {
        // No repo, so each boundary goes through the snapshot fallback on its own: the start's
        // content is now only at line 60, the end's only at line 50 — start > end, which is not a
        // trustworthy range, so the block resolves to DELETED rather than "50..60" or "60-50".
        val source = FakeGitContentSource(root)
        source.repoFound = false
        val workingText = content(100, mapOf(50 to "val y = 2", 60 to "val x = 1"))

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null), anchor)
    }

    fun testBlockUncommittedEditsInsideTheBlockShiftOnlyTheEnd() = runBlocking {
        // HEAD == base; two lines inserted in the working copy between the block's boundaries,
        // so the start stays put and only the end moves (47 -> 49) via the HEAD->working diff.
        val source = FakeGitContentSource(root)
        source.setHead("base1")
        val baseText = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
        source.setContent("base1", "A.kt", baseText)
        source.setDiff("base1", "base1", "A.kt", "")
        source.setRenames("base1", "base1", emptyMap())
        val workingLines = baseText.trimEnd('\n').split("\n").toMutableList()
        workingLines.add(45, "inserted-b")
        workingLines.add(45, "inserted-a")
        val workingText = workingLines.joinToString("\n") + "\n"

        val anchor = resolver(source, mapOf("A.kt" to workingText)).resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(45, AnchorStatus.SHIFTED, endLine = 49), anchor)
    }

    fun testBlockLivePreemptsGitWhenTracked() = runBlocking {
        val source = FakeGitContentSource(root)
        val resolver = GitAwareAnchorResolver(
            projectRoot = root, git = source, cache = HunkCache(source), differ = ComparisonManagerLineDiffer,
            live = { null }, liveBlock = { LiveBlock.At(10, 12) }, currentText = { null },
        )
        val anchor = resolver.resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(10, AnchorStatus.SHIFTED, endLine = 12), anchor)
    }

    fun testBlockLiveGoneFallsThroughToGit() = runBlocking {
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
        source.setContent("base1", "A.kt", text)
        source.setContent("head1", "A.kt", text)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())

        val goneResolver = GitAwareAnchorResolver(
            projectRoot = root, git = source, cache = HunkCache(source), differ = ComparisonManagerLineDiffer,
            live = { null }, liveBlock = { LiveBlock.Gone }, currentText = { text },
        )
        val anchor = goneResolver.resolve(blockWhisper(originalLine = 45, endLine = 47))
        assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED, endLine = 47), anchor)
    }

    fun testBlockEndResolvesThroughStoredBaseEndLineNotEndLine() = runBlocking {
        // Captured on an uncommitted state (one extra line above the block, since reverted), so
        // the working-copy lines (45..47) differ from the base lines (44..46). The base has a
        // second "}" right at line 47: if the resolver ignored baseEndLine and fell back to
        // endLine, base line 47 would match the snapshot too and the end would wrongly land on 47.
        val source = FakeGitContentSource(root)
        source.setHead("head1")
        val text = content(100, mapOf(44 to "fun f() {", 46 to "}", 47 to "}"))
        source.setContent("base1", "A.kt", text)
        source.setContent("head1", "A.kt", text)
        source.setDiff("base1", "head1", "A.kt", "")
        source.setRenames("base1", "head1", emptyMap())
        val w = blockWhisper(
            originalLine = 45, baseLine = 44, snapshot = "fun f() {",
            endLine = 47, baseEndLine = 46, endSnapshot = "}",
        )

        val anchor = resolver(source, mapOf("A.kt" to text)).resolve(w)
        assertEquals(ResolvedAnchor(44, AnchorStatus.SHIFTED, endLine = 46), anchor)
    }
}
