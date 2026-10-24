package ai.roticagas.justawhisper.anchor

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
    private val markers = ConcurrentHashMap<String, RangeMarker>()

    fun track(id: String, document: Document, line1: Int) {
        val lineIndex = line1 - 1
        if (lineIndex < 0 || lineIndex >= document.lineCount) return
        val start = document.getLineStartOffset(lineIndex)
        val end = document.getLineEndOffset(lineIndex)
        markers[id] = document.createRangeMarker(start, end)
    }

    fun currentLine(id: String): LiveLine? {
        val marker = markers[id] ?: return null
        if (!marker.isValid) return LiveLine.Gone
        if (marker.startOffset == marker.endOffset) return LiveLine.Gone
        val line0 = marker.document.getLineNumber(marker.startOffset)
        return LiveLine.At(line0 + 1)
    }

    fun clear() {
        markers.clear()
    }

    fun forget(id: String) {
        markers.remove(id)
    }
}
