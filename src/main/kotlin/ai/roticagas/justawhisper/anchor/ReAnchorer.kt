package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.storage.WhisperStore
import java.nio.file.Path

/**
 * After a HEAD change, whispers that were only ever anchored by the (fuzzy, slower) snapshot
 * fallback get a chance to pick up a real `baseCommit`/`baseLine` once the new HEAD's content at
 * their resolved line matches their snapshot — closing the gap for whispers captured before any
 * commit existed, or whose old base became unreadable (gc, shallow fetch).
 */
class ReAnchorer(private val store: WhisperStore, private val git: GitContentSource) {
    suspend fun onHeadChanged(repoRoot: Path, newHead: String, resolved: Map<String, ResolvedAnchor>) {
        val whispersById = store.whispers.value.associateBy { it.id }

        for ((id, anchor) in resolved) {
            val whisper = whispersById[id] ?: continue
            val where = whisper.where ?: continue
            val line = anchor.line ?: continue
            // `resolved` may span every whisper in the project (Task 20 passes the output of a
            // full refresh()); in a multi-repo project that includes whispers from OTHER repos,
            // which this repoRoot/newHead pair says nothing about.
            if (git.repoRootFor(repoRoot.resolve(where.filePath)) != repoRoot) continue

            val baseUnreadable = where.baseCommit?.let { git.fileAt(repoRoot, it, where.filePath) == null } ?: true
            if (where.baseLine != null && !baseUnreadable) continue

            val headContent = git.fileAt(repoRoot, newHead, where.filePath) ?: continue
            val headLineContent = headContent.lines().getOrNull(line - 1) ?: continue
            if (SnapshotMatcher.normalize(headLineContent) != SnapshotMatcher.normalize(where.lineContentSnapshot)) {
                continue
            }

            store.update(id) { w -> w.copy(where = w.where?.copy(baseCommit = newHead, baseLine = line)) }
        }
    }
}
