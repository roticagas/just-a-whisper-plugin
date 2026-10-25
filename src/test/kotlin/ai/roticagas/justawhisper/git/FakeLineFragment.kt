package ai.roticagas.justawhisper.git

import com.intellij.diff.fragments.DiffFragment
import com.intellij.diff.fragments.LineFragment

/** A minimal [LineFragment] test double — only the 0-based line bounds [HunkTable.fromLineFragments] reads. */
class FakeLineFragment(
    override val startLine1: Int,
    override val endLine1: Int,
    override val startLine2: Int,
    override val endLine2: Int,
) : LineFragment {
    override val innerFragments: List<DiffFragment>? = emptyList()
    override val startOffset1 = 0
    override val endOffset1 = 0
    override val startOffset2 = 0
    override val endOffset2 = 0
}
