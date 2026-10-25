package ai.roticagas.justawhisper.git

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import git4idea.commands.Git
import git4idea.commands.GitCommand
import git4idea.commands.GitLineHandler
import git4idea.repo.GitRepositoryManager
import git4idea.util.GitFileUtils
import kotlinx.coroutines.CancellationException
import java.nio.file.Path

class Git4IdeaContentSource(private val project: Project) : GitContentSource {
    override fun repoRootFor(file: Path): Path? {
        val vf = LocalFileSystem.getInstance().findFileByNioFile(file) ?: return null
        val repo = GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(vf) ?: return null
        return repo.root.toNioPath()
    }

    override fun head(repoRoot: Path): String? {
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val repo = GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(root) ?: return null
        return repo.currentRevision
    }

    override fun fileAt(repoRoot: Path, rev: String, relPath: String): String? {
        if (!isSafeRevision(rev)) return null
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val bytes = try {
            GitFileUtils.getFileContent(project, root, rev, relPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The interface contract is "never throws" (every caller treats null as the uniform
            // signal to fall back to the snapshot matcher) — VcsException is the documented
            // failure, but an unreadable repo can surface other I/O exceptions too.
            return null
        }
        val charset = root.findFileByRelativePath(relPath)?.charset ?: Charsets.UTF_8
        return String(bytes, charset).replace("\r\n", "\n")
    }

    override fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String? {
        if (!isSafeRevision(base) || !isSafeRevision(current)) return null
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val handler = GitLineHandler(project, root, GitCommand.DIFF)
        handler.setSilent(true)
        // -M follows a rename across the diff itself, matching the separate `renames()` lookup
        // this source's own HunkCache.table() consults (Phase 5 review I2) — without it, a
        // committed `git mv` reads as a full delete + full add whenever the user's own
        // diff.renames config isn't already on.
        handler.addParameters("-M", "-U0", "--no-color", "--no-ext-diff", base, current)
        handler.endOptions()
        handler.addParameters(relPath)
        if (renamedTo != null) handler.addParameters(renamedTo)
        val result = Git.getInstance().runCommand(handler)
        if (!result.success()) return null
        return result.output.joinToString("\n")
    }

    override fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? {
        if (!isSafeRevision(base) || !isSafeRevision(current)) return null
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val handler = GitLineHandler(project, root, GitCommand.DIFF)
        handler.setSilent(true)
        handler.addParameters("--name-status", "-M", base, current)
        handler.endOptions()
        val result = Git.getInstance().runCommand(handler)
        if (!result.success()) return null
        return parseNameStatus(result.output.joinToString("\n"))
    }
}
