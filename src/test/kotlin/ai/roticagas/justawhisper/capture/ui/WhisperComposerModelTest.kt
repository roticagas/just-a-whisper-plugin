package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.capture.ImageFormat
import ai.roticagas.justawhisper.capture.PendingImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

class WhisperComposerModelTest {
    private fun image() = PendingImage(BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), ImageFormat.PNG)

    @Test
    fun `canSave false for blank, true after text`() {
        val model = WhisperComposerModel()
        assertFalse(model.canSave)
        model.text = "hello"
        assertTrue(model.canSave)
    }

    @Test
    fun `sixth image rejected`() {
        val model = WhisperComposerModel()
        repeat(5) { assertTrue(model.addImage(image())) }
        assertFalse(model.addImage(image()))
        assertEquals(5, model.images.size)
    }
}
