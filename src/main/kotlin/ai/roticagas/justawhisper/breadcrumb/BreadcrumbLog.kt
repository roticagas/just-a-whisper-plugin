package ai.roticagas.justawhisper.breadcrumb

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration

@Service(Service.Level.PROJECT)
class BreadcrumbLog(private val project: Project, private val cs: CoroutineScope) : Disposable {
    private val buffer = BreadcrumbBuffer(Clock.systemUTC())

    private val _finds = MutableSharedFlow<Breadcrumb.FindPerformed>(extraBufferCapacity = 16)
    val finds: SharedFlow<Breadcrumb.FindPerformed> = _finds.asSharedFlow()

    val pendingFind: PendingFindTracker = PendingFindTracker(Clock.systemUTC()) { record(it) }

    init {
        cs.launch {
            while (true) {
                delay(TICK_INTERVAL_MS)
                pendingFind.tick()
            }
        }
    }

    fun record(b: Breadcrumb) {
        buffer.record(b)
        if (b is Breadcrumb.FindPerformed) {
            _finds.tryEmit(b)
        }
    }

    fun recent(within: Duration): List<Breadcrumb> = buffer.recent(within)

    // A project service is never itself disposed early, so this just gives other components
    // (e.g. the application-wide caret listener) a project-scoped Disposable that isn't the
    // Project itself — the platform's own "don't use Project as a parent Disposable" guidance.
    override fun dispose() {}

    companion object {
        private const val TICK_INTERVAL_MS = 10_000L

        fun getInstance(project: Project): BreadcrumbLog = project.service()
    }
}
