package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.capture.ui.WhisperPopup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction

/** Opens the Whisper popup explicitly floating — the discoverable alternative to typing in
 * `ComposerBar` for anyone who wants image attach or the 🎙 record button on a floating note. */
class NewFloatingWhisperAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        WhisperPopup.show(project, CaptureTarget(where = null, document = null, line1 = null), editor = null)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
