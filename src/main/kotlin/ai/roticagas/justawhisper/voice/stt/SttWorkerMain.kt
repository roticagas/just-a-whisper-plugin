package ai.roticagas.justawhisper.voice.stt

import io.github.givimad.whisperjni.WhisperFullParams
import io.github.givimad.whisperjni.WhisperJNI
import java.nio.file.Path

/**
 * Entry point for the out-of-process STT worker spawned by [SttClient]. `args[0]` is the model file
 * path. Loads the model once, then loops reading requests from stdin and writing responses to
 * stdout until EOF. Never opens any file other than the model — no audio or transcript ever touches
 * disk here.
 */
object SttWorkerMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val modelPath = Path.of(args[0])
        WhisperJNI.loadLibrary()
        WhisperJNI.setLibraryLogger(null)
        val whisper = WhisperJNI()
        val ctx = whisper.init(modelPath)
        try {
            val stdin = System.`in`
            val stdout = System.out
            while (true) {
                val (req, samples) = SttProtocol.readRequest(stdin) ?: return
                val response = runCatching {
                    val params = WhisperFullParams()
                    // whisper.cpp's own default (left in place when nThreads <= 0, see
                    // WhisperJNI.cpp's newWhisperFullParams) caps at 4 regardless of how many
                    // cores the machine actually has. availableProcessors() reflects the host's
                    // real core count, not this worker JVM's own small heap/-Xmx256m footprint.
                    params.nThreads = Runtime.getRuntime().availableProcessors()
                    // `language = "auto"` alone makes whisper.cpp auto-detect and then transcribe.
                    // `detectLanguage = true` is a DIFFERENT mode: detect the language and return
                    // without transcribing at all — setting it here would make every "auto" request
                    // come back empty. Never set it.
                    params.language = req.language
                    if (req.prompt.isNotEmpty()) params.initialPrompt = req.prompt
                    val status = whisper.full(ctx, params, samples, samples.size)
                    check(status == 0) { "whisper.full returned $status" }
                    val text = (0 until whisper.fullNSegments(ctx)).joinToString("") {
                        whisper.fullGetSegmentText(ctx, it)
                    }
                    SttResponse(ok = true, text = text)
                }.getOrElse { e -> SttResponse(ok = false, error = e.message ?: e.javaClass.simpleName) }
                SttProtocol.writeResponse(stdout, response)
            }
        } finally {
            ctx.close()
        }
    }
}
