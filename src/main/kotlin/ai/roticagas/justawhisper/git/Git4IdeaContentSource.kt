package ai.roticagas.justawhisper.git

import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.VcsException
import com.intellij.openapi.vfs.LocalFileSystem
import git4idea.commands.Git
import git4idea.commands.GitCommand
import git4idea.commands.GitLineHandler
import git4idea.repo.GitRepositoryManager
import git4idea.util.GitFileUtils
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
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val bytes = try {
            GitFileUtils.getFileContent(project, root, rev, relPath)
        } catch (e: VcsException) {
            return null
        }
        val charset = root.findFileByRelativePath(relPath)?.charset ?: Charsets.UTF_8
        return String(bytes, charset).replace("\r\n", "\n")
    }

    override fun diff(repoRoot: Path, base: String, current: String, relPath: String, renamedTo: String?): String? {
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val handler = GitLineHandler(project, root, GitCommand.DIFF)
        handler.setSilent(true)
        handler.addParameters("-U0", "--no-color", "--no-ext-diff", base, current)
        handler.endOptions()
        handler.addParameters(relPath)
        if (renamedTo != null) handler.addParameters(renamedTo)
        val result = Git.getInstance().runCommand(handler)
        if (!result.success()) return null
        return result.output.joinToString("\n")
    }

    override fun renames(repoRoot: Path, base: String, current: String): Map<String, String>? {
        val root = LocalFileSystem.getInstance().findFileByNioFile(repoRoot) ?: return null
        val handler = GitLineHandler(project, root, GitCommand.DIFF)
        handler.setSilent(true)
        handler.addParameters("--name-status", "-M", base, current)
        val result = Git.getInstance().runCommand(handler)
        if (!result.success()) return null
        return parseNameStatus(result.output.joinToString("\n"))
    }
}
