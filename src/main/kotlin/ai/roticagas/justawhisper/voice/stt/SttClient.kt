package ai.roticagas.justawhisper.voice.stt

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.components.Service
import io.github.givimad.whisperjni.WhisperJNI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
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
    private val responseTimeoutMs: Long = RESPONSE_TIMEOUT_MS,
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
                Result.success(attemptWithTimeout(samples, language, prompt))
            } catch (e: SttWorkerError) {
                Result.failure(e)
            } catch (e: Exception) {
                lock.withLock { killWorkerLocked() }
                runCatching { attemptWithTimeout(samples, language, prompt) }
            }
        }

    /**
     * [attempt] is a plain blocking call with no suspension points, so wrapping it directly in
     * `withTimeoutOrNull` would never time out — coroutine cancellation is cooperative, and a
     * thread that never yields never notices it. Running it in its own [async] job makes `.await()`
     * the actual (cancellable) suspension point `withTimeoutOrNull` races against; on timeout this
     * gives up waiting and forcibly kills the worker, which unblocks the orphaned thread (its result
     * is discarded) by closing the pipes it's blocked reading from.
     */
    private suspend fun attemptWithTimeout(samples: FloatArray, language: String, prompt: String): String {
        val deferred = cs.async(Dispatchers.IO) { attempt(samples, language, prompt) }
        val result = withTimeoutOrNull(responseTimeoutMs) { deferred.await() }
        if (result == null) {
            deferred.cancel()
            lock.withLock { killWorkerLocked() }
            throw SttWorkerError("STT worker timed out after ${responseTimeoutMs}ms")
        }
        return result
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
        // DISCARD, not inherited: a stray println or native log line on the worker's stderr must
        // never be mistaken for, or block behind, its stdout protocol stream (I1).
        val process = ProcessBuilder(command(modelPath))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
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
            // Destroy the process BEFORE closing the Java-level streams. A Reader's close() and an
            // in-flight blocking read() on it synchronize on the same internal lock, so if a stuck
            // readResponse() is parked in read() on another thread, close() here would just block
            // forever waiting for that same lock — exactly the hang this method exists to break.
            // Destroying the process closes the pipe's write end, which unblocks that blocked read
            // with an EOF/IOException on its own, with no lock involved.
            if (w.process.isAlive) {
                w.process.destroy()
                if (!w.process.waitFor(2, TimeUnit.SECONDS)) w.process.destroyForcibly()
            }
            runCatching { w.stdin.close() }
            runCatching { w.stdoutReader.close() }
        }
        worker = null
    }

    override fun dispose() {
        lock.withLock { killWorkerLocked() }
    }

    companion object {
        private const val IDLE_TIMEOUT_MS = 10 * 60 * 1000L
        private const val RESPONSE_TIMEOUT_MS = 60_000L

        private fun defaultModelPath(): Path = ModelCatalog.modelsDir().resolve(ModelCatalog.DEFAULT.fileName)

        private fun defaultWorkerTmpRoot(): Path =
            Path.of(PathManager.getSystemPath(), "just-a-whisper", "worker-tmp")

        private fun buildDefaultCommand(workerTmpRoot: Path): (Path) -> List<String> = { modelPath ->
            listOf(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx256m",
                "-Djava.io.tmpdir=$workerTmpRoot",
                "-cp", workerClasspath(),
                "ai.roticagas.justawhisper.voice.stt.SttWorkerMain",
                modelPath.toString(),
            )
        }

        /**
         * `System.getProperty("java.class.path")` (the earlier, wrong implementation) is the
         * *host IDE's* boot classpath — plugin jars are loaded by the PluginClassLoader from the
         * plugin's own `lib/` directory and are never on it, so the worker process could never
         * find its own main class. `getJarPathForClass` resolves each dependency to the jar it is
         * actually loaded from, in this process, regardless of where the platform put it.
         */
        internal fun workerClasspath(): String = listOfNotNull(
            PathManager.getJarPathForClass(SttWorkerMain::class.java),
            PathManager.getJarPathForClass(WhisperJNI::class.java),
            PathManager.getJarPathForClass(Unit::class.java), // kotlin-stdlib
            PathManager.getJarPathForClass(Json::class.java), // kotlinx-serialization-json
            PathManager.getJarPathForClass(KSerializer::class.java), // kotlinx-serialization-core
        ).distinct().joinToString(File.pathSeparator)
    }
}
