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

data class CaptureTarget(val where: Where?, val document: Document?, val line1: Int?) {
    val anchorType: AnchorType get() = if (where != null) AnchorType.POINT else AnchorType.FLOATING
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

        val line0 = editor.caretModel.currentCaret.logicalPosition.line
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
