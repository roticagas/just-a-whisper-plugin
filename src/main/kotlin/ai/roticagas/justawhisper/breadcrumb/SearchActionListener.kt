package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import com.intellij.find.FindManager
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.ex.AnActionListener
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiNamedElement
import java.time.Instant

class SearchActionListener : AnActionListener {
    override fun beforeActionPerformed(action: AnAction, event: AnActionEvent) {
        val actionId = ActionManager.getInstance().getId(action) ?: return
        val project = event.project ?: return
        val editor = event.getData(CommonDataKeys.EDITOR)
        val path = editor?.let { relativePathOf(project, it) }
        val line1 = editor?.caretModel?.currentCaret?.logicalPosition?.line?.plus(1)
        val log = BreadcrumbLog.getInstance(project)

        when (actionId) {
            "FindUsages", "ShowUsages" -> {
                val symbol = symbolFor(event, editor) ?: return
                log.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_USAGES, symbol, path, line1))
            }
            "Find" -> {
                log.pendingFind.begin(How.FIND_TEXT, path, line1) {
                    FindManager.getInstance(project).findInFileModel?.stringToFind
                }
            }
            "FindInPath" -> {
                log.pendingFind.begin(How.FIND_TEXT, path, line1) {
                    FindManager.getInstance(project).findInProjectModel?.stringToFind
                }
            }
        }
    }

    private fun symbolFor(event: AnActionEvent, editor: Editor?): String? {
        val element = event.getData(CommonDataKeys.PSI_ELEMENT)
        if (element is PsiNamedElement) {
            element.name?.let { return it }
        }
        if (editor != null) {
            val selection = editor.selectionModel.selectedText
            if (!selection.isNullOrBlank()) return selection
            val offset = editor.caretModel.offset
            SymbolAtCaret.identifierAt(editor.document.immutableCharSequence, offset)?.let { return it }
        }
        return null
    }

    private fun relativePathOf(project: com.intellij.openapi.project.Project, editor: Editor): String? {
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return null
        val projectDir = project.guessProjectDir() ?: return null
        return VfsUtilCore.getRelativePath(file, projectDir, '/')
    }
}
