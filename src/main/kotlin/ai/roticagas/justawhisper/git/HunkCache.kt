package ai.roticagas.justawhisper.git

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.nio.file.Path

data class HunkKey(val repoRoot: Path, val base: String, val current: String, val relPath: String)

private data class RenamesKey(val repoRoot: Path, val base: String, val current: String)

/**
 * An LRU of [Deferred] values, so concurrent requests for one key share a single computation
 * instead of each starting their own `git` process. Map mutation is guarded by a plain JVM lock
 * (fast, never suspends); only [Deferred.await] — outside the lock — can actually wait.
 */
private class LruDeferredCache<K : Any, V>(private val maxEntries: Int, private val scope: CoroutineScope) {
    private val lock = Any()
    private val entries = object : LinkedHashMap<K, Deferred<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Deferred<V>>) = size > maxEntries
    }

    suspend fun get(key: K, compute: suspend () -> V): V {
        val deferred = synchronized(lock) { entries.getOrPut(key) { scope.async { compute() } } }
        return deferred.await()
    }

    fun evictIf(predicate: (K) -> Boolean) {
        val removed = synchronized(lock) {
            val match = entries.filterKeys(predicate)
            entries.keys.removeAll(match.keys)
            match.values
        }
        removed.forEach { it.cancel() }
    }
}

class HunkCache(private val source: GitContentSource, private val maxEntries: Int = 512) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tables = LruDeferredCache<HunkKey, HunkTable?>(maxEntries, scope)
    private val renamesCache = LruDeferredCache<RenamesKey, Map<String, String>?>(maxEntries, scope)

    suspend fun table(key: HunkKey): HunkTable? = tables.get(key) {
        val renamedTo = renames(key.repoRoot, key.base, key.current)?.get(key.relPath)
        source.diff(key.repoRoot, key.base, key.current, key.relPath, renamedTo)?.let(UnifiedDiffParser::parse)
    }

    suspend fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? =
        renamesCache.get(RenamesKey(repoRoot, base, current)) { source.renames(repoRoot, base, current) }

    fun onHeadChanged(repoRoot: Path, newHead: String) {
        tables.evictIf { it.repoRoot == repoRoot && it.current != newHead }
        renamesCache.evictIf { it.repoRoot == repoRoot && it.current != newHead }
    }
}
