package ai.roticagas.justawhisper.git

import java.nio.file.Path

/** Every call returns null on any git failure (unknown revision, shallow clone, etc.) and never throws. */
interface GitContentSource {
    fun repoRootFor(file: Path): Path?
    fun head(repoRoot: Path): String?

    /** Decoded content, with `\r\n` normalized to `\n`. */
    fun fileAt(repoRoot: Path, rev: String, relPath: String): String?
    fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String?
    fun renames(repoRoot: Path, base: String, current: String): Map<String, String>?
}

/** Parses `git diff --name-status -M` output, keeping only the `R<score>\told\tnew` rename lines. */
fun parseNameStatus(output: String): Map<String, String> {
    val renameLine = Regex("""^R\d+\t([^\t]+)\t(.+)$""")
    val renames = mutableMapOf<String, String>()
    output.lineSequence().forEach { line ->
        val m = renameLine.find(line) ?: return@forEach
        renames[m.groupValues[1]] = m.groupValues[2]
    }
    return renames
}
