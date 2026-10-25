package ai.roticagas.justawhisper.voice.stt

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class ModelInstallException(message: String) : Exception(message)

/**
 * Installs whisper.cpp ggml models into [dir]. [downloader] writes the bytes at `url` to `target`,
 * reporting bytes written so far via its progress callback; production code passes a real HTTP
 * downloader, tests a fake one.
 */
class ModelManager(
    private val dir: Path,
    private val downloader: (url: String, target: Path, progress: (Long) -> Unit) -> Unit,
) {
    /** The installed model's path, or null if it's missing or its size doesn't match [spec]. */
    fun installed(spec: ModelSpec): Path? {
        val path = dir.resolve(spec.fileName)
        if (!Files.exists(path)) return null
        return if (Files.size(path) == spec.sizeBytes) path else null
    }

    /** Downloads [spec] to `<file>.part`, verifies its SHA-256, then atomically renames it into place. */
    fun install(spec: ModelSpec, progress: (Long) -> Unit): Result<Path> {
        Files.createDirectories(dir)
        val target = dir.resolve(spec.fileName)
        val part = dir.resolve("${spec.fileName}.part")
        return runCatching {
            downloader(spec.url, part, progress)
            val actual = sha256Of(part)
            if (!actual.equals(spec.sha256, ignoreCase = true)) {
                throw ModelInstallException("checksum mismatch for ${spec.fileName}: expected ${spec.sha256}, got $actual")
            }
            Files.move(part, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            target
        }.onFailure {
            Files.deleteIfExists(part)
        }
    }

    private fun sha256Of(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /**
         * Plain-JDK production downloader: streams the URL's bytes to [target], reporting bytes
         * written so far. The caller (Task 26's consent-flow action, wrapped in a
         * `Task.Backgroundable`) adapts `progress` into its own `ProgressIndicator`.
         */
        fun httpDownloader(): (String, Path, (Long) -> Unit) -> Unit = { url, target, progress ->
            URI(url).toURL().openStream().use { input ->
                Files.newOutputStream(target).use { out ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        progress(total)
                    }
                }
            }
        }
    }
}
