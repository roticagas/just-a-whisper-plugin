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

sealed interface LiveBlock {
    data class At(val startLine1: Int, val endLine1: Int) : LiveBlock
    object Gone : LiveBlock
}

@Service(Service.Level.PROJECT)
class LiveAnchorRegistry {
    private data class Tracked(val marker: RangeMarker, val wasBlank: Boolean)

    private val markers = ConcurrentHashMap<String, Tracked>()
    private val blockMarkers = ConcurrentHashMap<String, Tracked>()

    fun track(id: String, document: Document, line1: Int) {
        val lineIndex = line1 - 1
        if (lineIndex < 0 || lineIndex >= document.lineCount) return
        val start = document.getLineStartOffset(lineIndex)
        val end = document.getLineEndOffset(lineIndex)
        markers[id] = Tracked(document.createRangeMarker(start, end), wasBlank = start == end)
    }

    fun trackBlock(id: String, document: Document, startLine1: Int, endLine1: Int) {
        val startIndex = startLine1 - 1
        val endIndex = endLine1 - 1
        if (startIndex < 0 || endIndex >= document.lineCount || startIndex > endIndex) return
        val start = document.getLineStartOffset(startIndex)
        val end = document.getLineEndOffset(endIndex)
        blockMarkers[id] = Tracked(document.createRangeMarker(start, end), wasBlank = start == end)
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

    // Called from AnchorService's background refresh (Dispatchers.Default) as well as from the
    // EDT, so the RangeMarker/Document reads below must take the read lock themselves rather than
    // assuming the caller already holds it.
    fun currentBlock(id: String): LiveBlock? {
        val tracked = blockMarkers[id] ?: return null
        return ReadAction.compute<LiveBlock, Throwable> {
            val marker = tracked.marker
            if (!marker.isValid) return@compute LiveBlock.Gone
            val collapsed = marker.startOffset == marker.endOffset
            // A marker that started on a blank range is collapsed by nature, not because its
            // lines were deleted; only a marker that collapsed after tracking a non-blank range
            // signals deletion.
            if (collapsed && !tracked.wasBlank) return@compute LiveBlock.Gone
            val startLine0 = marker.document.getLineNumber(marker.startOffset)
            val endLine0 = marker.document.getLineNumber(marker.endOffset)
            LiveBlock.At(startLine0 + 1, endLine0 + 1)
        }
    }

    fun clear() {
        markers.clear()
        blockMarkers.clear()
    }

    fun forget(id: String) {
        markers.remove(id)
        blockMarkers.remove(id)
    }
}
