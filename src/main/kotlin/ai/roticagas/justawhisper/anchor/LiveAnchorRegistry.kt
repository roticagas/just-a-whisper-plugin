package ai.roticagas.justawhisper.anchor

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.RangeMarker
import java.util.concurrent.ConcurrentHashMap

sealed interface LiveLine {
    data class At(val line1: Int) : LiveLine
    object Gone : LiveLine
}

@Service(Service.Level.PROJECT)
class LiveAnchorRegistry {
    private data class Tracked(val marker: RangeMarker, val wasBlank: Boolean)

    private val markers = ConcurrentHashMap<String, Tracked>()

    fun track(id: String, document: Document, line1: Int) {
        val lineIndex = line1 - 1
        if (lineIndex < 0 || lineIndex >= document.lineCount) return
        val start = document.getLineStartOffset(lineIndex)
        val end = document.getLineEndOffset(lineIndex)
        markers[id] = Tracked(document.createRangeMarker(start, end), wasBlank = start == end)
    }

    // Called from AnchorService's background refresh (Dispatchers.Default) as well as from the
    // EDT, so the RangeMarker/Document reads below must take the read lock themselves rather than
    // assuming the caller already holds it.
    fun currentLine(id: String): LiveLine? {
        val tracked = markers[id] ?: return null
        return ReadAction.compute<LiveLine, Throwable> {
            val marker = tracked.marker
            if (!marker.isValid) return@compute LiveLine.Gone
            val collapsed = marker.startOffset == marker.endOffset
            // A marker that started on a blank line is collapsed by nature, not because its line
            // was deleted; only a marker that collapsed after tracking a non-blank line signals
            // deletion.
            if (collapsed && !tracked.wasBlank) return@compute LiveLine.Gone
            val line0 = marker.document.getLineNumber(marker.startOffset)
            LiveLine.At(line0 + 1)
        }
    }

    fun clear() {
        markers.clear()
    }

    fun forget(id: String) {
        markers.remove(id)
    }
}
