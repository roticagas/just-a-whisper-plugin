package ai.roticagas.justawhisper.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPolicyTest {
    @Test
    fun `https http and mailto are openable`() {
        assertTrue(LinkPolicy.isOpenable("https://x"))
        assertTrue(LinkPolicy.isOpenable("http://x"))
        assertTrue(LinkPolicy.isOpenable("mailto:a@b"))
    }

    @Test
    fun `other schemes and relative paths are not openable`() {
        assertFalse(LinkPolicy.isOpenable("file:///etc"))
        assertFalse(LinkPolicy.isOpenable("javascript:alert(1)"))
        assertFalse(LinkPolicy.isOpenable("idea://x"))
        assertFalse(LinkPolicy.isOpenable("relative/path"))
    }
}
