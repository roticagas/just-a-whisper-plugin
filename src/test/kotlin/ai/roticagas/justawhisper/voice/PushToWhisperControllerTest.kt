@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package ai.roticagas.justawhisper.voice

import ai.roticagas.justawhisper.capture.CaptureTarget
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.LineUnavailableException

class PushToWhisperControllerTest {
    private class FakeMicLine(private val failOpen: Boolean = false) : MicLine {
        var closed = false
        var openCount = 0

        @Volatile
        private var running = true

        override fun open(format: AudioFormat) {
            openCount++
            if (failOpen) throw LineUnavailableException("mic busy")
        }

        override fun start() {}

        override fun read(buf: ByteArray, off: Int, len: Int): Int {
            if (!running) return -1
            Thread.sleep(1)
            return minOf(len, 320)
        }

        override fun stop() {
            running = false
        }

        override fun close() {
            closed = true
        }
    }

    private val target = CaptureTarget(where = null, document = null, line1 = null)

    private fun results(): Pair<MutableList<Pair<PttOutcome, CaptureTarget>>, (PttOutcome, CaptureTarget) -> Unit> {
        val log = mutableListOf<Pair<PttOutcome, CaptureTarget>>()
        return log to { outcome, t -> log.add(outcome to t) }
    }

    @Test
    fun `short hold gives TooShort and never transcribes`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        var transcribeCalled = false
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { transcribeCalled = true; Result.success("x") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(100)
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertFalse(transcribeCalled)
        assertEquals(listOf(PttOutcome.TooShort to target), log)
    }

    @Test
    fun `normal hold transcribes after 300ms tail and reports Text`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.success("  hello there  ") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Text("hello there") to target), log)
    }

    @Test
    fun `escape while recording gives Cancelled, mic closed, buffer wiped`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        var transcribeCalled = false
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { transcribeCalled = true; Result.success("x") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.cancel()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertFalse(transcribeCalled)
        assertEquals(listOf(PttOutcome.Cancelled to target), log)
    }

    @Test
    fun `deactivate while recording transcribes and returns to IDLE`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.success("deactivated text") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.deactivate()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Text("deactivated text") to target), log)
    }

    @Test
    fun `no release for 60s auto-stops`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.success("auto stopped") }, onResult,
        )

        controller.press(target)
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Text("auto stopped") to target), log)
    }

    @Test
    fun `auto-repeat press while recording ignored`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.success("x") }, onResult,
        )

        controller.press(target)
        controller.press(target)
        controller.press(target)
        assertEquals(1, mic.openCount)

        advanceTimeBy(500)
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertEquals(1, mic.openCount)
    }

    @Test
    fun `blank transcript gives Empty`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.success("   ") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Empty to target), log)
    }

    @Test
    fun `transcribe failure gives Failed and buffer still wiped`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { Result.failure(RuntimeException("boom")) }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Failed("boom") to target), log)
    }

    @Test
    fun `mic unavailable on press gives Failed and IDLE`() = runTest {
        val mic = FakeMicLine(failOpen = true)
        val capture = AudioCapture { mic }
        var transcribeCalled = false
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { transcribeCalled = true; Result.success("x") }, onResult,
        )

        controller.press(target)
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertFalse(transcribeCalled)
        assertEquals(1, log.size)
        assertTrue(log[0].first is PttOutcome.Failed)
        assertEquals(target, log[0].second)
    }

    @Test
    fun `releasing a multi-key chord only transcribes once`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        var transcribeCalls = 0
        val (log, onResult) = results()
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { transcribeCalls++; Result.success("x") }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        // One chord release delivers KEY_RELEASED for V, then Shift, Alt, Meta/Ctrl.
        controller.release()
        controller.release()
        controller.release()
        controller.release()
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertEquals(1, transcribeCalls)
        assertEquals(1, log.size)
    }

    @Test
    fun `cancel during TRANSCRIBING discards a stale result and does not corrupt the next session`() = runTest {
        val mic = FakeMicLine()
        val capture = AudioCapture { mic }
        val (log, onResult) = results()
        // A transcribe that ignores cancellation, like a blocking native call would: it keeps
        // running (and will still complete) even after the enclosing coroutine is cancelled.
        val controller = PushToWhisperController(
            this, { currentTime }, capture,
            { withContext(NonCancellable) { delay(5_000); Result.success("stale text") } }, onResult,
        )

        controller.press(target)
        advanceTimeBy(500)
        controller.release()
        advanceTimeBy(TAIL_MS_FOR_TEST) // tail fires; now TRANSCRIBING, blocked inside the fake transcribe
        runCurrent()
        assertEquals(PttState.TRANSCRIBING, controller.state.value)

        controller.cancel()
        assertEquals(PttState.IDLE, controller.state.value)
        assertTrue(mic.closed)
        assertEquals(listOf(PttOutcome.Cancelled to target), log)

        // The stale "transcribe" (started before cancel) finishes later; it must not fire a second
        // onResult, flip the state again, or otherwise clobber whatever session comes next.
        advanceUntilIdle()

        assertEquals(PttState.IDLE, controller.state.value)
        assertEquals(listOf(PttOutcome.Cancelled to target), log)
    }

    private companion object {
        const val TAIL_MS_FOR_TEST = PushToWhisperController.TAIL_MS
    }
}
