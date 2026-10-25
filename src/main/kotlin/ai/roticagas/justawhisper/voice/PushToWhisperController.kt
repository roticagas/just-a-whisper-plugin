package ai.roticagas.justawhisper.voice

import ai.roticagas.justawhisper.capture.CaptureTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class PttState { IDLE, RECORDING, TRANSCRIBING }

sealed interface PttOutcome {
    data class Text(val text: String) : PttOutcome
    object Empty : PttOutcome
    object TooShort : PttOutcome
    object Cancelled : PttOutcome
    data class Failed(val message: String) : PttOutcome
}

/**
 * Push-to-talk state machine: press starts the mic, release (after a short tail, to catch trailing
 * words) stops it and transcribes, and the state always ends back at [PttState.IDLE]. Audio lives
 * only in the [PcmBuffer] this controller owns and wipes — it never touches disk.
 */
class PushToWhisperController(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val capture: AudioCapture,
    private val transcribe: suspend (FloatArray) -> Result<String>,
    private val onResult: (PttOutcome, CaptureTarget) -> Unit,
) {
    companion object {
        const val MIN_HOLD_MS = 300L
        const val TAIL_MS = 300L
        const val MAX_MS = 60_000L
    }

    private val _state = MutableStateFlow(PttState.IDLE)
    val state: StateFlow<PttState> = _state.asStateFlow()

    private var buffer: PcmBuffer? = null
    private var target: CaptureTarget? = null
    private var pressedAtMs: Long = 0
    private var maxJob: Job? = null
    private var tailJob: Job? = null

    // A real key chord's release delivers one KEY_RELEASED per key (the letter, then each
    // modifier); release() must act on only the first of those per session. sessionId additionally
    // guards against a stale transcription (one whose coroutine cancellation came too late to stop
    // a non-cancellable blocking call) corrupting a session that started after it was cancelled.
    private val sessionId = AtomicInteger(0)
    private val releaseHandled = AtomicBoolean(true)

    fun press(target: CaptureTarget) {
        if (_state.value != PttState.IDLE) return
        val buf = PcmBuffer()
        val started = capture.start(buf)
        if (started.isFailure) {
            onResult(PttOutcome.Failed(started.exceptionOrNull()?.message ?: "microphone unavailable"), target)
            return
        }
        buffer = buf
        this.target = target
        pressedAtMs = clock()
        sessionId.incrementAndGet()
        releaseHandled.set(false)
        _state.value = PttState.RECORDING
        maxJob = scope.launch {
            delay(MAX_MS)
            release()
        }
    }

    fun release() {
        if (_state.value != PttState.RECORDING) return
        if (!releaseHandled.compareAndSet(false, true)) return // chord fires one event per key; act once
        val session = sessionId.get()
        val elapsed = clock() - pressedAtMs
        if (elapsed < MIN_HOLD_MS) {
            finish(PttOutcome.TooShort, session)
            return
        }
        maxJob?.cancel()
        maxJob = null
        tailJob = scope.launch {
            delay(TAIL_MS)
            transcribeAndFinish(session)
        }
    }

    fun cancel() {
        if (_state.value == PttState.IDLE) return
        sessionId.incrementAndGet() // invalidate this session so a stale transcription can't land later
        finish(PttOutcome.Cancelled, sessionId.get())
    }

    fun deactivate() = release()

    /** Synchronous shutdown used by the short-hold and cancel paths: no transcription involved. */
    private fun finish(outcome: PttOutcome, session: Int) {
        if (session != sessionId.get()) return
        maxJob?.cancel()
        maxJob = null
        tailJob?.cancel()
        tailJob = null
        capture.stop()
        buffer?.wipe()
        buffer = null
        val t = target
        target = null
        _state.value = PttState.IDLE
        if (t != null) onResult(outcome, t)
    }

    private suspend fun transcribeAndFinish(session: Int) {
        if (session != sessionId.get()) return // cancelled during the tail wait
        _state.value = PttState.TRANSCRIBING
        capture.stop()
        val buf = buffer
        val t = target
        val outcome = try {
            val samples = buf?.toFloatSamples() ?: FloatArray(0)
            transcribe(samples).fold(
                onSuccess = { text ->
                    val trimmed = text.trim()
                    if (trimmed.isEmpty()) PttOutcome.Empty else PttOutcome.Text(trimmed)
                },
                onFailure = { e -> PttOutcome.Failed(e.message ?: "transcription failed") },
            )
        } finally {
            buf?.wipe() // always: never let audio linger, even if this session is now stale
            if (session == sessionId.get()) {
                buffer = null
                target = null
                maxJob = null
                tailJob = null
                _state.value = PttState.IDLE
            }
        }
        if (session == sessionId.get() && t != null) onResult(outcome, t)
    }
}
