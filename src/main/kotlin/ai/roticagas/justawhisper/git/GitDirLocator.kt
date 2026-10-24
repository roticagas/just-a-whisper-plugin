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
                Files.isRegularFile(gitPath) -> {
                    // A `.git` file is authoritative at this level: if its content doesn't name a
                    // real gitdir, real git would refuse here too, not keep searching further up.
                    val commonDir = resolveCommonDir(dir, gitPath) ?: return null
                    return GitLayout(worktreeRoot = dir, commonDir = commonDir)
                }
            }
            dir = dir.parent
        }
        return null
    }

    private fun resolveCommonDir(worktreeRoot: Path, gitFile: Path): Path? {
        val content = Files.readString(gitFile).trim()
        if (!content.startsWith("gitdir:")) return null
        val rawPath = content.removePrefix("gitdir:").trim()
        if (rawPath.isEmpty()) return null
        val gitDirPath = worktreeRoot.resolve(rawPath).normalize()
        if (!Files.isDirectory(gitDirPath)) return null
        val commondirFile = gitDirPath.resolve("commondir")
        if (!Files.isRegularFile(commondirFile)) return gitDirPath
        val resolved = gitDirPath.resolve(Files.readString(commondirFile).trim()).normalize()
        return if (Files.isDirectory(resolved)) resolved else gitDirPath
    }
}
