package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.git.GitExclude
import ai.roticagas.justawhisper.storage.FormatGuideWriter
import ai.roticagas.justawhisper.storage.WhisperPaths
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import java.awt.datatransfer.StringSelection
import java.nio.file.Files
import java.nio.file.Path

/**
 * `JustAWhisper.CopyFormatForAi` (D27): puts a ready-to-paste instruction on the clipboard so the
 * user can hand it to any AI coding assistant, after making sure `.whisper/` exists, is excluded
 * from Git, and has a current `FORMAT.md`.
 */
class CopyFormatForAiAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val basePath = project.basePath ?: return
        val root = Path.of(basePath)
        val paths = WhisperPaths(root)

        ApplicationManager.getApplication().executeOnPooledThread {
            Files.createDirectories(paths.dir)
            runCatching { GitExclude.ensureExcluded(root) }
            FormatGuideWriter(paths).ensure()

            val instructions = "Leave your findings as Just A Whisper notes: append one JSON line per note to " +
                "${paths.jsonl}, following ${paths.dir.resolve("FORMAT.md")} exactly. " +
                "Use \"kind\":\"machine\" and set \"who\" to your agent name. Append only; never modify existing lines."

            ApplicationManager.getApplication().invokeLater {
                CopyPasteManager.getInstance().setContents(StringSelection(instructions))
                NotificationGroupManager.getInstance()
                    .getNotificationGroup("Just A Whisper")
                    .createNotification("Copied — paste it into your AI assistant", NotificationType.INFORMATION)
                    .notify(project)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
