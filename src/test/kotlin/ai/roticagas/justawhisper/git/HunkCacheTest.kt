package ai.roticagas.justawhisper.git

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

class HunkCacheTest {
    private class CountingSource(var diffResult: String? = "@@ -1,0 +2,1 @@\n+a\n") : GitContentSource {
        val diffCalls = AtomicInteger(0)
        val renamesCalls = AtomicInteger(0)

        override fun repoRootFor(file: Path): Path? = null
        override fun head(repoRoot: Path): String? = null
        override fun fileAt(repoRoot: Path, rev: String, relPath: String): String? = null

        override fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String? {
            diffCalls.incrementAndGet()
            return diffResult
        }

        override fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? {
            renamesCalls.incrementAndGet()
            return emptyMap()
        }
    }

    private val root: Path = Path.of("/repo")

    @Test
    fun `ten lookups of the same key call diff once`() = runBlocking {
        val source = CountingSource()
        val cache = HunkCache(source)
        val key = HunkKey(root, "base", "head", "A.kt")

        repeat(10) { cache.table(key) }

        assertEquals(1, source.diffCalls.get())
    }

    @Test
    fun `different path computes again`() = runBlocking {
        val source = CountingSource()
        val cache = HunkCache(source)

        cache.table(HunkKey(root, "base", "head", "A.kt"))
        cache.table(HunkKey(root, "base", "head", "B.kt"))

        assertEquals(2, source.diffCalls.get())
    }

    @Test
    fun `onHeadChanged evicts stale current but keeps entries already keyed to new head`() = runBlocking {
        val source = CountingSource()
        val cache = HunkCache(source)
        val staleKey = HunkKey(root, "base", "old-head", "A.kt")
        val freshKey = HunkKey(root, "base", "new-head", "A.kt")

        cache.table(staleKey)
        cache.table(freshKey)
        assertEquals(2, source.diffCalls.get())

        cache.onHeadChanged(root, "new-head")

        cache.table(staleKey)
        cache.table(freshKey)
        assertEquals(3, source.diffCalls.get())
    }

    @Test
    fun `null diff cached as null until head changes`() = runBlocking {
        val source = CountingSource(diffResult = null)
        val cache = HunkCache(source)
        val key = HunkKey(root, "base", "head", "A.kt")

        assertNull(cache.table(key))
        assertNull(cache.table(key))
        assertEquals(1, source.diffCalls.get())

        cache.onHeadChanged(root, "head2")

        assertNull(cache.table(key))
        assertEquals(2, source.diffCalls.get())
    }
}
