package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.voice.PttState
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperPopupKeyRoutingTest {
    @Test
    fun `save on Enter allowed only when voice is idle`() {
        assertEquals(true, shouldSaveOnEnter(PttState.IDLE))
        assertEquals(false, shouldSaveOnEnter(PttState.RECORDING))
        assertEquals(false, shouldSaveOnEnter(PttState.TRANSCRIBING))
    }

    @Test
    fun `escape cancels recording first, only closes the popup when idle`() {
        assertEquals(EscAction.CLOSE_POPUP, escActionFor(PttState.IDLE))
        assertEquals(EscAction.CANCEL_RECORDING, escActionFor(PttState.RECORDING))
        assertEquals(EscAction.CANCEL_RECORDING, escActionFor(PttState.TRANSCRIBING))
    }

    @Test
    fun `how is Voice once any dictated text was inserted, Typed otherwise`() {
        assertEquals(How.TYPED, howFor(usedVoice = false))
        assertEquals(How.VOICE, howFor(usedVoice = true))
    }

    @Test
    fun `header shows a range for a BLOCK target, a single line for POINT, Floating otherwise`() {
        val pointTarget = CaptureTarget(
            where = Where("src/Foo.kt", null, 10, lineContentSnapshot = "line"),
            document = null,
            line1 = 10,
        )
        assertEquals("📍 Foo.kt:10", WhisperPopup.headerFor(pointTarget))

        val blockTarget = CaptureTarget(
            where = Where("src/Foo.kt", null, 10, lineContentSnapshot = "line", endLine = 15),
            document = null,
            line1 = 10,
            endLine1 = 15,
        )
        assertEquals("📍 Foo.kt:10-15", WhisperPopup.headerFor(blockTarget))

        val floatingTarget = CaptureTarget(where = null, document = null, line1 = null)
        assertEquals("☁ Floating", WhisperPopup.headerFor(floatingTarget))
    }
}
