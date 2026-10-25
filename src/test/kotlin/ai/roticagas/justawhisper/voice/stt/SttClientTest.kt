package ai.roticagas.justawhisper.voice.stt

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class SttClientTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newClient(crashAfter: Int? = null): Pair<SttClient, Path> {
        val workerTmpRoot = tmp.newFolder("worker-tmp-${System.nanoTime()}").toPath()
        val cs = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = SttClient(cs, Path.of("unused-model.bin"), workerTmpRoot, echoCommand(crashAfter))
        return client to workerTmpRoot
    }

    @Test
    fun `transcribe 16000 samples returns n=16000`() {
        val (client, _) = newClient()

        val result = runBlocking { client.transcribe(FloatArray(16000), "th", "") }

        assertEquals("n=16000", result.getOrThrow())
        client.dispose()
    }

    @Test
    fun `worker killed mid-session - next call restarts and succeeds`() {
        val (client, _) = newClient(crashAfter = 1)

        val first = runBlocking { client.transcribe(FloatArray(10), "th", "") }
        val second = runBlocking { client.transcribe(FloatArray(10), "th", "") }

        assertTrue("first call: ${first.exceptionOrNull()}", first.isSuccess)
        assertTrue("second call: ${second.exceptionOrNull()}", second.isSuccess)
        client.dispose()
    }

    @Test
    fun `worker tmp dir is empty after 3 transcriptions`() {
        val (client, workerTmpRoot) = newClient()

        repeat(3) { runBlocking { client.transcribe(FloatArray(10), "th", "") } }
        client.dispose()

        val entries = Files.list(workerTmpRoot).use { it.toList() }
        assertTrue("worker tmp dir not empty: $entries", entries.isEmpty())
    }

    private fun echoCommand(crashAfter: Int? = null): (Path) -> List<String> = { modelPath ->
        val javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val args = mutableListOf(
            javaBin, "-cp", System.getProperty("java.class.path"),
            "ai.roticagas.justawhisper.voice.stt.EchoWorker", modelPath.toString(),
        )
        if (crashAfter != null) args += crashAfter.toString()
        args
    }
}
