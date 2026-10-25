package ai.roticagas.justawhisper.voice

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine

/** A microphone line, abstracted for testability over [AudioSystem]'s [TargetDataLine]. */
interface MicLine {
    fun open(format: AudioFormat)
    fun start()
    fun read(buf: ByteArray, off: Int, len: Int): Int
    fun stop()
    fun close()
}

/** Production [MicLine] over the system's default 16kHz mono 16-bit [TargetDataLine]. */
class SystemMicLine : MicLine {
    private var line: TargetDataLine? = null

    override fun open(format: AudioFormat) {
        val info = DataLine.Info(TargetDataLine::class.java, format)
        val targetLine = AudioSystem.getLine(info) as TargetDataLine
        targetLine.open(format)
        line = targetLine
    }

    override fun start() {
        line?.start()
    }

    override fun read(buf: ByteArray, off: Int, len: Int): Int = line?.read(buf, off, len) ?: -1

    override fun stop() {
        line?.stop()
    }

    override fun close() {
        line?.close()
        line = null
    }
}

/**
 * Captures microphone audio into a [PcmBuffer] on a dedicated reader thread. Never writes audio to
 * disk — bytes go straight from the line into the in-memory buffer.
 */
class AudioCapture(private val lineFactory: () -> MicLine = { SystemMicLine() }) {
    @Volatile
    var isRecording: Boolean = false
        private set

    private var thread: Thread? = null
    private var line: MicLine? = null

    /** Opens the mic and starts the reader thread. Fails without leaving anything open on error. */
    fun start(buffer: PcmBuffer): Result<Unit> {
        val mic = lineFactory()
        return runCatching {
            mic.open(AudioFormat(16000f, 16, 1, true, false))
            mic.start()
            line = mic
            isRecording = true
            thread = Thread({
                val chunk = ByteArray(4096)
                while (isRecording) {
                    val n = mic.read(chunk, 0, chunk.size)
                    if (n > 0) buffer.append(chunk, n) else if (n < 0) break
                }
            }, "JustAWhisper-mic").apply { start() }
        }.onFailure {
            isRecording = false
            runCatching { mic.close() }
            line = null
        }
    }

    /** Stops the reader thread and always closes the line, even if it was never fully started. */
    fun stop() {
        isRecording = false
        thread?.join(2000)
        thread = null
        line?.let {
            runCatching { it.stop() }
            it.close()
        }
        line = null
    }
}
