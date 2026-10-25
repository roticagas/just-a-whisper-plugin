package ai.roticagas.justawhisper.voice.eval

import io.github.givimad.whisperjni.WhisperContext
import io.github.givimad.whisperjni.WhisperFullParams
import io.github.givimad.whisperjni.WhisperJNI
import java.io.File
import java.nio.file.Path
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.system.exitProcess

/**
 * Developer-only STT benchmark (Task 21). Never run by `./gradlew test` — invoke via the Gradle
 * `sttEval` task, pointed at a corpus of real recordings kept OUTSIDE this repo
 * (`~/just-a-whisper-stt-corpus/` by default: WAV files + an `expected.tsv` of
 * `filename<TAB>expectedText` lines, one per clip) and a directory holding the three candidate
 * `.bin` models. Never run this against real user audio — these are developer fixtures only.
 *
 * `./gradlew sttEval` (optionally `--args="<corpusDir> <modelsDir>"`).
 */
object SttEval {
    private const val SAMPLE_RATE = 16000f

    private data class Clip(val samples: FloatArray, val expected: String)
    private data class EvalResult(val identifierRecall: Double, val cer: Double, val p90LatencyMs: Long)

    private val MODELS = listOf("ggml-base.bin", "ggml-small.bin", "ggml-large-v3-turbo-q5_0.bin")
    private val LANGUAGES = listOf("th", "auto")

    @JvmStatic
    fun main(args: Array<String>) {
        val corpusDir = Path.of(args.getOrElse(0) { System.getProperty("user.home") + "/just-a-whisper-stt-corpus" })
        val modelsDir = Path.of(args.getOrElse(1) { corpusDir.toString() })

        val clips = loadClips(corpusDir)
        if (clips.isEmpty()) {
            println("No clips found under $corpusDir (expected WAV files + expected.tsv). Nothing to evaluate.")
            exitProcess(1)
        }
        println("Loaded ${clips.size} clip(s) from $corpusDir")

        WhisperJNI.loadLibrary()
        WhisperJNI.setLibraryLogger(null)
        val whisper = WhisperJNI()

        println("model\tlanguage\tprompt\tidentifierRecall\tcer\tp90LatencyMs")
        for (modelFile in MODELS) {
            val modelPath = modelsDir.resolve(modelFile)
            if (!modelPath.toFile().exists()) {
                println("# skipping $modelFile — not found at $modelPath")
                continue
            }
            val ctx = whisper.init(modelPath)
            try {
                for (language in LANGUAGES) {
                    for (usePrompt in listOf(false, true)) {
                        val result = evaluate(whisper, ctx, clips, language, usePrompt)
                        println(
                            "$modelFile\t$language\t$usePrompt\t" +
                                "${pct(result.identifierRecall)}\t${pct(result.cer)}\t${result.p90LatencyMs}",
                        )
                    }
                }
            } finally {
                ctx.close()
            }
        }
    }

    private fun evaluate(
        whisper: WhisperJNI,
        ctx: WhisperContext,
        clips: List<Clip>,
        language: String,
        usePrompt: Boolean,
    ): EvalResult {
        val latencies = mutableListOf<Long>()
        var identifiersExpected = 0
        var identifiersMatched = 0
        var totalCharErrors = 0
        var totalExpectedChars = 0

        for (clip in clips) {
            val params = WhisperFullParams()
            // `detectLanguage = true` detects and returns WITHOUT transcribing — a different mode
            // from `language = "auto"`, which detects and then transcribes. Setting it here would
            // make every "auto" row in this table come back empty (Phase 6 review, I7).
            params.language = language
            if (usePrompt) params.initialPrompt = identifierPrompt(clip.expected)

            val startNanos = System.nanoTime()
            val status = whisper.full(ctx, params, clip.samples, clip.samples.size)
            latencies += (System.nanoTime() - startNanos) / 1_000_000

            val actual = if (status == 0) {
                (0 until whisper.fullNSegments(ctx)).joinToString("") { whisper.fullGetSegmentText(ctx, it) }
            } else {
                ""
            }

            val expectedIds = extractIdentifiers(clip.expected)
            val actualIds = extractIdentifiers(actual)
            identifiersExpected += expectedIds.size
            identifiersMatched += expectedIds.count { it in actualIds }

            totalCharErrors += levenshtein(clip.expected, actual)
            totalExpectedChars += clip.expected.length
        }

        val identifierRecall = if (identifiersExpected == 0) 1.0 else identifiersMatched.toDouble() / identifiersExpected
        val cer = if (totalExpectedChars == 0) 0.0 else totalCharErrors.toDouble() / totalExpectedChars
        val p90 = latencies.sorted().let { it.getOrElse((it.size * 0.9).toInt().coerceAtMost(it.size - 1)) { 0L } }
        return EvalResult(identifierRecall, cer, p90)
    }

    /** Same shape as D22/Task 26's PromptBuilder biasing rule, duplicated here since that task's
     * production code doesn't exist yet when this evaluation tool runs. */
    private val IDENTIFIER = Regex("""\b[A-Za-z_][A-Za-z0-9_]{2,}\b""")

    private fun extractIdentifiers(text: String): Set<String> =
        IDENTIFIER.findAll(text)
            .map { it.value }
            .filter { token -> token.contains('_') || token.drop(1).any { it.isUpperCase() } }
            .toSet()

    private fun identifierPrompt(expected: String): String = extractIdentifiers(expected).take(50).joinToString(", ")

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                dp[i][j] = if (a[i - 1] == b[j - 1]) {
                    dp[i - 1][j - 1]
                } else {
                    1 + minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
                }
            }
        }
        return dp[a.length][b.length]
    }

    private fun pct(ratio: Double): String = "%.1f%%".format(ratio * 100)

    private fun loadClips(corpusDir: Path): List<Clip> {
        val expectedFile = corpusDir.resolve("expected.tsv").toFile()
        if (!expectedFile.exists()) return emptyList()
        return expectedFile.readLines()
            .mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab < 0) return@mapNotNull null
                val fileName = line.substring(0, tab)
                val expected = line.substring(tab + 1)
                val wav = corpusDir.resolve(fileName).toFile()
                if (!wav.exists()) return@mapNotNull null
                Clip(readSamples(wav), expected)
            }
    }

    /** Reads a WAV file as 16kHz mono float32 samples in [-1, 1], resampling/downmixing if needed. */
    private fun readSamples(file: File): FloatArray {
        val targetFormat = AudioFormat(SAMPLE_RATE, 16, 1, true, false)
        AudioSystem.getAudioInputStream(file).use { source ->
            AudioSystem.getAudioInputStream(targetFormat, source).use { converted ->
                val bytes = converted.readAllBytes()
                val samples = FloatArray(bytes.size / 2)
                for (i in samples.indices) {
                    val lo = bytes[i * 2].toInt() and 0xFF
                    val hi = bytes[i * 2 + 1].toInt()
                    val sample = (hi shl 8) or lo
                    samples[i] = sample / 32768f
                }
                return samples
            }
        }
    }
}
