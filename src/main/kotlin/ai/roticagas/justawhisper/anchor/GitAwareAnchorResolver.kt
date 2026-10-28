package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.git.HunkCache
import ai.roticagas.justawhisper.git.HunkKey
import ai.roticagas.justawhisper.git.LineMapping
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.Where
import java.nio.file.Path

/**
 * Resolves a point whisper's current line through its git history (D13-equivalent for Phase 5):
 * live in-memory tracking first, then base→HEAD via the project's committed history, then
 * HEAD→working-copy via a live line diff — falling back to the snapshot-fuzzy match ([SnapshotMatcher])
 * whenever any of that information is unavailable. The first rule that applies wins.
 * A block whisper runs the same rules once per boundary line (start and end).
 */
class GitAwareAnchorResolver(
    private val projectRoot: Path,
    private val git: GitContentSource,
    private val cache: HunkCache,
    private val differ: LineDiffer,
    private val live: (String) -> LiveLine?,
    private val currentText: (Path) -> String?,
    private val liveBlock: (String) -> LiveBlock? = { null },
) : AnchorResolver {
    override suspend fun resolve(w: Whisper): ResolvedAnchor? {
        val where = w.where ?: return null
        return when (w.anchorType) {
            AnchorType.POINT -> {
                val line = resolveLine(where, where.originalLine, where.baseLine, where.lineContentSnapshot, live(w.id))
                    ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
                ResolvedAnchor(line, statusFor(line, where.originalLine))
            }
            AnchorType.BLOCK -> {
                // WhisperValidator guarantees both for a BLOCK; a malformed one is unresolvable,
                // exactly like a whisper with no `where` at all.
                val originalEnd = where.endLine ?: return null
                val endSnapshot = where.endLineContentSnapshot ?: return null
                val liveBlock = liveBlock(w.id)
                fun liveBoundary(line1: (LiveBlock.At) -> Int): LiveLine? = when (liveBlock) {
                    is LiveBlock.At -> LiveLine.At(line1(liveBlock))
                    LiveBlock.Gone -> LiveLine.Gone
                    null -> null
                }
                val start = resolveLine(where, where.originalLine, where.baseLine, where.lineContentSnapshot, liveBoundary { it.startLine1 })
                val end = resolveLine(where, originalEnd, where.baseEndLine, endSnapshot, liveBoundary { it.endLine1 })
                // Either boundary gone means the block as a whole no longer exists. The boundaries
                // resolve independently, so they can also come back inverted (e.g. the start's
                // snapshot found again below the end); that range is untrustworthy, and DELETED is
                // preferred over presenting it.
                if (start == null || end == null || start > end) {
                    return ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null)
                }
                val status = if (start == where.originalLine && end == originalEnd) AnchorStatus.UNCHANGED else AnchorStatus.SHIFTED
                ResolvedAnchor(start, status, endLine = end)
            }
            AnchorType.FLOATING -> null
        }
    }

    /**
     * Where one tracked line of [where]'s file — originally [originalLine], [storedBaseLine] in
     * the base commit, with content [snapshot] — is now; null means DELETED. A POINT has one such
     * line, a BLOCK two (its start and end boundaries), each resolved independently through the
     * same rules.
     */
    private suspend fun resolveLine(
        where: Where,
        originalLine: Int,
        storedBaseLine: Int?,
        snapshot: String,
        liveLine: LiveLine?,
    ): Int? {
        when (liveLine) {
            is LiveLine.At -> return liveLine.line1
            // A collapsed/invalid RangeMarker means its line was deleted at some point, but it
            // stays collapsed forever after — including across an undo that brings the line
            // straight back. Fall through to the git/snapshot rules instead of concluding
            // DELETED outright (Phase 5 review I4), so an undo-after-delete recovers on its own.
            LiveLine.Gone -> Unit
            null -> Unit
        }

        val file = projectRoot.resolve(where.filePath)

        fun snapshotFallback(): Int? {
            val text = currentText(file) ?: return null
            return SnapshotMatcher.find(text.lines(), snapshot, originalLine)
        }

        val repo = git.repoRootFor(file) ?: return snapshotFallback()
        // `where.filePath` is project-relative (CaptureTargetResolver resolves it against the
        // project dir); git itself only ever speaks repo-relative paths. The two only coincide
        // when the project root happens to be the repo root — a monorepo subfolder is the common
        // case where they don't (Phase 5 review I1).
        val rel = repoRelative(repo, file) ?: return snapshotFallback()
        val baseCommit = where.baseCommit ?: return snapshotFallback()
        val head = git.head(repo) ?: return snapshotFallback()

        // A stored `baseLine` is only ever as trustworthy as whoever wrote it — including an
        // external/AI writer with a plausible-looking but wrong (baseCommit, baseLine) pair
        // (Review Focus 3) — so it is verified against the base commit's own content exactly
        // like a freshly-derived one, not trusted blindly (Phase 5 review I3).
        val baseLines = git.fileAt(repo, baseCommit, rel)?.lines() ?: return snapshotFallback()
        fun matchesSnapshotAt(lines: List<String>, line1: Int): Boolean {
            val content = lines.getOrNull(line1 - 1) ?: return false
            return SnapshotMatcher.normalize(content) == SnapshotMatcher.normalize(snapshot)
        }
        val baseLine = storedBaseLine?.takeIf { matchesSnapshotAt(baseLines, it) }
            ?: originalLine.takeIf { matchesSnapshotAt(baseLines, it) }
            ?: return snapshotFallback()

        val renames = cache.renames(repo, baseCommit, head)
        val headPath = renames?.get(rel) ?: rel
        val table = cache.table(HunkKey(repo, baseCommit, head, rel)) ?: return snapshotFallback()

        val headLine = when (val mapping = table.map(baseLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> {
                val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
                locateInHunkOrWholeFile(headText.lines(), snapshot, zeroBased(mapping.newRange), baseLine)
                    ?: return null
            }
        }

        val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
        val workingFile = repo.resolve(headPath)
        val workingText = currentText(workingFile) ?: return null

        return when (val mapping = differ.table(headText, workingText).map(headLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk ->
                locateInHunkOrWholeFile(workingText.lines(), snapshot, zeroBased(mapping.newRange), headLine)
        }
    }

    private fun statusFor(line: Int, originalLine: Int): AnchorStatus =
        if (line == originalLine) AnchorStatus.UNCHANGED else AnchorStatus.SHIFTED

    private fun zeroBased(range1: IntRange): IntRange = (range1.first - 1)..(range1.last - 1)

    // A hunk-bounded miss (e.g. the line was cut from inside the hunk and pasted elsewhere, not
    // actually deleted) falls back to a whole-file search before concluding DELETED — the plan's
    // literal "finds nothing -> DELETED" is read as "finds nothing nearby", not "never looks
    // further" (Phase 5 review I4; Review Focus 3 asks that a line that still exists is never
    // reported Deleted). A blank snapshot is excluded: SnapshotMatcher.find treats it as "keep
    // the hint", which would just repeat the hunk's own range pointlessly.
    private fun locateInHunkOrWholeFile(lines: List<String>, snapshot: String, range0: IntRange, hintLine: Int): Int? =
        SnapshotMatcher.findInRange(lines, snapshot, range0)
            ?: snapshot.takeIf { it.isNotBlank() }?.let { SnapshotMatcher.find(lines, it, hintLine) }
}

/** `file`'s path relative to `repo` (`/`-separated), or null if `file` isn't actually under `repo`. */
internal fun repoRelative(repo: Path, file: Path): String? {
    val rel = try {
        repo.relativize(file)
    } catch (e: IllegalArgumentException) {
        return null
    }
    return rel.toString().replace('\\', '/')
}

object BaseLineComputer {
    /** The inverse mapping (current → base); null when [line1] falls inside a changed hunk. */
    fun compute(baseText: String, captureText: String, line1: Int, differ: LineDiffer): Int? =
        when (val mapping = differ.table(captureText, baseText).map(line1)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> null
        }
}
