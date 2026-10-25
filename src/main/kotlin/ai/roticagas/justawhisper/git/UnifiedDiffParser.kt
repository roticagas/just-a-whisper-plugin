package ai.roticagas.justawhisper.git

object UnifiedDiffParser {
    private val HUNK_HEADER = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@""")

    fun parse(diffOutput: String): HunkTable {
        val hunks = diffOutput.lineSequence()
            .mapNotNull { line -> HUNK_HEADER.find(line) }
            .map { m ->
                val (oldStart, oldCount, newStart, newCount) = m.destructured
                Hunk(
                    oldStart = oldStart.toInt(),
                    oldCount = oldCount.ifEmpty { "1" }.toInt(),
                    newStart = newStart.toInt(),
                    newCount = newCount.ifEmpty { "1" }.toInt(),
                )
            }
            .toList()
        return HunkTable(hunks)
    }
}
