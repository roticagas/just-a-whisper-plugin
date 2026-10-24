package ai.roticagas.justawhisper.capture

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vcs.VcsException
import git4idea.config.GitConfigUtil
import git4idea.repo.GitRepositoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Service(Service.Level.PROJECT)
class WhoProvider(private val project: Project, private val cs: CoroutineScope) {
    @Volatile
    private var cached: String? = null

    suspend fun who(): String {
        cached?.let { return it }
        val resolved = withContext(Dispatchers.IO) { gitUserName() } ?: System.getProperty("user.name") ?: "unknown"
        cached = resolved
        return resolved
    }

    private fun gitUserName(): String? {
        val projectDir = project.guessProjectDir() ?: return null
        val root = GitRepositoryManager.getInstance(project).getRepositoryForFileQuick(projectDir)?.root ?: return null
        return try {
            GitConfigUtil.getValue(project, root, "user.name")
        } catch (e: VcsException) {
            null
        }
    }

    companion object {
        fun getInstance(project: Project): WhoProvider = project.service()
    }
}
