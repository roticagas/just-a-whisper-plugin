package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.ImageInputs
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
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
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel

object WhisperPopup {
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "bmp")

    fun show(project: Project, target: CaptureTarget, editor: Editor?) {
        val model = WhisperComposerModel()
        val textArea = JBTextArea(4, 30)
        val headerLabel = JLabel(headerFor(target))
        val imagesPanel = JPanel(FlowLayout(FlowLayout.LEFT))

        // Set and read only from the EDT (key listener, invokeLater callbacks): guards against a
        // second Enter firing another save while the first one's IO is still in flight.
        var saving = false

        fun refreshImages() {
            imagesPanel.removeAll()
            model.images.forEachIndexed { index, _ ->
                val chip = JPanel(FlowLayout(FlowLayout.LEFT, 2, 0))
                chip.add(JLabel("🖼"))
                val removeButton = JButton("×")
                removeButton.addActionListener {
                    model.removeImage(index)
                    refreshImages()
                }
                chip.add(removeButton)
                imagesPanel.add(chip)
            }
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
                    captureService.captureHuman(target, model.text, How.TYPED, model.images)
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

        val attachButton = JButton("📎")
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

        val headerRow = JPanel(BorderLayout())
        headerRow.add(headerLabel, BorderLayout.WEST)
        headerRow.add(attachButton, BorderLayout.EAST)

        val root = JPanel(BorderLayout())
        root.add(headerRow, BorderLayout.NORTH)
        root.add(JBScrollPane(textArea), BorderLayout.CENTER)
        root.add(imagesPanel, BorderLayout.SOUTH)

        textArea.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                when {
                    e.keyCode == KeyEvent.VK_ENTER && e.isShiftDown -> {
                        e.consume()
                        textArea.replaceSelection("\n")
                    }
                    e.keyCode == KeyEvent.VK_ENTER -> {
                        e.consume()
                        save()
                    }
                    e.keyCode == KeyEvent.VK_ESCAPE -> {
                        e.consume()
                        popup.cancel()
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
            .createPopup()

        if (editor != null) {
            popup.showInBestPositionFor(editor)
        } else {
            popup.showCenteredInCurrentWindow(project)
        }
    }

    private fun headerFor(target: CaptureTarget): String {
        val where = target.where
        return if (target.anchorType == AnchorType.POINT && where != null) {
            "📍 ${where.filePath.substringAfterLast('/')}:${where.originalLine}"
        } else {
            "☁ Floating"
        }
    }
}
