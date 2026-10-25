package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.git.HunkCache
import ai.roticagas.justawhisper.git.HunkKey
import ai.roticagas.justawhisper.git.LineMapping
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Whisper
import java.nio.file.Path

/**
 * Resolves a point whisper's current line through its git history (D13-equivalent for Phase 5):
 * live in-memory tracking first, then base→HEAD via the project's committed history, then
 * HEAD→working-copy via a live line diff — falling back to the snapshot-fuzzy match ([SnapshotMatcher])
 * whenever any of that information is unavailable. The first rule that applies wins.
 */
class GitAwareAnchorResolver(
    private val projectRoot: Path,
    private val git: GitContentSource,
    private val cache: HunkCache,
    private val differ: LineDiffer,
    private val live: (String) -> LiveLine?,
    private val currentText: (Path) -> String?,
) : AnchorResolver {
    override suspend fun resolve(w: Whisper): ResolvedAnchor? {
        if (w.anchorType != AnchorType.POINT) return null
        val where = w.where ?: return null

        when (val liveLine = live(w.id)) {
            is LiveLine.At -> return ResolvedAnchor(liveLine.line1, statusFor(liveLine.line1, where.originalLine))
            // A collapsed/invalid RangeMarker means its line was deleted at some point, but it
            // stays collapsed forever after — including across an undo that brings the line
            // straight back. Fall through to the git/snapshot rules instead of concluding
            // DELETED outright (Phase 5 review I4), so an undo-after-delete recovers on its own.
            LiveLine.Gone -> Unit
            null -> Unit
        }

        val file = projectRoot.resolve(where.filePath)

        fun snapshotFallback(): ResolvedAnchor {
            val text = currentText(file) ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            val found = SnapshotMatcher.find(text.lines(), where.lineContentSnapshot, where.originalLine)
                ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            return ResolvedAnchor(found, statusFor(found, where.originalLine))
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
            return SnapshotMatcher.normalize(content) == SnapshotMatcher.normalize(where.lineContentSnapshot)
        }
        val baseLine = where.baseLine?.takeIf { matchesSnapshotAt(baseLines, it) }
            ?: where.originalLine.takeIf { matchesSnapshotAt(baseLines, it) }
            ?: return snapshotFallback()

        val renames = cache.renames(repo, baseCommit, head)
        val headPath = renames?.get(rel) ?: rel
        val table = cache.table(HunkKey(repo, baseCommit, head, rel)) ?: return snapshotFallback()

        val headLine = when (val mapping = table.map(baseLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> {
                val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
                locateInHunkOrWholeFile(headText.lines(), where.lineContentSnapshot, zeroBased(mapping.newRange), baseLine)
                    ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            }
        }

        val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
        val workingFile = repo.resolve(headPath)
        val workingText = currentText(workingFile) ?: return ResolvedAnchor(null, AnchorStatus.DELETED)

        val finalLine = when (val mapping = differ.table(headText, workingText).map(headLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> {
                locateInHunkOrWholeFile(workingText.lines(), where.lineContentSnapshot, zeroBased(mapping.newRange), headLine)
                    ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            }
        }

        return ResolvedAnchor(finalLine, statusFor(finalLine, where.originalLine))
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
