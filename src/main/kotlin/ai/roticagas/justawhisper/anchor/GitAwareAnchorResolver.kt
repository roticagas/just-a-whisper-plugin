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
            LiveLine.Gone -> return ResolvedAnchor(null, AnchorStatus.DELETED)
            null -> Unit
        }

        val rel = where.filePath
        val file = projectRoot.resolve(rel)

        fun snapshotFallback(): ResolvedAnchor {
            val text = currentText(file) ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            val found = SnapshotMatcher.find(text.lines(), where.lineContentSnapshot, where.originalLine)
                ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            return ResolvedAnchor(found, statusFor(found, where.originalLine))
        }

        val repo = git.repoRootFor(file) ?: return snapshotFallback()
        val baseCommit = where.baseCommit ?: return snapshotFallback()
        val head = git.head(repo) ?: return snapshotFallback()

        val baseLine = where.baseLine ?: run {
            val baseLineContent = git.fileAt(repo, baseCommit, rel)?.lines()?.getOrNull(where.originalLine - 1)
            if (baseLineContent != null &&
                SnapshotMatcher.normalize(baseLineContent) == SnapshotMatcher.normalize(where.lineContentSnapshot)
            ) {
                where.originalLine
            } else {
                return snapshotFallback()
            }
        }

        val renames = cache.renames(repo, baseCommit, head)
        val headPath = renames?.get(rel) ?: rel
        val table = cache.table(HunkKey(repo, baseCommit, head, rel)) ?: return snapshotFallback()

        val headLine = when (val mapping = table.map(baseLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> {
                val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
                SnapshotMatcher.findInRange(headText.lines(), where.lineContentSnapshot, zeroBased(mapping.newRange))
                    ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            }
        }

        val headText = git.fileAt(repo, head, headPath) ?: return snapshotFallback()
        val workingFile = projectRoot.resolve(headPath)
        val workingText = currentText(workingFile) ?: return ResolvedAnchor(null, AnchorStatus.DELETED)

        val finalLine = when (val mapping = differ.table(headText, workingText).map(headLine)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> {
                SnapshotMatcher.findInRange(workingText.lines(), where.lineContentSnapshot, zeroBased(mapping.newRange))
                    ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
            }
        }

        return ResolvedAnchor(finalLine, statusFor(finalLine, where.originalLine))
    }

    private fun statusFor(line: Int, originalLine: Int): AnchorStatus =
        if (line == originalLine) AnchorStatus.UNCHANGED else AnchorStatus.SHIFTED

    private fun zeroBased(range1: IntRange): IntRange = (range1.first - 1)..(range1.last - 1)
}

object BaseLineComputer {
    /** The inverse mapping (current → base); null when [line1] falls inside a changed hunk. */
    fun compute(baseText: String, captureText: String, line1: Int, differ: LineDiffer): Int? =
        when (val mapping = differ.table(captureText, baseText).map(line1)) {
            is LineMapping.Mapped -> mapping.line1
            is LineMapping.InChangedHunk -> null
        }
}
