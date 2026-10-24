package ai.roticagas.justawhisper.storage

import java.nio.file.Path

class WhisperPaths(val projectRoot: Path) {
    val dir: Path = projectRoot.resolve(".whisper")
    val jsonl: Path = dir.resolve("whispers.jsonl")
    val attachmentsDir: Path = dir.resolve("attachments")

    fun resolveAttachment(rel: String): Path = dir.resolve(rel)
}
