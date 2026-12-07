package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.ImageInputs
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.voice.AudioCapture
import ai.roticagas.justawhisper.voice.ModelInstallPrompt
import ai.roticagas.justawhisper.voice.PromptBuilder
import ai.roticagas.justawhisper.voice.PttOutcome
import ai.roticagas.justawhisper.voice.PttState
import ai.roticagas.justawhisper.voice.PushToWhisperController
import ai.roticagas.justawhisper.voice.stt.ModelCatalog
import ai.roticagas.justawhisper.voice.stt.ModelManager
import ai.roticagas.justawhisper.voice.stt.SttClient
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.JBPopupListener
import com.intellij.openapi.ui.popup.LightweightWindowEvent
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.FlowLayout
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JPanel

object WhisperPopup {
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "bmp")

    fun show(project: Project, target: CaptureTarget, editor: Editor?) {
        val model = WhisperComposerModel()
        val textArea = JBTextArea(4, 36).apply {
            lineWrap = true
            wrapStyleWord = true
            border = JBUI.Borders.empty(6, 8)
            emptyText.text = "Write a whisper… (Markdown supported)"
        }
        val headerLabel = JBLabel(headerFor(target)).apply {
            font = JBUI.Fonts.label().asBold()
        }
        val imagesPanel = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            isVisible = false
        }

        // Set and read only from the EDT (key listener, invokeLater callbacks): guards against a
        // second Enter firing another save while the first one's IO is still in flight.
        var saving = false

        // Whether any dictated text was inserted this session — decides How.VOICE vs How.TYPED on save.
        var usedVoice = false

        fun refreshImages() {
            imagesPanel.removeAll()
            model.images.forEachIndexed { index, _ ->
                val chip = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0)).apply {
                    isOpaque = false
                    border = JBUI.Borders.compound(
                        JBUI.Borders.customLine(JBColor.border(), 1),
                        JBUI.Borders.empty(2, 6),
                    )
                }
                chip.add(JBLabel("Image ${index + 1}").apply {
                    font = JBUI.Fonts.smallFont()
                })
                val removeButton = JButton("×").apply {
                    isContentAreaFilled = false
                    isBorderPainted = false
                    isFocusPainted = false
                    margin = JBUI.insets(0, 2)
                    cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                    toolTipText = "Remove image"
                }
                removeButton.addActionListener {
                    model.removeImage(index)
                    refreshImages()
                }
                chip.add(removeButton)
                imagesPanel.add(chip)
            }
            imagesPanel.isVisible = model.images.isNotEmpty()
            imagesPanel.revalidate()
            imagesPanel.repaint()
        }

        lateinit var popup: JBPopup

        fun save() {
            if (saving) return
            model.text = textArea.text
            if (!model.canSave) return
            saving = true
            textArea.isEditable = false
            val captureService = project.service<WhisperCaptureService>()
            val cs = CoroutineScope(SupervisorJob())
            cs.launch {
                try {
                    captureService.captureHuman(target, model.text, howFor(usedVoice), model.images)
                    ApplicationManager.getApplication().invokeLater { popup.cancel() }
                } catch (e: Exception) {
                    ApplicationManager.getApplication().invokeLater {
                        saving = false
                        textArea.isEditable = true
                        NotificationGroupManager.getInstance()
                            .getNotificationGroup("Just A Whisper")
                            .createNotification(e.message ?: "Could not save whisper", NotificationType.ERROR)
                            .notify(project)
                    }
                }
            }
        }

        // Record-button voice capture: its own PushToWhisperController instance, scoped to this
        // popup's lifetime. It uses the identifier prompt — without it, whisper.cpp forced into
        // Thai tends to transliterate English code identifiers into Thai script instead of
        // keeping them in Latin.
        val modelManager = ModelManager(ModelCatalog.modelsDir(), ModelManager.httpDownloader())
        val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val prompt = editor?.let {
            val ids = if (target.endLine1 != null) {
                PromptBuilder.identifiersInRange(it.document.charsSequence, target.line1!! - 1, target.endLine1 - 1)
            } else {
                val caretLine0 = it.caretModel.currentCaret.logicalPosition.line
                PromptBuilder.identifiers(it.document.charsSequence, caretLine0)
            }
            PromptBuilder.prompt(ids)
        } ?: ""

        // Called off-EDT by the controller — every Swing mutation below must go through invokeLater.
        fun handleVoiceOutcome(outcome: PttOutcome) {
            when (outcome) {
                is PttOutcome.Text -> ApplicationManager.getApplication().invokeLater {
                    if (saving) return@invokeLater // popup is already closing; drop a late result
                    usedVoice = true
                    textArea.text = if (textArea.text.isBlank()) outcome.text else "${textArea.text} ${outcome.text}"
                    textArea.requestFocusInWindow()
                }
                is PttOutcome.Empty -> ApplicationManager.getApplication().invokeLater {
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("Just A Whisper")
                        .createNotification("Didn't catch that", NotificationType.INFORMATION)
                        .notify(project)
                }
                is PttOutcome.TooShort, is PttOutcome.Cancelled -> Unit // silent: a too-short or cancelled press shows nothing
                is PttOutcome.Failed -> ApplicationManager.getApplication().invokeLater {
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("Just A Whisper")
                        .createNotification(outcome.message, NotificationType.ERROR)
                        .notify(project)
                }
            }
        }

        val controller = PushToWhisperController(
            voiceScope,
            { System.currentTimeMillis() },
            AudioCapture(),
            { samples -> ApplicationManager.getApplication().service<SttClient>().transcribe(samples, ModelCatalog.LANGUAGE, prompt) },
            { outcome, _ -> handleVoiceOutcome(outcome) },
        )

        val micButton = createToolbarButton("🎙", "Dictate with voice")
        micButton.addActionListener {
            when (controller.state.value) {
                PttState.IDLE -> {
                    if (modelManager.installed(ModelCatalog.DEFAULT) == null) {
                        ModelInstallPrompt.offer(project, modelManager, "Speech model ready — click 🎙 to try it.")
                    } else {
                        controller.press(target)
                    }
                }
                PttState.RECORDING -> controller.release()
                PttState.TRANSCRIBING -> Unit // ignore clicks while transcribing
            }
        }
        voiceScope.launch {
            controller.state.collect { state ->
                ApplicationManager.getApplication().invokeLater {
                    micButton.text = when (state) {
                        PttState.IDLE -> "🎙"
                        PttState.RECORDING -> "⏹"
                        PttState.TRANSCRIBING -> "⏳"
                    }
                    micButton.toolTipText = when (state) {
                        PttState.IDLE -> "Dictate with voice"
                        PttState.RECORDING -> "Stop recording"
                        PttState.TRANSCRIBING -> "Transcribing…"
                    }
                    micButton.isEnabled = state != PttState.TRANSCRIBING
                }
            }
        }

        val attachButton = createToolbarButton("📎", "Attach image")
        attachButton.addActionListener {
            val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor()
                .withFileFilter { it.extension?.lowercase() in IMAGE_EXTENSIONS }
            FileChooser.chooseFiles(descriptor, project, null) { files ->
                val chosen = files.firstOrNull() ?: return@chooseFiles
                ImageInputs.fromFile(chosen.toNioPath()).onSuccess { pending ->
                    if (model.addImage(pending)) refreshImages()
                }
            }
        }

        val buttonsPanel = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0)).apply {
            isOpaque = false
            add(micButton)
            add(attachButton)
        }

        val headerRow = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(headerLabel, BorderLayout.WEST)
            add(buttonsPanel, BorderLayout.EAST)
        }

        val scrollPane = JBScrollPane(textArea).apply {
            border = JBUI.Borders.customLine(JBColor.border(), 1)
        }

        val hintLabel = JBLabel("Enter to save · Shift+Enter newline · Esc cancel").apply {
            font = JBUI.Fonts.smallFont()
            foreground = JBColor.GRAY
        }
        val saveButton = JButton("Save").apply {
            isFocusPainted = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener { if (shouldSaveOnEnter(controller.state.value)) save() }
        }
        val footerRow = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(hintLabel, BorderLayout.WEST)
            add(saveButton, BorderLayout.EAST)
        }

        val southPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(imagesPanel)
            add(footerRow)
        }

        val root = JPanel(BorderLayout(0, 8)).apply {
            border = JBUI.Borders.empty(10, 12)
            add(headerRow, BorderLayout.NORTH)
            add(scrollPane, BorderLayout.CENTER)
            add(southPanel, BorderLayout.SOUTH)
        }

        textArea.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                when {
                    e.keyCode == KeyEvent.VK_ENTER && e.isShiftDown -> {
                        e.consume()
                        textArea.replaceSelection("\n")
                    }
                    e.keyCode == KeyEvent.VK_ENTER -> {
                        e.consume()
                        if (shouldSaveOnEnter(controller.state.value)) save()
                    }
                    e.keyCode == KeyEvent.VK_ESCAPE -> {
                        e.consume()
                        when (escActionFor(controller.state.value)) {
                            EscAction.CANCEL_RECORDING -> controller.cancel()
                            EscAction.CLOSE_POPUP -> popup.cancel()
                        }
                    }
                    e.keyCode == KeyEvent.VK_V && (e.isControlDown || e.isMetaDown) -> {
                        val pending = ImageInputs.fromClipboard()
                        if (pending != null) {
                            e.consume()
                            if (model.addImage(pending)) refreshImages()
                        }
                        // else fall through to the text area's own paste handling.
                    }
                }
            }
        })

        popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(root, textArea)
            .setRequestFocus(true)
            .setFocusable(true)
            .setCancelOnClickOutside(false)
            // The file chooser triggered by the 📎 button takes window focus; the popup must
            // outlive that deactivation instead of closing (and discarding the typed text) under it.
            .setCancelOnWindowDeactivation(false)
            // Disables AbstractPopup's own default close-on-Escape, which otherwise intercepts
            // Escape before the KeyListener below ever sees it. With this off, our own
            // VK_ESCAPE branch (via escActionFor) is Escape's only path to closing this popup.
            .setCancelKeyEnabled(false)
            .createPopup()

        // However the popup closes, release the mic and stop the state collector — it would
        // otherwise run (and, if mid-recording, keep the microphone open) forever.
        popup.addListener(object : JBPopupListener {
            override fun onClosed(event: LightweightWindowEvent) {
                controller.cancel()
                voiceScope.cancel()
            }
        })

        if (editor != null) {
            popup.showInBestPositionFor(editor)
        } else {
            popup.showCenteredInCurrentWindow(project)
        }
    }

    private fun createToolbarButton(text: String, tooltip: String): JButton = JButton(text).apply {
        isFocusPainted = false
        isContentAreaFilled = false
        border = JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border(), 1),
            JBUI.Borders.empty(2, 6),
        )
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        toolTipText = tooltip
    }

    /** The popup header: a BLOCK target's range (`file:start-end`), a POINT target's single line
     * (`file:line`), or `☁ Floating` when the target has no anchored location at all. */
    internal fun headerFor(target: CaptureTarget): String {
        val where = target.where ?: return "☁ Floating"
        val fileName = where.filePath.substringAfterLast('/')
        return if (target.endLine1 != null) {
            "📍 $fileName:${where.originalLine}-${target.endLine1}"
        } else {
            "📍 $fileName:${where.originalLine}"
        }
    }
}
