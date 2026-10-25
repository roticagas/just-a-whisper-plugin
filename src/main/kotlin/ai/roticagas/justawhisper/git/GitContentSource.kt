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

private val SAFE_REVISION = Regex("^[0-9a-fA-F]{4,64}$")

/**
 * True only for a string safe to hand a git command as a revision: a plain hex SHA (abbreviated
 * or full), never anything starting with `-` (an option) or containing shell/argument-separator
 * characters. `base`/`current`/`rev` ultimately come from a whisper record's `baseCommit`, which
 * an external writer — or a corrupted/hand-edited `whispers.jsonl` — controls; `git diff
 * --output=/some/path <rev> <rev>` is a real way to make git truncate or create an arbitrary
 * file; `-M` and other real git options follow the same shape (Phase 5 review C1).
 */
fun isSafeRevision(rev: String): Boolean = SAFE_REVISION.matches(rev)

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
