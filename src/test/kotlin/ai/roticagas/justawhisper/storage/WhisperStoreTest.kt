package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

class WhisperStoreTest : BasePlatformTestCase() {
    fun testAddUpdateDeleteLifecycle() = runBlocking {
        val root = Files.createTempDirectory("whisper-store-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)

        val attachmentRel = "attachments/w-1-01.png"
        Files.createDirectories(paths.attachmentsDir)
        Files.writeString(paths.resolveAttachment(attachmentRel), "fake-png-bytes")

        val w = Whisper(
            id = "w-1", kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
            what = "note", timestamp = "2026-10-24T18:30:15+07:00", who = "roticagas", how = How.TYPED,
            attachments = listOf(attachmentRel),
        )

        store.add(w)
        assertEquals(listOf(w), store.whispers.value)

        store.update("w-1") { it.copy(what = "updated note") }
        assertEquals("updated note", store.whispers.value.single().what)

        store.delete("w-1")
        assertEquals(emptyList<Whisper>(), store.whispers.value)
        assertFalse(Files.exists(paths.resolveAttachment(attachmentRel)))
    }
}
