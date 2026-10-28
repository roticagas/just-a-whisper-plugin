package ai.roticagas.justawhisper.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class FormatGuideWriterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun paths(): WhisperPaths {
        val root = tmp.newFolder("project").toPath()
        Files.createDirectories(root.resolve(".whisper"))
        return WhisperPaths(root)
    }

    @Test
    fun `writes when missing`() {
        val paths = paths()
        val writer = FormatGuideWriter(paths)

        val wrote = writer.ensure()

        assertTrue(wrote)
        val content = Files.readString(paths.dir.resolve("FORMAT.md"))
        assertTrue(content.startsWith("<!-- whisper-format v2 -->"))
    }

    @Test
    fun `rewrites when version header differs`() {
        val paths = paths()
        val target = paths.dir.resolve("FORMAT.md")
        Files.writeString(target, "<!-- whisper-format v0 -->\nold content\n")

        val wrote = FormatGuideWriter(paths).ensure()

        assertTrue(wrote)
        assertTrue(Files.readString(target).startsWith("<!-- whisper-format v2 -->"))
    }

    @Test
    fun `rewrites an existing v1 guide with the v2 one that documents block anchors`() {
        val paths = paths()
        val target = paths.dir.resolve("FORMAT.md")
        Files.writeString(target, "<!-- whisper-format v1 -->\n# Just A Whisper — note format (v1)\nold v1 body\n")

        val wrote = FormatGuideWriter(paths).ensure()

        assertTrue(wrote)
        val content = Files.readString(target)
        assertTrue(content.startsWith("<!-- whisper-format v2 -->"))
        assertTrue(content.contains("`\"block\"`"))
        assertTrue(content.contains("endLineContentSnapshot"))
        assertFalse(content.contains("old v1 body"))
    }

    @Test
    fun `leaves a current file untouched`() {
        val paths = paths()
        FormatGuideWriter(paths).ensure()
        val target = paths.dir.resolve("FORMAT.md")
        val mtimeBefore = Files.getLastModifiedTime(target)
        Thread.sleep(50)

        val wrote = FormatGuideWriter(paths).ensure()

        assertFalse(wrote)
        assertEquals(mtimeBefore, Files.getLastModifiedTime(target))
    }

    @Test
    fun `does nothing when 'whisper' does not exist`() {
        val root = tmp.newFolder("bare-project").toPath() // no .whisper/ created
        val paths = WhisperPaths(root)

        val wrote = FormatGuideWriter(paths).ensure()

        assertFalse(wrote)
        assertFalse(Files.exists(paths.dir))
    }
}
