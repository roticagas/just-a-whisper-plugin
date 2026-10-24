package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.capture.ui.WhisperPopup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.guessProjectDir
import git4idea.repo.GitRepositoryManager

class WhisperAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR)
        val resolver = CaptureTargetResolver(project.guessProjectDir()) { file ->
            GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(file)?.currentRevision
        }
        val target = resolver.resolve(editor)
        WhisperPopup.show(project, target, editor)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
