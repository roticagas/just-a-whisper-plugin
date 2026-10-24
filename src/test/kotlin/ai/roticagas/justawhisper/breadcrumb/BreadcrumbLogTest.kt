package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.time.Instant

class BreadcrumbLogTest : BasePlatformTestCase() {
    fun testFindsFlowEmitsFindPerformedOnly() = runBlocking {
        val log = BreadcrumbLog.getInstance(project)
        val collected = mutableListOf<Breadcrumb.FindPerformed>()

        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            log.finds.collect { collected.add(it) }
        }

        log.record(Breadcrumb.CaretMoved(Instant.now(), "a.kt", 1))
        log.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_USAGES, "foo", null, null))
        log.record(Breadcrumb.FileSwitched(Instant.now(), null, null, "b.kt"))

        yield()
        job.cancel()

        assertEquals(1, collected.size)
        assertEquals("foo", collected.single().query)
    }
}
