package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.capture.ImageFormat
import ai.roticagas.justawhisper.capture.ImageInputs
import ai.roticagas.justawhisper.capture.PendingImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.RandomAccessFile
import java.nio.file.Files

class AttachmentStoreTest {
    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun `downscale 5120x1000 gives 2560x500`() {
        val img = BufferedImage(5120, 1000, BufferedImage.TYPE_INT_ARGB)
        val scaled = ImageInputs.downscale(img)
        assertEquals(2560, scaled.width)
        assertEquals(500, scaled.height)
    }

    @Test
    fun `downscale 800x600 returns same instance`() {
        val img = BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB)
        assertSame(img, ImageInputs.downscale(img))
    }

    @Test
    fun `save names files sequentially from 01 with format ext`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val store = AttachmentStore(paths)
        val images = listOf(
            PendingImage(BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), ImageFormat.PNG),
            PendingImage(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), ImageFormat.JPEG),
        )

        val saved = store.save("w-1", images)

        assertEquals(listOf("attachments/w-1-01.png", "attachments/w-1-02.jpg"), saved)
        saved.forEach { assertTrue(Files.exists(paths.resolveAttachment(it))) }
    }

    @Test
    fun `save with empty list creates no attachments dir`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val store = AttachmentStore(paths)

        val saved = store.save("w-1", emptyList())

        assertEquals(emptyList<String>(), saved)
        assertFalse(Files.exists(paths.attachmentsDir))
    }

    @Test
    fun `fromFile rejects txt and oversize`() {
        val txtFile = tmp.newFile("note.txt").toPath()
        Files.writeString(txtFile, "hello")
        assertTrue(ImageInputs.fromFile(txtFile).isFailure)

        val bigFile = tmp.newFile("big.png").toPath()
        RandomAccessFile(bigFile.toFile(), "rw").use { it.setLength(21L * 1024 * 1024) }
        assertTrue(ImageInputs.fromFile(bigFile).isFailure)
    }
}
