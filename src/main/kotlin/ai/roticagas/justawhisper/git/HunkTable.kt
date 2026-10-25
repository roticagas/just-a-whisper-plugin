package ai.roticagas.justawhisper.git

import com.intellij.diff.fragments.LineFragment

/** A unified-diff hunk header, 1-based, in git's own `@@ -oldStart,oldCount +newStart,newCount @@` numbering. */
data class Hunk(val oldStart: Int, val oldCount: Int, val newStart: Int, val newCount: Int)

sealed interface LineMapping {
    data class Mapped(val line1: Int) : LineMapping
    data class InChangedHunk(val newRange: IntRange) : LineMapping
}

class HunkTable(private val hunks: List<Hunk>) {
    fun map(line1: Int): LineMapping {
        var delta = 0
        for (h in hunks) {
            if (h.oldCount == 0) {
                if (line1 <= h.oldStart) return LineMapping.Mapped(line1 + delta)
                delta += h.newCount
                continue
            }
            if (line1 < h.oldStart) return LineMapping.Mapped(line1 + delta)
            if (line1 < h.oldStart + h.oldCount) {
                return LineMapping.InChangedHunk(h.newStart until h.newStart + h.newCount)
            }
            delta += h.newCount - h.oldCount
        }
        return LineMapping.Mapped(line1 + delta)
    }

    companion object {
        val IDENTITY: HunkTable = HunkTable(emptyList())

        fun fromLineFragments(fragments: List<LineFragment>): HunkTable = HunkTable(
            fragments.map { f ->
                val oldStart = if (f.endLine1 == f.startLine1) f.startLine1 else f.startLine1 + 1
                val oldCount = f.endLine1 - f.startLine1
                val newStart = if (f.endLine2 == f.startLine2) f.startLine2 else f.startLine2 + 1
                val newCount = f.endLine2 - f.startLine2
                Hunk(oldStart, oldCount, newStart, newCount)
            }
        )
    }
}
