package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.text.MarkdownText

sealed interface TimelineRow {
    val key: String
}

data class NoteRow(val whisper: Whisper, val anchor: ResolvedAnchor?) : TimelineRow {
    override val key: String get() = whisper.id
}

data class SystemGroupRow(override val key: String, val whispers: List<Whisper>, val expanded: Boolean) :
    TimelineRow {
    val summary: String
        get() {
            val count = whispers.size
            val noun = if (count == 1) "search" else "searches"
            val whats = whispers.take(2).joinToString(", ") { MarkdownText.toPlain(it.what) }
            val ellipsis = if (count > 2) "…" else ""
            return "🔍 $count $noun · $whats$ellipsis"
        }
}

object TimelineRows {
    fun build(whispers: List<Whisper>, anchors: Map<String, ResolvedAnchor>, expanded: Set<String>): List<TimelineRow> {
        val sorted = whispers.sortedBy { it.instant }
        val rows = mutableListOf<TimelineRow>()
        var run: MutableList<Whisper>? = null

        fun flushRun() {
            val r = run ?: return
            val key = r.first().id
            rows.add(SystemGroupRow(key, r.toList(), key in expanded))
            run = null
        }

        for (w in sorted) {
            if (w.kind == WhisperKind.SYSTEM) {
                (run ?: mutableListOf<Whisper>().also { run = it }).add(w)
            } else {
                flushRun()
                rows.add(NoteRow(w, anchors[w.id]))
            }
        }
        flushRun()

        return rows
    }
}
