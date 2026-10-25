package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.git.GitExclude
import ai.roticagas.justawhisper.model.Whisper
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

open class WhisperRepository(
    val paths: WhisperPaths,
    // sleep comes before exclude (not after) so existing and future callers that stub only
    // exclude via a trailing lambda — WhisperRepository(paths) { ExcludeResult.ADDED } — keep
    // binding to exclude, the last function-typed parameter, instead of silently rebinding to
    // sleep the moment a new trailing function parameter is added.
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val exclude: (Path) -> ExcludeResult = GitExclude::ensureExcluded,
) {
    companion object {
        private const val MAX_PENDING_RETRIES = 10
        private const val PENDING_RETRY_DELAY_MS = 200L
    }

    open fun load(): JsonlDocument {
        if (!Files.exists(paths.jsonl)) return JsonlDocument(emptyList())
        // Decode leniently (never throws on malformed bytes, e.g. from a crash mid-append of
        // multi-byte text): a mangled line still fails WhisperJsonl's JSON parse and is kept
        // as Raw, instead of one bad byte sequence taking down every other valid line.
        val text = String(Files.readAllBytes(paths.jsonl), Charsets.UTF_8)
        return WhisperJsonl.decode(text)
    }

    open fun append(w: Whisper) {
        val isFirst = !Files.exists(paths.jsonl)
        if (isFirst) {
            Files.createDirectories(paths.dir)
            runCatching { exclude(paths.projectRoot) }
            runCatching { FormatGuideWriter(paths).ensure() }
        }
        val needsLeadingNewline = !isFirst && Files.size(paths.jsonl) > 0 && lastByte(paths.jsonl) != '\n'.code.toByte()
        val prefix = if (needsLeadingNewline) "\n" else ""
        Files.writeString(
            paths.jsonl,
            prefix + WhisperJsonl.encodeLine(w) + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    /**
     * Re-reads the file (never trusts an in-memory snapshot that might be missing a concurrent
     * external append) and applies [transform] to the result, waiting out a [JsonlDocument.pendingTail]
     * first: a write in progress elsewhere should finish, not get silently dropped by this rewrite.
     * After [MAX_PENDING_RETRIES] retries a tail that's still pending is kept as a Raw line.
     */
    open fun rewrite(transform: (JsonlDocument) -> JsonlDocument): JsonlDocument {
        var doc = load()
        var attempt = 0
        while (doc.pendingTail != null && attempt < MAX_PENDING_RETRIES) {
            sleep(PENDING_RETRY_DELAY_MS)
            doc = load()
            attempt++
        }
        val stable = doc.pendingTail?.let { tail -> JsonlDocument(doc.entries + JsonlEntry.Raw(tail)) } ?: doc

        val transformed = transform(stable)
        val tmp = paths.jsonl.resolveSibling(paths.jsonl.fileName.toString() + ".tmp")
        Files.writeString(tmp, WhisperJsonl.encode(transformed))
        Files.move(tmp, paths.jsonl, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return transformed
    }

    private fun lastByte(path: Path): Byte =
        RandomAccessFile(path.toFile(), "r").use { raf ->
            raf.seek(raf.length() - 1)
            raf.readByte()
        }
}
