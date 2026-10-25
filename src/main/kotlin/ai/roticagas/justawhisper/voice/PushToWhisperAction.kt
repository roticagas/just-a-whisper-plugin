package ai.roticagas.justawhisper.voice

import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.CaptureTargetResolver
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.storage.WhisperStore
import ai.roticagas.justawhisper.text.MarkdownText
import ai.roticagas.justawhisper.ui.TimelineViewModel
import ai.roticagas.justawhisper.voice.stt.ModelCatalog
import ai.roticagas.justawhisper.voice.stt.ModelManager
import ai.roticagas.justawhisper.voice.stt.SttClient
import com.intellij.ide.IdeEventQueue
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindowManager
import git4idea.repo.GitRepositoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.event.FocusEvent
import java.awt.event.KeyEvent
import java.awt.event.WindowEvent
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `JustAWhisper.PushToWhisper` (D21): hold the shortcut to record, release to transcribe and save.
 * Audio lives only in memory (see [PcmBuffer], [AudioCapture]) — nothing is written to disk, and
 * the only network call is the one-time, consented model download ([ModelManager]).
 */
class PushToWhisperAction : DumbAwareAction() {
    private val actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val controller = PushToWhisperController(
        actionScope,
        { System.currentTimeMillis() },
        AudioCapture(),
        { samples -> sttClient.transcribe(samples, ModelCatalog.LANGUAGE, pendingPrompt) },
        { outcome, target -> handleResult(outcome, target) },
    )

    private val sttClient: SttClient get() = ApplicationManager.getApplication().service()
    private val modelManager = ModelManager(ModelCatalog.modelsDir(), ModelManager.httpDownloader())
    private val installInProgress = AtomicBoolean(false)

    @Volatile private var pendingPrompt: String = ""
    @Volatile private var activeProject: Project? = null
    @Volatile private var shortcutKeyCode: Int? = null
    private var activeDisposable: com.intellij.openapi.Disposable? = null

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        if (controller.state.value != PttState.IDLE) return // auto-repeat / already active

        if (modelManager.installed(ModelCatalog.DEFAULT) == null) {
            offerModelInstall(project)
            return
        }

        val editor = e.getData(CommonDataKeys.EDITOR)
        val resolver = CaptureTargetResolver(project.guessProjectDir()) { file ->
            GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(file)?.currentRevision
        }
        val target = resolver.resolve(editor)
        pendingPrompt = editor?.let {
            val caretLine0 = it.caretModel.currentCaret.logicalPosition.line
            PromptBuilder.prompt(PromptBuilder.identifiers(it.document.charsSequence, caretLine0))
        } ?: ""

        // D21's shortcut is user-remappable; detect release of whatever key actually triggered
        // this (and its modifiers), not a hard-coded VK_V (I4). Invocations with no backing
        // KeyEvent (Find Action, a menu click) fall back to V + the usual modifiers.
        shortcutKeyCode = (e.inputEvent as? KeyEvent)?.keyCode

        activeProject = project
        controller.press(target)
        if (controller.state.value == PttState.RECORDING) {
            installKeyDispatcher()
            notify(project, "🎙 Whispering… (Esc to cancel)", NotificationType.INFORMATION)
        }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    private fun offerModelInstall(project: Project) {
        if (!installInProgress.compareAndSet(false, true)) return // already downloading; don't start a second one
        val spec = ModelCatalog.DEFAULT
        val sizeMb = spec.sizeBytes / (1024 * 1024)
        val yes = Messages.showYesNoDialog(
            project,
            "Push to Whisper needs a ${sizeMb}MB speech model from Hugging Face (ggerganov/whisper.cpp). " +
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
                        onSuccess = { notify(project, "Speech model ready — hold the shortcut to try it.", NotificationType.INFORMATION) },
                        onFailure = { e -> notify(project, "Speech model download failed: ${e.message}", NotificationType.ERROR) },
                    )
                }
            }

            override fun onFinished() {
                installInProgress.set(false)
            }
        }.queue()
    }

    private fun installKeyDispatcher() {
        val disposable = Disposer.newDisposable("PushToWhisperAction")
        val dispatcher = IdeEventQueue.EventDispatcher { event: AWTEvent ->
            when {
                event is KeyEvent && event.id == KeyEvent.KEY_RELEASED && isShortcutKey(event.keyCode) -> {
                    controller.release()
                    false
                }
                event is KeyEvent && event.id == KeyEvent.KEY_PRESSED && event.keyCode == KeyEvent.VK_ESCAPE -> {
                    controller.cancel()
                    true
                }
                event is WindowEvent && event.id == WindowEvent.WINDOW_DEACTIVATED -> {
                    controller.deactivate()
                    false
                }
                event is FocusEvent && event.id == FocusEvent.FOCUS_LOST -> {
                    controller.deactivate()
                    false
                }
                else -> false
            }
        }
        IdeEventQueue.getInstance().addDispatcher(dispatcher, disposable)
        activeDisposable = disposable
    }

    private fun isShortcutKey(keyCode: Int): Boolean = keyCode == (shortcutKeyCode ?: KeyEvent.VK_V) ||
        keyCode == KeyEvent.VK_CONTROL || keyCode == KeyEvent.VK_ALT ||
        keyCode == KeyEvent.VK_SHIFT || keyCode == KeyEvent.VK_META

    private fun handleResult(outcome: PttOutcome, target: CaptureTarget) {
        activeDisposable?.let { Disposer.dispose(it) }
        activeDisposable = null
        val project = activeProject ?: return
        activeProject = null

        when (outcome) {
            is PttOutcome.Text -> saveAndNotify(project, target, outcome.text)
            is PttOutcome.Empty -> notify(project, "Didn't catch that", NotificationType.INFORMATION)
            is PttOutcome.TooShort, is PttOutcome.Cancelled -> Unit // silent, per D21
            is PttOutcome.Failed -> notify(project, outcome.message, NotificationType.ERROR)
        }
    }

    private fun saveAndNotify(project: Project, target: CaptureTarget, text: String) {
        actionScope.launch {
            val captureService = project.service<WhisperCaptureService>()
            val whisper = try {
                captureService.captureHuman(target, text, How.VOICE)
            } catch (e: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    notify(project, e.message ?: "Could not save whisper", NotificationType.ERROR)
                }
                return@launch
            }
            val preview = MarkdownText.toPlain(whisper.what).take(60)
            ApplicationManager.getApplication().invokeLater {
                val notification = NotificationGroupManager.getInstance()
                    .getNotificationGroup("Just A Whisper")
                    .createNotification("🍃 Whispered: $preview", NotificationType.INFORMATION)
                notification.addAction(
                    NotificationAction.createSimple("Edit") {
                        ToolWindowManager.getInstance(project).getToolWindow("Just A Whisper")?.show {
                            project.service<TimelineViewModel>().reveal(whisper.id)
                        }
                    },
                )
                notification.addAction(
                    NotificationAction.createSimple("Undo") {
                        actionScope.launch { WhisperStore.getInstance(project).delete(whisper.id) }
                    },
                )
                notification.notify(project)
            }
        }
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
