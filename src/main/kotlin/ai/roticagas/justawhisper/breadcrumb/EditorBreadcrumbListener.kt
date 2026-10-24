package ai.roticagas.justawhisper.breadcrumb

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import java.time.Instant

class EditorBreadcrumbListener(private val project: Project) : CaretListener {
    override fun caretPositionChanged(event: CaretEvent) {
        val editor = event.editor
        if (editor.project !== project) return
        BreadcrumbLog.getInstance(project).pendingFind.onNavigation()
        val path = relativePathOf(project, editor) ?: return
        val line1 = editor.caretModel.currentCaret.logicalPosition.line + 1
        BreadcrumbLog.getInstance(project).record(Breadcrumb.CaretMoved(Instant.now(), path, line1))
    }

    class Files : FileEditorManagerListener {
        override fun selectionChanged(event: FileEditorManagerEvent) {
            val project = event.manager.project
            BreadcrumbLog.getInstance(project).pendingFind.onNavigation()
            val toFile = event.newFile ?: return
            val toPath = relativePathOf(project, toFile) ?: return

            val fromPath = event.oldFile?.let { relativePathOf(project, it) }
            val fromLine1 = (event.oldEditor as? TextEditor)?.editor
                ?.caretModel?.currentCaret?.logicalPosition?.line?.plus(1)

            BreadcrumbLog.getInstance(project).record(
                Breadcrumb.FileSwitched(Instant.now(), fromPath, fromLine1, toPath)
            )
        }
    }

    companion object {
        // D10's rule (see the plan): a non-code view (console, preview) is excluded; everything
        // else that resolves to a real project file counts, same as CaptureTargetResolver.
        private fun relativePathOf(project: Project, editor: Editor): String? {
            if (editor.editorKind == EditorKind.CONSOLE || editor.editorKind == EditorKind.PREVIEW) return null
            val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return null
            return relativePathOf(project, file)
        }

        private fun relativePathOf(project: Project, file: VirtualFile): String? {
            if (file is LightVirtualFile) return null
            val projectDir = project.guessProjectDir() ?: return null
            return VfsUtilCore.getRelativePath(file, projectDir, '/')
        }
    }
}
