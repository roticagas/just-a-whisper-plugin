package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.HunkTable
import com.intellij.diff.comparison.ComparisonManager
import com.intellij.diff.comparison.ComparisonPolicy
import com.intellij.openapi.progress.DumbProgressIndicator

fun interface LineDiffer {
    fun table(oldText: String, newText: String): HunkTable
}

object ComparisonManagerLineDiffer : LineDiffer {
    override fun table(oldText: String, newText: String): HunkTable {
        val fragments = ComparisonManager.getInstance().compareLines(
            normalizeCrlf(oldText),
            normalizeCrlf(newText),
            ComparisonPolicy.DEFAULT,
            DumbProgressIndicator.INSTANCE,
        )
        return HunkTable.fromLineFragments(fragments)
    }

    private fun normalizeCrlf(s: String): String = s.replace("\r\n", "\n")
}
