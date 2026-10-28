package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.storage.WhisperStore
import java.nio.file.Path

/**
 * After a HEAD change, whispers that were only ever anchored by the (fuzzy, slower) snapshot
 * fallback get a chance to pick up a real `baseCommit`/`baseLine` once the new HEAD's content at
 * their resolved line matches their snapshot — closing the gap for whispers captured before any
 * commit existed, or whose old base became unreadable (gc, shallow fetch).
 *
 * A BLOCK whisper has two tracked boundaries, so it is pinned all-or-nothing: `baseLine` and
 * `baseEndLine` are written together, and only when both boundaries verify against the working
 * copy and map onto the new HEAD. A half-pinned block (start pinned, end not) would otherwise be
 * skipped by every later HEAD change and leave its end permanently on the snapshot fallback.
 */
class ReAnchorer(
    private val projectRoot: Path,
    private val store: WhisperStore,
    private val git: GitContentSource,
    private val differ: LineDiffer,
    private val currentText: (Path) -> String?,
) {
    suspend fun onHeadChanged(repoRoot: Path, newHead: String, resolved: Map<String, ResolvedAnchor>) {
        val whispersById = store.whispers.value.associateBy { it.id }

        for ((id, anchor) in resolved) {
            val whisper = whispersById[id] ?: continue
            val where = whisper.where ?: continue
            val line = anchor.line ?: continue

            // `where.filePath` is project-relative; git (and `resolved`'s repoRoot/newHead) only
            // ever speaks repo-relative paths (Phase 5 review I1) — translate once, up front.
            val file = projectRoot.resolve(where.filePath)
            // `resolved` may span every whisper in the project (Task 20 passes the output of a
            // full refresh()); in a multi-repo project that includes whispers from OTHER repos,
            // which this repoRoot/newHead pair says nothing about.
            if (git.repoRootFor(file) != repoRoot) continue
            val rel = repoRelative(repoRoot, file) ?: continue

            val baseUnreadable = where.baseCommit?.let { git.fileAt(repoRoot, it, rel) == null } ?: true
            val isBlock = whisper.anchorType == AnchorType.BLOCK
            val pinned = if (isBlock) where.baseLine != null && where.baseEndLine != null else where.baseLine != null
            if (pinned && !baseUnreadable) continue

            // `line` is GitAwareAnchorResolver's already-resolved WORKING-COPY line, so the
            // snapshot must be checked against the working copy, not against HEAD content
            // indexed by that same number — those only coincide when there are no uncommitted
            // edits above `line` (Phase 5 review I9: a duplicate line in HEAD at that same index
            // could otherwise match by coincidence and persist a wrong baseLine).
            val workingText = currentText(file) ?: continue
            val workingLines = workingText.lines()
            if (!matchesSnapshot(workingLines, line, where.lineContentSnapshot)) continue

            // A BLOCK's end boundary is verified the same way, against its own snapshot at the
            // resolver's working-copy end line; if either boundary can't be verified the block
            // waits for the next HEAD change rather than being half-pinned.
            val endLine = if (isBlock) {
                val end = anchor.endLine ?: continue
                val endSnapshot = where.endLineContentSnapshot ?: continue
                if (!matchesSnapshot(workingLines, end, endSnapshot)) continue
                end
            } else {
                null
            }

            val headText = git.fileAt(repoRoot, newHead, rel) ?: continue
            val headLine = BaseLineComputer.compute(headText, workingText, line, differ) ?: continue

            if (endLine == null) {
                store.update(id) { w -> w.copy(where = w.where?.copy(baseCommit = newHead, baseLine = headLine)) }
            } else {
                val headEndLine = BaseLineComputer.compute(headText, workingText, endLine, differ) ?: continue
                store.update(id) { w ->
                    w.copy(where = w.where?.copy(baseCommit = newHead, baseLine = headLine, baseEndLine = headEndLine))
                }
            }
        }
    }

    private fun matchesSnapshot(lines: List<String>, line1: Int, snapshot: String): Boolean {
        val content = lines.getOrNull(line1 - 1) ?: return false
        return SnapshotMatcher.normalize(content) == SnapshotMatcher.normalize(snapshot)
    }
}
