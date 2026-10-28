package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Where
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile

data class CaptureTarget(
    val where: Where?,
    val document: Document?,
    val line1: Int?,
    val endLine1: Int? = null,
) {
    val anchorType: AnchorType
        get() = when {
            where == null -> AnchorType.FLOATING
            endLine1 != null -> AnchorType.BLOCK
            else -> AnchorType.POINT
        }
}

class CaptureTargetResolver(
    private val projectDir: VirtualFile?,
    private val headOf: (VirtualFile) -> String? = { null },
) {
    fun resolve(editor: Editor?): CaptureTarget = ReadAction.compute<CaptureTarget, Throwable> {
        val floating = CaptureTarget(where = null, document = null, line1 = null)

        // D10 excludes non-code views (consoles, previews) by editor kind. A fixture-created
        // editor in tests is EditorKind.UNTYPED, same as most editors predating the MAIN_EDITOR
        // classification; it is treated as a main editor here, not excluded alongside those two.
        if (editor == null || editor.editorKind == EditorKind.CONSOLE || editor.editorKind == EditorKind.PREVIEW) {
            return@compute floating
        }
        val document = editor.document
        val file = FileDocumentManager.getInstance().getFile(document)
        if (file == null || file is LightVirtualFile || projectDir == null) return@compute floating
        val filePath = VfsUtilCore.getRelativePath(file, projectDir, '/') ?: return@compute floating

        var line0 = editor.caretModel.currentCaret.logicalPosition.line
        if (editor.selectionModel.hasSelection()) {
            val selectionStart = editor.selectionModel.selectionStart
            val selectionEnd = editor.selectionModel.selectionEnd
            val startLine0 = document.getLineNumber(selectionStart)
            var endLine0 = document.getLineNumber(selectionEnd)
            // A whole-line selection (gutter click, Shift+Down from column 0, dragging to the start
            // of the next line) ends at column 0 of the line AFTER the last selected one; that
            // line isn't actually part of the selection.
            if (selectionEnd > selectionStart && endLine0 > startLine0 && selectionEnd == document.getLineStartOffset(endLine0)) {
                endLine0--
            }
            if (endLine0 > startLine0) {
                val startLine1 = startLine0 + 1
                val endLine1 = endLine0 + 1
                val startRange = TextRange(document.getLineStartOffset(startLine0), document.getLineEndOffset(startLine0))
                val endRange = TextRange(document.getLineStartOffset(endLine0), document.getLineEndOffset(endLine0))
                val blockWhere = Where(
                    filePath = filePath,
                    baseCommit = headOf(file),
                    originalLine = startLine1,
                    lineContentSnapshot = document.getText(startRange),
                    endLine = endLine1,
                    endLineContentSnapshot = document.getText(endRange),
                )
                return@compute CaptureTarget(where = blockWhere, document = document, line1 = startLine1, endLine1 = endLine1)
            }
            // A single-line selection is a POINT on the selected line — not on the caret's line,
            // which after a whole-line selection sits at the start of the following line.
            line0 = startLine0
        }

        val line1 = line0 + 1
        val lineRange = TextRange(document.getLineStartOffset(line0), document.getLineEndOffset(line0))
        val snapshot = document.getText(lineRange)

        val where = Where(
            filePath = filePath,
            baseCommit = headOf(file),
            originalLine = line1,
            lineContentSnapshot = snapshot,
        )
        CaptureTarget(where = where, document = document, line1 = line1)
    }
}
