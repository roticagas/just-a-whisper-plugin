package ai.roticagas.justawhisper.ui

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import org.jetbrains.jewel.bridge.addComposeTab
import org.jetbrains.jewel.bridge.theme.SwingBridgeTheme
import org.jetbrains.jewel.ui.component.Text

class JustAWhisperToolWindowFactory : ToolWindowFactory, DumbAware {
    // Task 15 replaces this placeholder tab with TimelineScreen(project.service<TimelineViewModel>()).
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        toolWindow.addComposeTab("Timeline") {
            SwingBridgeTheme {
                Text("Just A Whisper")
            }
        }
    }
}
