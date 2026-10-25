package ai.roticagas.justawhisper.ui

import com.intellij.openapi.wm.ToolWindowEP
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class ToolWindowRegistrationTest : BasePlatformTestCase() {
    fun testToolWindowRegistered() {
        assertTrue(ToolWindowEP.EP_NAME.extensionList.any { it.id == "Just A Whisper" && it.anchor == "right" })
    }
}
