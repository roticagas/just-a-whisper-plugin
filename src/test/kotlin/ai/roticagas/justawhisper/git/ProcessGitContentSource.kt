package ai.roticagas.justawhisper.git

import java.io.File
import java.nio.file.Path

/** Test-only [GitContentSource] over the real `git` CLI — exercises the exact output this plugin parses. */
class ProcessGitContentSource : GitContentSource {
    override fun repoRootFor(file: Path): Path? {
        val dir = if (file.toFile().isDirectory) file else file.parent ?: return null
        return runGit(dir, "rev-parse", "--show-toplevel")?.trim()?.let(Path::of)
    }

    override fun head(repoRoot: Path): String? = runGit(repoRoot, "rev-parse", "HEAD")?.trim()

    override fun fileAt(repoRoot: Path, rev: String, relPath: String): String? =
        runGit(repoRoot, "show", "$rev:$relPath")?.replace("\r\n", "\n")

    override fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String? {
        val args = mutableListOf("diff", "-U0", "--no-color", "--no-ext-diff", base, current, "--", relPath)
        if (renamedTo != null) args.add(renamedTo)
        return runGit(repoRoot, *args.toTypedArray())
    }

    override fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? =
        runGit(repoRoot, "diff", "--name-status", "-M", base, current)?.let(::parseNameStatus)

    private fun runGit(cwd: Path, vararg args: String): String? {
        val process = try {
            ProcessBuilder(listOf("git") + args).directory(cwd.toFile()).start()
        } catch (e: java.io.IOException) {
            return null
        }
        val output = process.inputStream.readBytes()
        process.errorStream.readBytes()
        val exit = process.waitFor()
        return if (exit == 0) String(output, Charsets.UTF_8) else null
    }
}

internal fun runGitCommand(cwd: File, vararg args: String) {
    val process = ProcessBuilder(listOf("git") + args).directory(cwd).start()
    val exit = process.waitFor()
    check(exit == 0) { "git ${args.joinToString(" ")} failed in $cwd" }
}
