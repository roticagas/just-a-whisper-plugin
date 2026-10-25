package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.GitContentSource
import java.nio.file.Path

/** In-memory [GitContentSource] test double: no real git process, every lookup is a map get. */
class FakeGitContentSource(private val repoRoot: Path) : GitContentSource {
    var repoFound: Boolean = true
    var diffCalls: Int = 0
        private set
    private val heads = mutableMapOf<Path, String?>()
    private val contents = mutableMapOf<Pair<String, String>, String>()
    private val diffs = mutableMapOf<String, String?>()
    private val renameMaps = mutableMapOf<String, Map<String, String>?>()

    fun setHead(rev: String?) {
        heads[repoRoot] = rev
    }

    fun setContent(rev: String, relPath: String, text: String) {
        contents[rev to relPath] = text
    }

    fun setDiff(base: String, current: String, path: String, diff: String?) {
        diffs["$base|$current|$path"] = diff
    }

    fun setRenames(base: String, current: String, renames: Map<String, String>?) {
        renameMaps["$base|$current"] = renames
    }

    override fun repoRootFor(file: Path): Path? = if (repoFound) repoRoot else null
    override fun head(repoRoot: Path): String? = heads[repoRoot]
    override fun fileAt(repoRoot: Path, rev: String, relPath: String): String? = contents[rev to relPath]

    override fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String? {
        diffCalls++
        return diffs["$base|$current|${renamedTo ?: relPath}"]
    }

    override fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? =
        renameMaps["$base|$current"]
}
