package ai.roticagas.justawhisper

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class PluginLoadsTest : BasePlatformTestCase() {
    fun testPluginIsLoaded() {
        assertNotNull(PluginManagerCore.getPlugin(PluginId.getId("ai.roticagas.justawhisper")))
    }
}
