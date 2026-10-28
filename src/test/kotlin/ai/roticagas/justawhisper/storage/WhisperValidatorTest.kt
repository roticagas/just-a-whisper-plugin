package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperValidatorTest {
    private fun pointWhisper(where: Where) = Whisper(
        id = "w-1", kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "note", timestamp = "2026-10-27T00:00:00Z", who = "roticagas", how = How.TYPED, where = where,
    )
    private fun blockWhisper(where: Where) = pointWhisper(where).copy(anchorType = AnchorType.BLOCK)

    @Test fun `existing POINT whisper with no end-line fields is still valid`() {
        assertTrue(WhisperValidator.isValid(pointWhisper(Where(
            filePath = "A.kt", originalLine = 10, lineContentSnapshot = "val x = 1",
        ))))
    }

    @Test fun `BLOCK whisper with endLine gte originalLine is valid`() {
        assertTrue(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, endLine = 15,
            lineContentSnapshot = "val x = 1", endLineContentSnapshot = "val y = 2",
        ))))
    }

    @Test fun `BLOCK whisper with endLine before originalLine is invalid`() {
        assertFalse(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, endLine = 9,
            lineContentSnapshot = "val x = 1", endLineContentSnapshot = "val y = 2",
        ))))
    }

    @Test fun `BLOCK whisper missing endLine is invalid`() {
        assertFalse(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, lineContentSnapshot = "val x = 1",
        ))))
    }
}
