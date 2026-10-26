package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.model.How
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
}
