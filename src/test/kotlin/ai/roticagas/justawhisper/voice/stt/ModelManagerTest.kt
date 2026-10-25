package ai.roticagas.justawhisper.voice.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.security.MessageDigest

class ModelManagerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val content = "fixture whisper model bytes".toByteArray()
    private val realSha256 = MessageDigest.getInstance("SHA-256").digest(content)
        .joinToString("") { "%02x".format(it) }

    private fun fakeDownloader(bytes: ByteArray): (String, java.nio.file.Path, (Long) -> Unit) -> Unit =
        { _, target, progress ->
            Files.write(target, bytes)
            progress(bytes.size.toLong())
        }

    @Test
    fun `good hash installs and installed() returns path`() {
        val dir = tmp.newFolder("models").toPath()
        val spec = ModelSpec("fixture.bin", content.size.toLong(), realSha256)
        val manager = ModelManager(dir, fakeDownloader(content))

        val result = manager.install(spec) {}

        val installedPath = result.getOrThrow()
        assertEquals(dir.resolve("fixture.bin"), installedPath)
        assertTrue(Files.exists(installedPath))
        assertEquals(installedPath, manager.installed(spec))
    }

    @Test
    fun `bad hash fails and leaves no part or model file`() {
        val dir = tmp.newFolder("models").toPath()
        val spec = ModelSpec("fixture.bin", content.size.toLong(), "0".repeat(64))
        val manager = ModelManager(dir, fakeDownloader(content))

        val result = manager.install(spec) {}

        assertTrue(result.isFailure)
        assertNull(manager.installed(spec))
        assertTrue(Files.list(dir).use { it.toList() }.isEmpty())
    }

    @Test
    fun `installed() null when size differs`() {
        val dir = tmp.newFolder("models").toPath()
        val spec = ModelSpec("fixture.bin", content.size.toLong() + 1, realSha256)
        Files.write(dir.resolve("fixture.bin"), content)
        val manager = ModelManager(dir, fakeDownloader(content))

        assertNull(manager.installed(spec))
    }
}
