package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.capture.ImageFormat
import ai.roticagas.justawhisper.capture.PendingImage
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.FileImageOutputStream

class AttachmentStore(val paths: WhisperPaths) {
    fun save(whisperId: String, images: List<PendingImage>): List<String> {
        if (images.isEmpty()) return emptyList()
        Files.createDirectories(paths.attachmentsDir)
        return images.mapIndexed { index, pending ->
            val rel = "attachments/%s-%02d.%s".format(whisperId, index + 1, pending.format.ext)
            writeImage(pending, paths.resolveAttachment(rel).toFile())
            rel
        }
    }

    private fun writeImage(pending: PendingImage, file: File) {
        when (pending.format) {
            ImageFormat.PNG -> ImageIO.write(pending.image, "png", file)
            ImageFormat.JPEG -> writeJpeg(pending.image, file)
        }
    }

    private fun writeJpeg(image: BufferedImage, file: File) {
        val rgbImage = if (image.colorModel.hasAlpha()) {
            val converted = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
            val g = converted.createGraphics()
            g.drawImage(image, 0, 0, Color.WHITE, null)
            g.dispose()
            converted
        } else {
            image
        }

        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        val param = writer.defaultWriteParam.apply {
            if (canWriteCompressed()) {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = 0.9f
            }
        }
        FileImageOutputStream(file).use { output ->
            writer.output = output
            writer.write(null, IIOImage(rgbImage, null, null), param)
        }
        writer.dispose()
    }
}
