package ai.roticagas.justawhisper.voice

import ai.roticagas.justawhisper.voice.stt.ModelCatalog
import ai.roticagas.justawhisper.voice.stt.ModelManager
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Consent + download flow for the whisper.cpp model, shared by every voice-capture entry point
 * (the global push-to-talk shortcut, the Whisper popup's record button). [readyMessage] is the
 * only thing that differs between callers. [installInProgress] is a single guard shared by every
 * caller — a per-caller guard would let two entry points race each other's download into the
 * same `<file>.part` path (checksum mismatch, one deleting the file the other is still writing).
 */
object ModelInstallPrompt {
    private val installInProgress = AtomicBoolean(false)

    fun offer(project: Project, modelManager: ModelManager, readyMessage: String) {
        if (!installInProgress.compareAndSet(false, true)) return // already downloading; don't start a second one
        val spec = ModelCatalog.DEFAULT
        val sizeMb = spec.sizeBytes / (1024 * 1024)
        val yes = Messages.showYesNoDialog(
            project,
            "Voice dictation needs a ${sizeMb}MB speech model from Hugging Face (ggerganov/whisper.cpp). " +
                "Audio never leaves this computer. Download it now?",
            "Download Speech Model",
            Messages.getQuestionIcon(),
        )
        if (yes != Messages.YES) {
            installInProgress.set(false) // declined; the next press asks again
            return
        }
        object : Task.Backgroundable(project, "Downloading speech model", true) {
            override fun run(indicator: ProgressIndicator) {
                indicator.isIndeterminate = false
                val result = modelManager.install(spec) { bytes ->
                    indicator.checkCanceled()
                    indicator.fraction = bytes.toDouble() / spec.sizeBytes
                }
                ApplicationManager.getApplication().invokeLater {
                    result.fold(
                        onSuccess = { notify(project, readyMessage, NotificationType.INFORMATION) },
                        onFailure = { e -> notify(project, "Speech model download failed: ${e.message}", NotificationType.ERROR) },
                    )
                }
            }

            override fun onFinished() {
                installInProgress.set(false)
            }
        }.queue()
    }

    private fun notify(project: Project, text: String, type: NotificationType) {
        ApplicationManager.getApplication().invokeLater {
            NotificationGroupManager.getInstance()
                .getNotificationGroup("Just A Whisper")
                .createNotification(text, type)
                .notify(project)
        }
    }
}
