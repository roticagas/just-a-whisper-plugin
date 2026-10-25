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
    private val exclude: (Path) -> ExcludeResult = GitExclude::ensureExcluded,
) {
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

    open fun rewrite(doc: JsonlDocument) {
        val tmp = paths.jsonl.resolveSibling(paths.jsonl.fileName.toString() + ".tmp")
        Files.writeString(tmp, WhisperJsonl.encode(doc))
        Files.move(tmp, paths.jsonl, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun lastByte(path: Path): Byte =
        RandomAccessFile(path.toFile(), "r").use { raf ->
            raf.seek(raf.length() - 1)
            raf.readByte()
        }
}
