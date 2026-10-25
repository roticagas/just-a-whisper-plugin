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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import java.io.IOException
import java.nio.file.Files

class WhisperStoreTest : BasePlatformTestCase() {

    private fun whisper(id: String, what: String = "note", timestamp: String = "2026-10-24T18:30:15+07:00") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
        what = what, timestamp = timestamp, who = "roticagas", how = How.TYPED,
    )

    fun testAddUpdateDeleteLifecycle() = runBlocking {
        val root = Files.createTempDirectory("whisper-store-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)

        val attachmentRel = "attachments/w-1-01.png"
        Files.createDirectories(paths.attachmentsDir)
        Files.writeString(paths.resolveAttachment(attachmentRel), "fake-png-bytes")

        val w = whisper("w-1").copy(attachments = listOf(attachmentRel))

        store.add(w)
        assertEquals(listOf(w), store.whispers.value)

        store.update("w-1") { it.copy(what = "updated note") }
        assertEquals("updated note", store.whispers.value.single().what)

        store.delete("w-1")
        assertEquals(emptyList<Whisper>(), store.whispers.value)
        assertFalse(Files.exists(paths.resolveAttachment(attachmentRel)))
    }

    fun testUpdatePreservesOtherRecordsWhenStoreWasNeverExplicitlyReloaded() = runBlocking {
        val root = Files.createTempDirectory("whisper-store-test-lazy-load")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val w1 = whisper("w-1", what = "first")
        val w2 = whisper("w-2", what = "second", timestamp = "2026-10-24T18:31:00+07:00")
        repository.append(w1)
        repository.append(w2)

        val cs = CoroutineScope(SupervisorJob())
        // Deliberately never call store.reload(): this must still be safe.
        val store = WhisperStore(project, cs, repository)

        store.update("w-2") { it.copy(what = "second updated") }

        val onDisk = repository.load().whispers
        assertEquals(listOf(w1, w2.copy(what = "second updated")), onDisk)
    }

    fun testUpdateDoesNothingWhenTheInitialLoadFails() = runBlocking {
        val root = Files.createTempDirectory("whisper-store-test-load-fails")
        val paths = WhisperPaths(root)
        val goodRepo = WhisperRepository(paths) { ExcludeResult.ADDED }
        val w = whisper("w-1")
        goodRepo.append(w)
        val originalBytes = Files.readAllBytes(paths.jsonl)

        val failingRepo = object : WhisperRepository(paths, exclude = { ExcludeResult.ADDED }) {
            override fun load(): JsonlDocument = throw IOException("boom")
        }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, failingRepo)

        store.update("w-1") { it.copy(what = "changed") }

        assertArrayEquals(originalBytes, Files.readAllBytes(paths.jsonl))
    }

    fun testNonIOFailurePropagatesInsteadOfBeingSwallowed() {
        val root = Files.createTempDirectory("whisper-store-test-non-io-failure")
        val paths = WhisperPaths(root)
        val throwingRepo = object : WhisperRepository(paths, exclude = { ExcludeResult.ADDED }) {
            override fun append(w: Whisper) = throw IllegalStateException("boom")
        }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, throwingRepo)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.add(whisper("w-1")) }
        }
    }

    fun testDeleteIgnoresAttachmentPathsThatEscapeWhisperDir() = runBlocking {
        val root = Files.createTempDirectory("whisper-store-test-escape")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val outside = Files.createTempFile("whisper-outside", ".png")

        val w = whisper("w-evil").copy(attachments = listOf("../../../../../../${outside.fileName}"))
        repository.append(w)

        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)

        store.delete("w-evil")

        assertTrue(Files.exists(outside))
        assertEquals(emptyList<Whisper>(), store.whispers.value)
    }
}
