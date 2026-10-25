package ai.roticagas.justawhisper.voice.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader

class SttProtocolTest {
    @Test
    fun `request round-trips samples bit-exact`() {
        val samples = floatArrayOf(0f, 1f, -1f, Float.NaN, -0f, Float.MAX_VALUE, Float.MIN_VALUE)
        val req = SttRequest(samples.size, "th", "TokenService, docNo")
        val out = ByteArrayOutputStream()
        SttProtocol.writeRequest(out, req, samples)

        val (readReq, readSamples) = SttProtocol.readRequest(ByteArrayInputStream(out.toByteArray()))!!

        assertEquals(req, readReq)
        assertEquals(samples.map { it.toRawBits() }, readSamples.map { it.toRawBits() })
    }

    @Test
    fun `response round-trips Thai text`() {
        val response = SttResponse(ok = true, text = "สวัสดีครับ TokenService")
        val out = ByteArrayOutputStream()
        SttProtocol.writeResponse(out, response)

        val read = SttProtocol.readResponse(
            BufferedReader(InputStreamReader(ByteArrayInputStream(out.toByteArray()), Charsets.UTF_8)),
        )

        assertEquals(response, read)
    }

    @Test
    fun `readRequest returns null on EOF`() {
        val result = SttProtocol.readRequest(ByteArrayInputStream(ByteArray(0)))

        assertNull(result)
    }
}
