package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.ui.compose.TimelineScreen
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import org.jetbrains.jewel.bridge.addComposeTab
import org.jetbrains.jewel.bridge.theme.SwingBridgeTheme

class JustAWhisperToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        toolWindow.addComposeTab("Timeline") {
            SwingBridgeTheme {
                TimelineScreen(project.service<TimelineViewModel>())
            }
        }
    }
}
