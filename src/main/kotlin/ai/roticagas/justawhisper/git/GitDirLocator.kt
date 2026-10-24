package ai.roticagas.justawhisper.git

import java.nio.file.Files
import java.nio.file.Path

data class GitLayout(val worktreeRoot: Path, val commonDir: Path)

object GitDirLocator {
    fun locate(start: Path): GitLayout? {
        var dir: Path? = start.toAbsolutePath().normalize()
        while (dir != null) {
            val gitPath = dir.resolve(".git")
            when {
                Files.isDirectory(gitPath) -> return GitLayout(worktreeRoot = dir, commonDir = gitPath)
                Files.isRegularFile(gitPath) -> return GitLayout(worktreeRoot = dir, commonDir = resolveCommonDir(dir, gitPath))
            }
            dir = dir.parent
        }
        return null
    }

    private fun resolveCommonDir(worktreeRoot: Path, gitFile: Path): Path {
        val content = Files.readString(gitFile).trim()
        val rawPath = content.removePrefix("gitdir:").trim()
        val gitDirPath = worktreeRoot.resolve(rawPath).normalize()
        val commondirFile = gitDirPath.resolve("commondir")
        return if (Files.isRegularFile(commondirFile)) {
            gitDirPath.resolve(Files.readString(commondirFile).trim()).normalize()
        } else {
            gitDirPath
        }
    }
}
