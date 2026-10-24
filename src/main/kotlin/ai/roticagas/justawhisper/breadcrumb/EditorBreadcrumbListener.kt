package ai.roticagas.justawhisper.breadcrumb

import com.intellij.find.EditorSearchSession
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
    // Only used to skip a redundant onNavigation() call for a caret move that stays on the same
    // line; never used to decide whether to record a CaretMoved (BreadcrumbBuffer handles that).
    private var lastLine: Pair<String, Int>? = null

    override fun caretPositionChanged(event: CaretEvent) {
        val editor = event.editor
        if (editor.project !== project) return
        val path = relativePathOf(project, editor) ?: return
        val line1 = editor.caretModel.currentCaret.logicalPosition.line + 1

        val current = path to line1
        // D7/D10: finalize a pending find on an actual line change or file switch, not on every
        // caret event — in particular, never while an in-editor Find bar is open on this editor,
        // since typing a query there moves the caret/selection to each live match as you type and
        // would otherwise finalize the pending find with a half-typed query (see Phase 3 review).
        if (current != lastLine && EditorSearchSession.get(editor) == null) {
            BreadcrumbLog.getInstance(project).pendingFind.onNavigation()
        }
        lastLine = current

        BreadcrumbLog.getInstance(project).record(Breadcrumb.CaretMoved(Instant.now(), path, line1))
    }

    class Files : FileEditorManagerListener {
        override fun selectionChanged(event: FileEditorManagerEvent) {
            val project = event.manager.project
            val toFile = event.newFile ?: return
            val toPath = relativePathOf(project, toFile) ?: return

            BreadcrumbLog.getInstance(project).pendingFind.onNavigation()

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
