package ai.roticagas.justawhisper.capture

import com.intellij.openapi.ide.CopyPasteManager
import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

enum class ImageFormat(val ext: String) {
    PNG("png"),
    JPEG("jpg"),
}

data class PendingImage(val image: BufferedImage, val format: ImageFormat)

object ImageLimits {
    const val MAX_PER_WHISPER = 5
    const val MAX_SIDE = 2560
    const val MAX_SOURCE_BYTES = 20L * 1024 * 1024
}

object ImageInputs {
    private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "bmp")

    fun fromClipboard(): PendingImage? {
        val contents = CopyPasteManager.getInstance().contents ?: return null

        if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val raw = contents.getTransferData(DataFlavor.imageFlavor) as? Image ?: return null
            return PendingImage(downscale(toBufferedImage(raw)), ImageFormat.PNG)
        }

        if (contents.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            val files = contents.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
            val first = files?.firstOrNull() ?: return null
            val decoded = ImageIO.read(first) ?: return null
            return PendingImage(downscale(decoded), ImageFormat.PNG)
        }

        return null
    }

    fun fromFile(path: Path): Result<PendingImage> {
        if (!Files.isRegularFile(path)) {
            return Result.failure(IllegalArgumentException("File not found: $path"))
        }
        if (Files.size(path) > ImageLimits.MAX_SOURCE_BYTES) {
            return Result.failure(IllegalArgumentException("Image is larger than 20 MB: $path"))
        }
        val ext = path.fileName.toString().substringAfterLast('.', "").lowercase()
        if (ext !in SUPPORTED_EXTENSIONS) {
            return Result.failure(IllegalArgumentException("Unsupported image type: .$ext"))
        }
        val format = if (ext == "jpg" || ext == "jpeg") ImageFormat.JPEG else ImageFormat.PNG
        val decoded = runCatching { ImageIO.read(path.toFile()) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Could not decode image: $path"))
        return Result.success(PendingImage(downscale(decoded), format))
    }

    fun downscale(img: BufferedImage, maxSide: Int = ImageLimits.MAX_SIDE): BufferedImage {
        val longestSide = maxOf(img.width, img.height)
        if (longestSide <= maxSide) return img

        val scale = maxSide.toDouble() / longestSide
        val newWidth = (img.width * scale).toInt().coerceAtLeast(1)
        val newHeight = (img.height * scale).toInt().coerceAtLeast(1)

        val result = BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_ARGB)
        val g = result.createGraphics()
        g.drawImage(img, 0, 0, newWidth, newHeight, null)
        g.dispose()
        return result
    }

    private fun toBufferedImage(img: Image): BufferedImage {
        if (img is BufferedImage) return img
        val result = BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_ARGB)
        val g = result.createGraphics()
        g.drawImage(img, 0, 0, null)
        g.dispose()
        return result
    }
}
