package ai.roticagas.justawhisper.voice.stt

/**
 * Test-only worker main for [SttClientTest]'s response-timeout regression test. Reads one request
 * and then never answers, simulating a stuck model load or a deadlocked native call.
 */
object HangingWorker {
    @JvmStatic
    fun main(args: Array<String>) {
        SttProtocol.readRequest(System.`in`)
        Thread.sleep(Long.MAX_VALUE)
    }
}
