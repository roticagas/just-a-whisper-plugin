package ai.roticagas.justawhisper.storage

import java.nio.file.Files

/**
 * Writes `.whisper/FORMAT.md` from the bundled `docs/whisper-format.md` resource (D27), so an AI
 * tool working in the project can find the exact format rules without an SDK. Versioned by its
 * first line (`<!-- whisper-format v2 -->`): a current file is left untouched. That marker is the
 * guide's own content version (bumped whenever the guide changes, so existing projects pick up the
 * new text) — unrelated to the `"v": 1` wire-format version on each JSONL record.
 */
class FormatGuideWriter(private val paths: WhisperPaths) {
    /** Writes (or rewrites) `.whisper/FORMAT.md` if needed. Returns true if it wrote. */
    fun ensure(): Boolean {
        if (!Files.exists(paths.dir)) return false

        val resourceText = javaClass.getResourceAsStream("/whisper-format/FORMAT.md")
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("bundled resource /whisper-format/FORMAT.md is missing")
        val resourceFirstLine = resourceText.lineSequence().first()

        val target = paths.dir.resolve("FORMAT.md")
        if (Files.exists(target)) {
            val currentFirstLine = Files.newBufferedReader(target, Charsets.UTF_8).use { it.readLine() }
            if (currentFirstLine == resourceFirstLine) return false
        }

        Files.writeString(target, resourceText, Charsets.UTF_8)
        return true
    }
}
