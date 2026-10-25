package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.Where
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhisperJsonlTest {
    private val point = Whisper(
        id = "w-20261024-183000-a7k", kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "สงสัยว่า TokenService ส่ง Timestamp หน่วยวินาที", timestamp = "2026-10-24T18:30:15+07:00",
        where = Where(
            "src/main/kotlin/auth/TokenService.kt", "a1b2c3d4e5f67890abcdef1234567890abcdef12", 45,
            lineContentSnapshot = "val expiry = System.currentTimeMillis() + ttl"
        ),
        who = "roticagas", how = How.TYPED
    )

    @Test
    fun `encodes one line, Thai unescaped, nulls omitted, round-trips`() {
        val line = WhisperJsonl.encodeLine(point)
        assertFalse(line.contains('\n')); assertTrue(line.contains("สงสัยว่า"))
        assertFalse(line.contains("\"why\"")); assertTrue(line.contains("\"when\":\"2026-10-24T18:30:15+07:00\""))
        assertEquals(point, WhisperJsonl.decode(line).whispers.single())
    }

    @Test
    fun `corrupt and conflict-marker lines are kept as Raw and survive re-encode`() {
        val text = WhisperJsonl.encodeLine(point) + "\n{\"id\":\"broken\n<<<<<<< HEAD\n"
        val doc = WhisperJsonl.decode(text)
        assertEquals(1, doc.whispers.size)
        assertEquals(listOf(JsonlEntry.Raw("{\"id\":\"broken"), JsonlEntry.Raw("<<<<<<< HEAD")), doc.entries.drop(1))
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `unknown keys ignored, blank lines dropped`() {
        val doc = WhisperJsonl.decode("\n" + WhisperJsonl.encodeLine(point).dropLast(1) + ",\"future\":1}\n\n")
        assertEquals(listOf(point), doc.whispers); assertEquals(1, doc.entries.size)
    }

    @Test
    fun `duplicate id - second occurrence is Raw`() {
        val dup = point.copy(what = "dup")
        val text = WhisperJsonl.encodeLine(point) + "\n" + WhisperJsonl.encodeLine(dup) + "\n"

        val doc = WhisperJsonl.decode(text)

        assertEquals(listOf(point), doc.whispers)
        assertTrue(doc.entries[1] is JsonlEntry.Raw)
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `duplicate id on the unterminated tail is pending, not parsed`() {
        val dup = point.copy(what = "dup")
        val tailLine = WhisperJsonl.encodeLine(dup)
        val text = WhisperJsonl.encodeLine(point) + "\n" + tailLine // no trailing newline

        val doc = WhisperJsonl.decode(text)

        assertEquals(listOf(point), doc.whispers)
        assertEquals(tailLine, doc.pendingTail)
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `canonical fixture round-trips byte-identically`() {
        val text = File("schema/fixtures/v1-canonical.jsonl").readText()
        assertEquals(4, WhisperJsonl.decode(text).whispers.size)
        assertEquals(text, WhisperJsonl.encode(WhisperJsonl.decode(text)))
    }
}
