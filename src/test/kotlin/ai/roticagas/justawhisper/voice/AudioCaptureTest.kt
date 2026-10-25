package ai.roticagas.justawhisper.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.LineUnavailableException

class AudioCaptureTest {
    private class FakeMicLine : MicLine {
        val readLatch = CountDownLatch(1)
        var openedFormat: AudioFormat? = null
        var started = false
        var closed = false

        @Volatile private var stopped = false

        override fun open(format: AudioFormat) {
            openedFormat = format
        }

        override fun start() {
            started = true
        }

        override fun read(buf: ByteArray, off: Int, len: Int): Int {
            if (stopped) return -1
            val n = minOf(len, 4)
            buf.fill(0x11, off, off + n)
            readLatch.countDown()
            Thread.sleep(5)
            return n
        }

        override fun stop() {
            stopped = true
        }

        override fun close() {
            closed = true
        }
    }

    private class ThrowingMicLine : MicLine {
        var closed = false

        override fun open(format: AudioFormat) {
            throw LineUnavailableException("mic busy")
        }

        override fun start() {}
        override fun read(buf: ByteArray, off: Int, len: Int) = -1
        override fun stop() {}
        override fun close() {
            closed = true
        }
    }

    @Test
    fun `AudioCapture with fake line collects bytes and stop closes line`() {
        val fake = FakeMicLine()
        val capture = AudioCapture { fake }
        val buffer = PcmBuffer(1)

        val result = capture.start(buffer)
        assertTrue(result.isSuccess)
        assertTrue(fake.readLatch.await(2, TimeUnit.SECONDS))
        capture.stop()

        assertTrue(fake.started)
        assertTrue(fake.closed)
        assertFalse(capture.isRecording)
        assertTrue(buffer.toFloatSamples().isNotEmpty())
    }

    @Test
    fun `open throwing LineUnavailableException returns failure and nothing left open`() {
        val fake = ThrowingMicLine()
        val capture = AudioCapture { fake }

        val result = capture.start(PcmBuffer(1))

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is LineUnavailableException)
        assertFalse(capture.isRecording)
        assertTrue(fake.closed)
    }
}
