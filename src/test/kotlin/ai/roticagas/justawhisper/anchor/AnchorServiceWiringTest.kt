package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.git.HunkCache
import ai.roticagas.justawhisper.git.HunkKey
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path

class AnchorServiceWiringTest : BasePlatformTestCase() {
    private val root: Path = Path.of("/proj")

    private fun newStore(): WhisperStore {
        val tmp = Files.createTempDirectory("anchor-service-wiring-test")
        val paths = WhisperPaths(tmp)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
    }

    private fun pointWhisper(id: String, filePath: String) = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "note", timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(filePath = filePath, originalLine = 1, lineContentSnapshot = "x"),
    )

    private class CountingResolver : AnchorResolver {
        val resolvedPaths = mutableListOf<String>()
        override suspend fun resolve(w: Whisper): ResolvedAnchor? {
            w.where?.filePath?.let { resolvedPaths.add(it) }
            return ResolvedAnchor(1, AnchorStatus.UNCHANGED)
        }
    }

    private fun service(store: WhisperStore, source: FakeGitContentSource): AnchorService {
        val cs = CoroutineScope(SupervisorJob())
        return AnchorService(project, cs, store, LiveAnchorRegistry(), source, HunkCache(source), ReAnchorer(store, source))
    }

    fun testDocumentChangeRefreshesOnlyMatchingWhispersAfterDebounce() = runBlocking {
        val store = newStore()
        store.add(pointWhisper("w-a", "A.kt"))
        store.add(pointWhisper("w-b", "B.kt"))
        val resolver = CountingResolver()
        val anchorService = service(store, FakeGitContentSource(root))
        anchorService.resolver = resolver
        // AnchorService's own init subscribes to store.whispers and replays its current value on
        // subscription; that replay-triggered refresh() races with this test setup on whichever
        // resolver happens to be assigned when it actually runs. Let it settle before measuring
        // the debounce under test, so it can't masquerade as the result of onDocumentPathChanged.
        delay(100)
        resolver.resolvedPaths.clear()

        anchorService.onDocumentPathChanged("A.kt")
        delay(200)
        assertFalse(resolver.resolvedPaths.contains("A.kt"))

        withTimeout(2000) { while (!resolver.resolvedPaths.contains("A.kt")) delay(20) }
        assertFalse(resolver.resolvedPaths.contains("B.kt"))
    }

    fun testRepositoryChangeCallsCacheOnHeadChangedAndClearsLiveOnce() = runBlocking {
        val store = newStore()
        val source = FakeGitContentSource(root)
        source.setContent("head1", "A.kt", "x\n")
        source.setDiff("base", "head1", "A.kt", "")
        source.setRenames("base", "head1", emptyMap())
        val liveRegistry = LiveAnchorRegistry()
        val cs = CoroutineScope(SupervisorJob())
        val hunkCache = HunkCache(source)
        val anchorService = AnchorService(project, cs, store, liveRegistry, source, hunkCache, ReAnchorer(store, source))

        // Prime a cache entry keyed to the OLD head.
        hunkCache.table(HunkKey(root, "base", "head1", "A.kt"))
        val diffCallsBeforeChange = source.diffCalls

        anchorService.onRepositoryChanged(root, "head2")
        delay(50)

        // The stale head1-keyed entry was evicted: re-fetching it recomputes (one more diff call).
        hunkCache.table(HunkKey(root, "base", "head1", "A.kt"))
        assertEquals(diffCallsBeforeChange + 1, source.diffCalls)

        // Calling again with the SAME head is a no-op: no further diff calls from re-priming.
        val diffCallsAfterFirstChange = source.diffCalls
        anchorService.onRepositoryChanged(root, "head2")
        delay(50)
        hunkCache.table(HunkKey(root, "base", "head1", "A.kt"))
        assertEquals(diffCallsAfterFirstChange, source.diffCalls)
    }

    fun testRepositoryChangeClearsLiveAnchorRegistry() = runBlocking {
        val store = newStore()
        val source = FakeGitContentSource(root)
        val liveRegistry = LiveAnchorRegistry()
        val cs = CoroutineScope(SupervisorJob())
        myFixture.configureByText("A.kt", "a\nb\nc\n")
        liveRegistry.track("w-1", myFixture.editor.document, 1)
        assertTrue(liveRegistry.currentLine("w-1") is LiveLine.At)
        val anchorService = AnchorService(project, cs, store, liveRegistry, source, HunkCache(source), ReAnchorer(store, source))

        anchorService.onRepositoryChanged(root, "head2")

        assertNull(liveRegistry.currentLine("w-1"))
    }
}
