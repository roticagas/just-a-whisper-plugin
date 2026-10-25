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
}
