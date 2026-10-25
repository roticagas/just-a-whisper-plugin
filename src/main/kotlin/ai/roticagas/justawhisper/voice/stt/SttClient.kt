package ai.roticagas.justawhisper.voice.stt

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private class SttWorkerError(message: String) : Exception(message)

/**
 * Application-level client for the out-of-process STT worker ([SttWorkerMain]). Spawns the worker
 * lazily on first use, restarts it once (and retries the request) if it is found dead, and kills it
 * after [IDLE_TIMEOUT_MS] of inactivity or when the application disposes this service.
 */
@Service(Service.Level.APP)
class SttClient(
    private val cs: CoroutineScope,
    private val modelPath: Path,
    private val workerTmpRoot: Path,
    private val command: (Path) -> List<String>,
) : Disposable {
    constructor(cs: CoroutineScope) : this(
        cs,
        defaultModelPath(),
        defaultWorkerTmpRoot(),
        buildDefaultCommand(defaultWorkerTmpRoot()),
    )

    private data class Worker(val process: Process, val stdin: OutputStream, val stdoutReader: BufferedReader)

    private val lock = ReentrantLock()
    private var worker: Worker? = null
    private var idleWatcher: Job? = null

    suspend fun transcribe(samples: FloatArray, language: String, prompt: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(attempt(samples, language, prompt))
            } catch (e: SttWorkerError) {
                Result.failure(e)
            } catch (e: Exception) {
                lock.withLock { killWorkerLocked() }
                runCatching { attempt(samples, language, prompt) }
            }
        }

    private fun attempt(samples: FloatArray, language: String, prompt: String): String {
        val w = lock.withLock { ensureWorkerLocked() }
        val req = SttRequest(samples.size, language, prompt)
        SttProtocol.writeRequest(w.stdin, req, samples)
        val response = SttProtocol.readResponse(w.stdoutReader)
        if (!response.ok) throw SttWorkerError(response.error ?: "STT worker reported failure")
        return response.text
    }

    private fun ensureWorkerLocked(): Worker {
        worker?.let {
            if (it.process.isAlive) {
                scheduleIdleKillLocked()
                return it
            }
        }
        killWorkerLocked()
        Files.createDirectories(workerTmpRoot)
        val process = ProcessBuilder(command(modelPath)).start()
        val spawned = Worker(
            process,
            process.outputStream,
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)),
        )
        worker = spawned
        scheduleIdleKillLocked()
        return spawned
    }

    private fun scheduleIdleKillLocked() {
        idleWatcher?.cancel()
        idleWatcher = cs.launch {
            delay(IDLE_TIMEOUT_MS)
            lock.withLock { killWorkerLocked() }
        }
    }

    private fun killWorkerLocked() {
        idleWatcher?.cancel()
        idleWatcher = null
        worker?.let { w ->
            runCatching { w.stdin.close() }
            runCatching { w.stdoutReader.close() }
            if (w.process.isAlive) {
                w.process.destroy()
                if (!w.process.waitFor(2, TimeUnit.SECONDS)) w.process.destroyForcibly()
            }
        }
        worker = null
    }

    override fun dispose() {
        lock.withLock { killWorkerLocked() }
    }

    companion object {
        private const val IDLE_TIMEOUT_MS = 10 * 60 * 1000L

        private fun defaultModelPath(): Path =
            Path.of(PathManager.getSystemPath(), "just-a-whisper", "models", "ggml-large-v3-turbo-q5_0.bin")

        private fun defaultWorkerTmpRoot(): Path =
            Path.of(PathManager.getSystemPath(), "just-a-whisper", "worker-tmp")

        private fun buildDefaultCommand(workerTmpRoot: Path): (Path) -> List<String> = { modelPath ->
            listOf(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx256m",
                "-Djava.io.tmpdir=$workerTmpRoot",
                "-cp", System.getProperty("java.class.path"),
                "ai.roticagas.justawhisper.voice.stt.SttWorkerMain",
                modelPath.toString(),
            )
        }
    }
}
