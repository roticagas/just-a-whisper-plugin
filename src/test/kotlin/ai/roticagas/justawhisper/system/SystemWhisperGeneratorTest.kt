package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.capture.WhoProvider
import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.Instant

private suspend fun awaitUntil(timeoutMs: Long = 2000, check: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!check()) {
        if (System.currentTimeMillis() > deadline) error("Timed out waiting for condition")
        delay(10)
    }
}

class SystemWhisperGeneratorTest : BasePlatformTestCase() {
    fun testFindCreatesSystemWhisperAndDedupsWithinTwoMinutes() = runBlocking {
        val root = Files.createTempDirectory("system-whisper-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        val breadcrumbLog = BreadcrumbLog.getInstance(project)
        val captureService = WhisperCaptureService(
            project, cs, store, project.service(), WhoProvider.getInstance(project), null, breadcrumbLog,
        )
        val generator = SystemWhisperGenerator(project, cs, breadcrumbLog, store, captureService)
        generator.start()

        breadcrumbLog.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_USAGES, "docNo", null, null))
        awaitUntil { store.whispers.value.size == 1 }

        val first = store.whispers.value.single()
        assertEquals(WhisperKind.SYSTEM, first.kind)
        assertEquals("Find Usages: `docNo`", first.what)
        assertEquals(How.FIND_USAGES, first.how)

        // Emitting the same query again (well within the 2-minute dedup window) adds nothing.
        breadcrumbLog.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_USAGES, "docNo", null, null))
        delay(200)
        assertEquals(1, store.whispers.value.size)

        // A different query adds one more.
        breadcrumbLog.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_TEXT, "TokenService", null, null))
        awaitUntil { store.whispers.value.size == 2 }
    }

    fun testFindWithFilePathCapturesLineSnapshot() = runBlocking {
        val basePath = project.basePath ?: return@runBlocking
        val file = java.nio.file.Path.of(basePath).resolve("Sample.kt")
        Files.createDirectories(file.parent)
        Files.writeString(file, "package demo\nval targetLine = 42\nval end = true\n")

        val root = Files.createTempDirectory("system-whisper-snapshot-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        val breadcrumbLog = BreadcrumbLog.getInstance(project)
        val captureService = WhisperCaptureService(
            project, cs, store, project.service(), WhoProvider.getInstance(project), null, breadcrumbLog,
        )
        val generator = SystemWhisperGenerator(project, cs, breadcrumbLog, store, captureService)
        generator.start()

        breadcrumbLog.record(Breadcrumb.FindPerformed(Instant.now(), How.FIND_TEXT, "targetLine", "Sample.kt", 2))
        awaitUntil { store.whispers.value.size == 1 }

        val w = store.whispers.value.single()
        assertEquals("Sample.kt", w.where?.filePath)
        assertEquals(2, w.where?.originalLine)
        assertEquals("val targetLine = 42", w.where?.lineContentSnapshot)
    }
}
