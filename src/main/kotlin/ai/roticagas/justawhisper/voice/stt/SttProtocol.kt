package ai.roticagas.justawhisper.voice.stt

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One request to the STT worker: a JSON line followed by `samples * 4` little-endian float32 bytes. */
@Serializable
data class SttRequest(val samples: Int, val language: String, val prompt: String)

/** One response from the STT worker, sent as a single JSON line. */
@Serializable
data class SttResponse(val ok: Boolean, val text: String = "", val error: String? = null)

/**
 * The wire protocol between [SttClient] and the out-of-process STT worker. Requests carry raw audio
 * bytes after their JSON header, so the worker-side reader ([readRequest]) must read from the raw
 * [InputStream] rather than a buffered text reader, which could consume bytes past the header line.
 * Responses are JSON-only, so the client-side reader ([readResponse]) can safely use a [BufferedReader].
 */
object SttProtocol {
    private val json = Json { encodeDefaults = true }

    fun writeRequest(out: OutputStream, req: SttRequest, samples: FloatArray) {
        out.write((json.encodeToString(req) + "\n").toByteArray(Charsets.UTF_8))
        val bytes = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(bytes::putFloat)
        out.write(bytes.array())
        out.flush()
    }

    fun readRequest(input: InputStream): Pair<SttRequest, FloatArray>? {
        val line = readLine(input) ?: return null
        val req = json.decodeFromString<SttRequest>(line)
        val byteCount = req.samples * 4
        val buf = ByteArray(byteCount)
        var offset = 0
        while (offset < byteCount) {
            val n = input.read(buf, offset, byteCount - offset)
            if (n < 0) return null
            offset += n
        }
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        val samples = FloatArray(req.samples) { bb.float }
        return req to samples
    }

    fun writeResponse(out: OutputStream, r: SttResponse) {
        out.write((json.encodeToString(r) + "\n").toByteArray(Charsets.UTF_8))
        out.flush()
    }

    fun readResponse(input: BufferedReader): SttResponse {
        val line = input.readLine() ?: throw EOFException("STT worker closed its output")
        return json.decodeFromString(line)
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var sawByte = false
        while (true) {
            val b = input.read()
            if (b < 0) return if (sawByte) buf.toString(Charsets.UTF_8) else null
            sawByte = true
            if (b == '\n'.code) return buf.toString(Charsets.UTF_8)
            buf.write(b)
        }
    }
}
