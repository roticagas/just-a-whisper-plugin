package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

@Service(Service.Level.PROJECT)
class SystemWhisperGenerator(
    private val project: Project,
    private val cs: CoroutineScope,
    private val breadcrumbLog: BreadcrumbLog,
    private val store: WhisperStore,
    private val captureService: WhisperCaptureService,
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, BreadcrumbLog.getInstance(project), WhisperStore.getInstance(project), project.service(),
    )

    private var previousFind: Breadcrumb.FindPerformed? = null

    fun start() {
        // UNDISPATCHED so the flow subscription is registered synchronously before this call
        // returns, instead of whenever the scope's dispatcher gets around to it — otherwise a
        // find recorded right after start() can race the subscription and be missed.
        cs.launch(start = CoroutineStart.UNDISPATCHED) {
            breadcrumbLog.finds.collect { find -> handle(find) }
        }
    }

    private suspend fun handle(find: Breadcrumb.FindPerformed) {
        try {
            val what = WhyGuesser.whatFor(find)
            val now = Instant.now()

            val isDuplicate = store.whispers.value.any { w ->
                w.kind == WhisperKind.SYSTEM && w.what == what && isWithin(w, now)
            }
            if (!isDuplicate) {
                val lastHuman = store.whispers.value.lastOrNull { it.kind == WhisperKind.HUMAN }
                val why = WhyGuesser.forSystem(find, lastHuman, previousFind, now)
                val line1 = find.line1 ?: 1
                var fileText: String? = null
                val target = if (find.path != null) {
                    val basePath = project.basePath
                    val doc: Document? = basePath?.let {
                        LocalFileSystem.getInstance().findFileByPath("$it/${find.path}")
                    }?.let { FileDocumentManager.getInstance().getCachedDocument(it) }
                    fileText = if (doc != null) {
                        ReadAction.compute<String, Throwable> { doc.text }
                    } else {
                        basePath?.let { AnchorService.currentTextFor(project)(Path.of(it).resolve(find.path)) }
                    }
                    val snapshot = fileText?.lines()?.getOrNull(line1 - 1) ?: ""
                    CaptureTarget(
                        where = Where(filePath = find.path, originalLine = line1, lineContentSnapshot = snapshot),
                        document = doc,
                        line1 = find.line1,
                    )
                } else {
                    CaptureTarget(where = null, document = null, line1 = find.line1)
                }
                captureService.captureSystem(what, find.how, why, target, fileText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort: one failed system whisper (e.g. a hand-edited, unparseable `when` on
            // some other whisper, or an IO failure) must not kill the finds collector forever.
            thisLogger().warn("Failed to generate a system whisper for find: ${find.query}", e)
        } finally {
            previousFind = find
        }
    }

    private fun isWithin(w: Whisper, now: Instant): Boolean =
        runCatching { Duration.between(w.instant, now) <= DUPLICATE_WINDOW }.getOrDefault(false)

    companion object {
        private val DUPLICATE_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
