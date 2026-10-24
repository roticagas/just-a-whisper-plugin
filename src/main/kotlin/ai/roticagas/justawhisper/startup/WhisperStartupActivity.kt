package ai.roticagas.justawhisper.startup

import ai.roticagas.justawhisper.git.GitExclude
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

class WhisperStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        WhisperStore.getInstance(project).reload()

        val basePath = project.basePath ?: return
        val root = Path.of(basePath)
        val whisperDir = root.resolve(".whisper")
        withContext(Dispatchers.IO) {
            if (Files.exists(whisperDir)) {
                runCatching { GitExclude.ensureExcluded(root) }
            }
        }
    }
}
