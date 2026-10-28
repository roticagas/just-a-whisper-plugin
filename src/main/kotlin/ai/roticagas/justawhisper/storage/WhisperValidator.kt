package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * D25: a decoded line becomes [ai.roticagas.justawhisper.storage.JsonlEntry.Parsed] only if it
 * passes these checks (duplicate-`id` detection is stateful across the whole file, so it lives in
 * [WhisperJsonl.decode], not here). Everything else — malformed from an AI writer, hand-edited,
 * mid-crash — becomes [ai.roticagas.justawhisper.storage.JsonlEntry.Raw]: preserved, never shown.
 */
object WhisperValidator {
    private val ID_PATTERN = Regex("""^[A-Za-z0-9._-]{1,64}$""")
    private val ATTACHMENT_PATTERN = Regex("""^attachments/[A-Za-z0-9._-]+\.(png|jpg|jpeg|gif|bmp)$""")

    fun isValid(w: Whisper): Boolean {
        if (!ID_PATTERN.matches(w.id)) return false
        if (w.what.isBlank() || w.who.isBlank()) return false
        if (!isParsableTimestamp(w.timestamp)) return false
        if (w.kind != WhisperKind.MACHINE && w.how == null) return false
        if (!isValidAnchor(w)) return false
        if (w.attachments.any { !ATTACHMENT_PATTERN.matches(it) }) return false
        return true
    }

    private fun isValidAnchor(w: Whisper): Boolean = when (w.anchorType) {
        AnchorType.POINT -> {
            val where = w.where ?: return false
            where.originalLine >= 1 &&
                (where.baseLine == null || where.baseLine >= 1) &&
                isValidRelativeFilePath(where.filePath)
        }
        AnchorType.BLOCK -> {
            val where = w.where ?: return false
            where.originalLine >= 1 &&
                where.endLine != null && where.endLine >= where.originalLine &&
                (where.baseLine == null || where.baseLine >= 1) &&
                (where.baseEndLine == null || where.baseEndLine >= 1) &&
                where.endLineContentSnapshot != null &&
                isValidRelativeFilePath(where.filePath)
        }
        AnchorType.FLOATING -> w.where == null
    }

    private fun isValidRelativeFilePath(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.startsWith("/")) return false
        if (path.contains('\\')) return false // rejects \Windows\..., ..\..\x, and \\host\share UNC paths
        if (path.contains(':')) return false // rejects drive letters (C:/x) anywhere in the path
        val segments = path.split("/")
        if (segments.any { it == ".." || it.isEmpty() }) return false
        return true
    }

    private fun isParsableTimestamp(s: String): Boolean = try {
        OffsetDateTime.parse(s)
        true
    } catch (e: DateTimeParseException) {
        false
    }
}
