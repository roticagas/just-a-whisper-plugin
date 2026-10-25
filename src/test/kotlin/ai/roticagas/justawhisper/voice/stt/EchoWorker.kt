package ai.roticagas.justawhisper.voice.stt

import kotlin.system.exitProcess

/**
 * Test-only worker main for [SttClientTest]. Answers every request with `text = "n=<sampleCount>"`.
 * `args[0]` is the (ignored) model path; an optional `args[1]` is a request count after which this
 * process exits without responding, to simulate a worker crash mid-session.
 */
object EchoWorker {
    @JvmStatic
    fun main(args: Array<String>) {
        val crashAfter = args.getOrNull(1)?.toIntOrNull()
        val stdin = System.`in`
        val stdout = System.out
        var count = 0
        while (true) {
            val (_, samples) = SttProtocol.readRequest(stdin) ?: return
            count++
            if (crashAfter != null && count > crashAfter) exitProcess(1)
            SttProtocol.writeResponse(stdout, SttResponse(ok = true, text = "n=${samples.size}"))
        }
    }
}
