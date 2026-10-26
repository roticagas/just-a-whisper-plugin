package ai.roticagas.justawhisper.capture

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NewFloatingWhisperActionTest : BasePlatformTestCase() {
    fun testActionIsRegistered() {
        val action = ActionManager.getInstance().getAction("JustAWhisper.FloatingWhisper")
        assertNotNull(action)
        assertTrue(action is NewFloatingWhisperAction)
    }
}
