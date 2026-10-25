package ai.roticagas.justawhisper.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmBufferTest {
    @Test
    fun `toFloatSamples converts 0x7FFF to ~1,0 and 0x8000 to -1,0`() {
        val buffer = PcmBuffer(1)
        // 0x7FFF little-endian (lo, hi), then 0x8000 little-endian.
        buffer.append(byteArrayOf(0xFF.toByte(), 0x7F.toByte(), 0x00.toByte(), 0x80.toByte()), 4)

        val samples = buffer.toFloatSamples()

        assertEquals(2, samples.size)
        assertEquals(1.0f, samples[0], 0.001f)
        assertEquals(-1.0f, samples[1], 0.0f)
    }

    @Test
    fun `wipe zeroes backing array`() {
        val buffer = PcmBuffer(1)
        buffer.append(byteArrayOf(1, 2, 3, 4), 4)

        buffer.wipe()

        assertTrue(buffer.backing.all { it == 0.toByte() })
        assertEquals(0L, buffer.durationMs)
        assertEquals(0, buffer.toFloatSamples().size)
    }

    @Test
    fun `cap at 61s drops excess`() {
        val buffer = PcmBuffer(1) // 1 second cap = 32000 bytes at 16kHz mono 16-bit
        val chunk = ByteArray(20000)

        buffer.append(chunk, chunk.size)
        buffer.append(chunk, chunk.size)

        assertEquals(1000L, buffer.durationMs)
        assertEquals(16000, buffer.toFloatSamples().size)
    }
}
