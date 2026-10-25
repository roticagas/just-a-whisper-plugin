package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.capture.WhoProvider
import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files

class TimelineViewModelTest : BasePlatformTestCase() {

    private fun newStore(): WhisperStore {
        val root = Files.createTempDirectory("timeline-vm-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
    }

    private fun failingStore(): WhisperStore {
        val root = Files.createTempDirectory("timeline-vm-test-fail")
        val paths = WhisperPaths(root)
        val failingRepository = object : WhisperRepository(paths, exclude = { ExcludeResult.ADDED }) {
            override fun append(w: Whisper) = throw IOException("boom")
        }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), failingRepository)
    }

    private fun viewModel(store: WhisperStore): TimelineViewModel {
        val cs = CoroutineScope(SupervisorJob())
        val captureService = WhisperCaptureService(
            project, cs, store, project.service(), WhoProvider.getInstance(project), null,
            BreadcrumbLog.getInstance(project),
        )
        return TimelineViewModel(project, cs, store, project.service<AnchorService>(), captureService)
    }

    fun testRevealStaysPendingUntilConsumed() {
        val vm = viewModel(newStore())
        assertNull(vm.reveal.value)

        vm.reveal("w-1")

        assertEquals("w-1", vm.reveal.value)
        vm.consumeReveal()
        assertNull(vm.reveal.value)
    }

    fun testSubmitFloatingReportsSuccessAndDoesNotClearOnFailureCaller() = runBlocking {
        val vm = viewModel(newStore())
        var result: Boolean? = null

        vm.submitFloating("hello") { success -> result = success }

        withTimeout(2000) { while (result == null) delay(10) }
        assertEquals(true, result)
    }

    fun testSubmitFloatingReportsFailure() = runBlocking {
        val vm = viewModel(failingStore())
        var result: Boolean? = null

        vm.submitFloating("hello") { success -> result = success }

        withTimeout(2000) { while (result == null) delay(10) }
        assertEquals(false, result)
    }

    fun testSubmitFloatingBlankReportsFailureSynchronously() {
        val vm = viewModel(newStore())
        var result: Boolean? = null

        vm.submitFloating("   ") { success -> result = success }

        assertEquals(false, result)
    }
}
