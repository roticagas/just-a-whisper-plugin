package ai.roticagas.justawhisper.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WhisperPathsTest {
    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun `resolveAttachment accepts a normal attachment path`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val resolved = paths.resolveAttachment("attachments/w-1-01.png")
        assertEquals(paths.dir.resolve("attachments/w-1-01.png"), resolved)
    }

    @Test
    fun `resolveAttachment rejects a path that escapes dot-whisper`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        assertThrows(IllegalArgumentException::class.java) {
            paths.resolveAttachment("../../outside.png")
        }
    }

    @Test
    fun `resolveAttachment rejects an absolute path`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        assertThrows(IllegalArgumentException::class.java) {
            paths.resolveAttachment("/etc/passwd")
        }
    }
}
