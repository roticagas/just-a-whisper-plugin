package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.io.IOException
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

            val isDuplicate = store.whispers.value.any {
                it.kind == WhisperKind.SYSTEM && it.what == what &&
                    Duration.between(it.instant, now) <= DUPLICATE_WINDOW
            }
            if (!isDuplicate) {
                val lastHuman = store.whispers.value.lastOrNull { it.kind == WhisperKind.HUMAN }
                val why = WhyGuesser.forSystem(find, lastHuman, previousFind, now)
                val target = CaptureTarget(
                    where = find.path?.let { path ->
                        Where(filePath = path, originalLine = find.line1 ?: 1, lineContentSnapshot = "")
                    },
                    document = null,
                    line1 = find.line1,
                )
                captureService.captureSystem(what, find.how, why, target)
            }
        } catch (e: IOException) {
            // Best-effort: one failed system whisper must not kill the finds collector.
        } finally {
            previousFind = find
        }
    }

    companion object {
        private val DUPLICATE_WINDOW: Duration = Duration.ofMinutes(2)
    }
}
