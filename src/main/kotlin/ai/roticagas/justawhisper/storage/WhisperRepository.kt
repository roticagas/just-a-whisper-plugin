package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.git.GitExclude
import ai.roticagas.justawhisper.model.Whisper
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

class WhisperRepository(
    val paths: WhisperPaths,
    private val exclude: (Path) -> ExcludeResult = GitExclude::ensureExcluded,
) {
    fun load(): JsonlDocument {
        if (!Files.exists(paths.jsonl)) return JsonlDocument(emptyList())
        return WhisperJsonl.decode(Files.readString(paths.jsonl))
    }

    fun append(w: Whisper) {
        val isFirst = !Files.exists(paths.jsonl)
        if (isFirst) {
            Files.createDirectories(paths.dir)
            exclude(paths.projectRoot)
        }
        Files.writeString(
            paths.jsonl,
            WhisperJsonl.encodeLine(w) + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    fun rewrite(doc: JsonlDocument) {
        val tmp = paths.jsonl.resolveSibling(paths.jsonl.fileName.toString() + ".tmp")
        Files.writeString(tmp, WhisperJsonl.encode(doc))
        Files.move(tmp, paths.jsonl, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
