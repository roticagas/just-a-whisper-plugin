package ai.roticagas.justawhisper.startup

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.breadcrumb.EditorBreadcrumbListener
import ai.roticagas.justawhisper.editor.WhisperInlayManager
import ai.roticagas.justawhisper.git.GitExclude
import ai.roticagas.justawhisper.storage.ExternalChangeWatcher
import ai.roticagas.justawhisper.storage.FormatGuideWriter
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperStore
import ai.roticagas.justawhisper.system.SystemWhisperGenerator
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

class WhisperStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        WhisperStore.getInstance(project).reload()

        // Never parent a Disposable to the Project itself; BreadcrumbLog (a project service) is
        // disposed at the same point in the project's lifecycle, without that anti-pattern.
        EditorFactory.getInstance().eventMulticaster.addCaretListener(
            EditorBreadcrumbListener(project), BreadcrumbLog.getInstance(project),
        )
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(
            project.service<AnchorService>(), BreadcrumbLog.getInstance(project),
        )
        project.service<SystemWhisperGenerator>().start()
        project.service<WhisperInlayManager>().start()
        project.service<ExternalChangeWatcher>().start()

        val basePath = project.basePath ?: return
        val root = Path.of(basePath)
        val whisperDir = root.resolve(".whisper")
        withContext(Dispatchers.IO) {
            if (Files.exists(whisperDir)) {
                runCatching { GitExclude.ensureExcluded(root) }
                runCatching { FormatGuideWriter(WhisperPaths(root)).ensure() }
            }
        }
    }
}
