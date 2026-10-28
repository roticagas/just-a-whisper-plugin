package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

class ReAnchorerTest : BasePlatformTestCase() {
    private val root: Path = Path.of("/proj")

    private fun newStore(): WhisperStore {
        val tmp = Files.createTempDirectory("re-anchorer-test")
        val paths = WhisperPaths(tmp)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
    }

    private fun pointWhisper(id: String, snapshot: String) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "note", timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(filePath = "A.kt", baseCommit = null, originalLine = 10, baseLine = null, lineContentSnapshot = snapshot),
    )

    private fun blockWhisper(
        id: String,
        endSnapshot: String,
        baseCommit: String? = null,
        baseLine: Int? = null,
        baseEndLine: Int? = null,
    ) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.BLOCK,
        what = "note", timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(
            filePath = "A.kt", baseCommit = baseCommit, originalLine = 11, baseLine = baseLine,
            lineContentSnapshot = "fun start() {", endLine = 13, baseEndLine = baseEndLine,
            endLineContentSnapshot = endSnapshot,
        ),
    )

    /** HEAD has the block at lines 10..12; the working copy has one uncommitted line above it (11..13). */
    private val blockHead = (1..9).joinToString("\n") { "line$it" } + "\nfun start() {\n    body()\n}\nafter\n"
    private val blockWorking = "uncommitted\n" + blockHead

    private fun reAnchorer(store: WhisperStore, source: FakeGitContentSource, workingText: String): ReAnchorer =
        ReAnchorer(root, store, source, ComparisonManagerLineDiffer, currentText = { workingText })

    fun testBaseLineNullAndMatchingHeadSnapshotGetsReAnchored() = runBlocking {
        val store = newStore()
        store.add(pointWhisper("w-1", "val y = 2"))
        val source = FakeGitContentSource(root)
        val content = (1..9).joinToString("\n") { "line$it" } + "\nval y = 2\n"
        source.setContent("newHead", "A.kt", content)

        reAnchorer(store, source, content)
            .onHeadChanged(root, "newHead", mapOf("w-1" to ResolvedAnchor(10, AnchorStatus.UNCHANGED)))

        val updated = store.whispers.value.single { it.id == "w-1" }
        assertEquals("newHead", updated.where?.baseCommit)
        assertEquals(10, updated.where?.baseLine)
    }

    fun testMismatchingSnapshotIsNotUpdated() = runBlocking {
        val store = newStore()
        store.add(pointWhisper("w-2", "val z = 3"))
        val source = FakeGitContentSource(root)
        val content = (1..9).joinToString("\n") { "line$it" } + "\nsomething else entirely\n"
        source.setContent("newHead", "A.kt", content)

        reAnchorer(store, source, content)
            .onHeadChanged(root, "newHead", mapOf("w-2" to ResolvedAnchor(10, AnchorStatus.UNCHANGED)))

        val untouched = store.whispers.value.single { it.id == "w-2" }
        assertNull(untouched.where?.baseCommit)
        assertNull(untouched.where?.baseLine)
    }

    fun testBlockWithNoBaseLinesGetsBothBoundariesPinnedTogether() = runBlocking {
        val store = newStore()
        store.add(blockWhisper("b-1", endSnapshot = "}"))
        val source = FakeGitContentSource(root)
        source.setContent("newHead", "A.kt", blockHead)

        reAnchorer(store, source, blockWorking)
            .onHeadChanged(root, "newHead", mapOf("b-1" to ResolvedAnchor(11, AnchorStatus.UNCHANGED, endLine = 13)))

        val updated = store.whispers.value.single { it.id == "b-1" }.where!!
        assertEquals("newHead", updated.baseCommit)
        assertEquals(10, updated.baseLine)
        assertEquals(12, updated.baseEndLine)
    }

    fun testBlockWhoseEndDoesNotMatchIsNotPinnedAtAll() = runBlocking {
        val store = newStore()
        store.add(blockWhisper("b-2", endSnapshot = "something else entirely"))
        val source = FakeGitContentSource(root)
        source.setContent("newHead", "A.kt", blockHead)

        reAnchorer(store, source, blockWorking)
            .onHeadChanged(root, "newHead", mapOf("b-2" to ResolvedAnchor(11, AnchorStatus.UNCHANGED, endLine = 13)))

        val untouched = store.whispers.value.single { it.id == "b-2" }.where!!
        assertNull(untouched.baseCommit)
        assertNull(untouched.baseLine)
        assertNull(untouched.baseEndLine)
    }

    fun testHalfPinnedBlockGetsBothBoundariesRePinned() = runBlocking {
        val store = newStore()
        // Start pinned against a readable base, end never pinned: must not be skipped.
        store.add(blockWhisper("b-3", endSnapshot = "}", baseCommit = "oldHead", baseLine = 10, baseEndLine = null))
        val source = FakeGitContentSource(root)
        source.setContent("oldHead", "A.kt", blockHead)
        source.setContent("newHead", "A.kt", blockHead)

        reAnchorer(store, source, blockWorking)
            .onHeadChanged(root, "newHead", mapOf("b-3" to ResolvedAnchor(11, AnchorStatus.UNCHANGED, endLine = 13)))

        val updated = store.whispers.value.single { it.id == "b-3" }.where!!
        assertEquals("newHead", updated.baseCommit)
        assertEquals(10, updated.baseLine)
        assertEquals(12, updated.baseEndLine)
    }

    fun testFullyPinnedBlockWithReadableBaseIsSkipped() = runBlocking {
        val store = newStore()
        store.add(blockWhisper("b-4", endSnapshot = "}", baseCommit = "oldHead", baseLine = 10, baseEndLine = 12))
        val source = FakeGitContentSource(root)
        source.setContent("oldHead", "A.kt", blockHead)
        source.setContent("newHead", "A.kt", blockHead)

        reAnchorer(store, source, blockWorking)
            .onHeadChanged(root, "newHead", mapOf("b-4" to ResolvedAnchor(11, AnchorStatus.UNCHANGED, endLine = 13)))

        val untouched = store.whispers.value.single { it.id == "b-4" }.where!!
        assertEquals("oldHead", untouched.baseCommit)
        assertEquals(10, untouched.baseLine)
        assertEquals(12, untouched.baseEndLine)
    }

    fun testPinnedPointWithReadableBaseIsSkipped() = runBlocking {
        val store = newStore()
        val content = (1..9).joinToString("\n") { "line$it" } + "\nval y = 2\n"
        val pinned = pointWhisper("w-3", "val y = 2").let { it.copy(where = it.where!!.copy(baseCommit = "oldHead", baseLine = 10)) }
        store.add(pinned)
        val source = FakeGitContentSource(root)
        source.setContent("oldHead", "A.kt", content)
        source.setContent("newHead", "A.kt", content)

        reAnchorer(store, source, content)
            .onHeadChanged(root, "newHead", mapOf("w-3" to ResolvedAnchor(10, AnchorStatus.UNCHANGED)))

        val untouched = store.whispers.value.single { it.id == "w-3" }.where!!
        assertEquals("oldHead", untouched.baseCommit)
        assertEquals(10, untouched.baseLine)
        assertNull(untouched.baseEndLine)
    }
}
