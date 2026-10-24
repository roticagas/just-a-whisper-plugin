package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Whisper
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import java.nio.file.Files
import java.nio.file.Path

class SnapshotAnchorResolver(private val project: Project) : AnchorResolver {
    override suspend fun resolve(w: Whisper): ResolvedAnchor? {
        if (w.anchorType != AnchorType.POINT) return null
        val where = w.where ?: return null

        val liveLine = project.service<LiveAnchorRegistry>().currentLine(w.id)
        if (liveLine is LiveLine.At) {
            return ResolvedAnchor(liveLine.line1, statusFor(liveLine.line1, where.originalLine))
        }

        val basePath = project.basePath ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
        val filePath = Path.of(basePath).resolve(where.filePath)
        val lines = readLines(filePath) ?: return ResolvedAnchor(null, AnchorStatus.DELETED)

        val found = SnapshotMatcher.find(lines, where.lineContentSnapshot, where.originalLine)
            ?: return ResolvedAnchor(null, AnchorStatus.DELETED)
        return ResolvedAnchor(found, statusFor(found, where.originalLine))
    }

    private fun readLines(filePath: Path): List<String>? {
        val virtualFile = LocalFileSystem.getInstance().findFileByNioFile(filePath)
        val document: Document? = virtualFile?.let { FileDocumentManager.getInstance().getDocument(it) }
        if (document != null) {
            return (0 until document.lineCount).map { line ->
                document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
            }
        }
        if (!Files.exists(filePath)) return null
        return Files.readAllLines(filePath)
    }

    private fun statusFor(line: Int, originalLine: Int): AnchorStatus =
        if (line == originalLine) AnchorStatus.UNCHANGED else AnchorStatus.SHIFTED
}
