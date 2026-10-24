package ai.roticagas.justawhisper.git

import java.nio.file.Files
import java.nio.file.Path

enum class ExcludeResult { ADDED, ALREADY_PRESENT, NO_REPO }

object GitExclude {
    fun ensureExcluded(projectRoot: Path): ExcludeResult {
        val layout = GitDirLocator.locate(projectRoot) ?: return ExcludeResult.NO_REPO
        val root = projectRoot.toAbsolutePath().normalize()
        val relative = layout.worktreeRoot.relativize(root).toString()
            .replace(layout.worktreeRoot.fileSystem.separator, "/")
        val entry = if (relative.isEmpty()) "/.whisper/" else "/$relative/.whisper/"

        val excludeFile = layout.commonDir.resolve("info").resolve("exclude")
        Files.createDirectories(excludeFile.parent)

        if (!Files.exists(excludeFile)) {
            Files.writeString(excludeFile, "$entry\n")
            return ExcludeResult.ADDED
        }

        val existing = Files.readString(excludeFile)
        val trimmedEntry = entry.trim()
        val alreadyPresent = existing.lineSequence().any { line ->
            when (line.trim()) {
                trimmedEntry, ".whisper", ".whisper/", "/.whisper" -> true
                else -> false
            }
        }
        if (alreadyPresent) return ExcludeResult.ALREADY_PRESENT

        val needsNewline = existing.isNotEmpty() && !existing.endsWith("\n")
        Files.writeString(excludeFile, existing + (if (needsNewline) "\n" else "") + entry + "\n")
        return ExcludeResult.ADDED
    }
}
