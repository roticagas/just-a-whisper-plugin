package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.ui.compose.TimelineScreen
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import org.jetbrains.jewel.bridge.JewelComposePanel
import org.jetbrains.jewel.bridge.theme.SwingBridgeTheme

class JustAWhisperToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun init(toolWindow: ToolWindow) {
        val actionManager = ActionManager.getInstance()
        val titleActions = listOfNotNull(
            actionManager.getAction("JustAWhisper.FloatingWhisper"),
            actionManager.getAction("JustAWhisper.CopyFormatForAi"),
        )
        toolWindow.setTitleActions(titleActions)
    }

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = JewelComposePanel(focusOnClickInside = true) {
            SwingBridgeTheme {
                TimelineScreen(project.service<TimelineViewModel>())
            }
        }
        val content = ContentFactory.getInstance().createContent(panel, "Timeline", false)
        toolWindow.contentManager.addContent(content)
    }
}
