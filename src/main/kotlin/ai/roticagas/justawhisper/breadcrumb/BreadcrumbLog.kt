package ai.roticagas.justawhisper.breadcrumb

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.time.Clock
import java.time.Duration

@Service(Service.Level.PROJECT)
class BreadcrumbLog(private val project: Project, private val cs: CoroutineScope) {
    private val buffer = BreadcrumbBuffer(Clock.systemUTC())

    private val _finds = MutableSharedFlow<Breadcrumb.FindPerformed>(extraBufferCapacity = 16)
    val finds: SharedFlow<Breadcrumb.FindPerformed> = _finds.asSharedFlow()

    fun record(b: Breadcrumb) {
        buffer.record(b)
        if (b is Breadcrumb.FindPerformed) {
            _finds.tryEmit(b)
        }
    }

    fun recent(within: Duration): List<Breadcrumb> = buffer.recent(within)

    companion object {
        fun getInstance(project: Project): BreadcrumbLog = project.service()
    }
}
