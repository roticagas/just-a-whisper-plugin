package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.Whisper
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface JsonlEntry {
    data class Parsed(val whisper: Whisper) : JsonlEntry
    data class Raw(val line: String) : JsonlEntry
}

/**
 * [pendingTail] (D26) is the file's last line when it's unterminated (no trailing `\n`) *and*
 * doesn't decode to a valid whisper yet — most likely a write still in progress. It's not an
 * entry: never shown, never counted in [whispers]. [WhisperJsonl.encode] writes it back verbatim.
 */
data class JsonlDocument(val entries: List<JsonlEntry>, val pendingTail: String? = null) {
    val whispers: List<Whisper>
        get() = entries.filterIsInstance<JsonlEntry.Parsed>().map { it.whisper }
}

object WhisperJsonl {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun decode(text: String): JsonlDocument {
        val seenIds = mutableSetOf<String>()
        val unterminated = text.isNotEmpty() && !text.endsWith("\n")
        val allLines = text.split("\n")
        val completeLines = if (unterminated) allLines.dropLast(1) else allLines
        val tailCandidate = if (unterminated) allLines.last() else null

        val entries = mutableListOf<JsonlEntry>()
        for (line in completeLines) {
            if (line.isBlank()) continue
            entries += classify(line, seenIds)
        }

        var pendingTail: String? = null
        if (tailCandidate != null) {
            val whisper = tryDecode(tailCandidate)
            if (whisper != null && WhisperValidator.isValid(whisper) && seenIds.add(whisper.id)) {
                entries += JsonlEntry.Parsed(whisper) // unterminated but valid: parsed normally
            } else {
                pendingTail = tailCandidate
            }
        }

        return JsonlDocument(entries, pendingTail)
    }

    private fun classify(line: String, seenIds: MutableSet<String>): JsonlEntry {
        val whisper = tryDecode(line)
        return when {
            whisper == null -> JsonlEntry.Raw(line)
            !WhisperValidator.isValid(whisper) -> JsonlEntry.Raw(line)
            !seenIds.add(whisper.id) -> JsonlEntry.Raw(line) // duplicate id: later occurrence is Raw
            else -> JsonlEntry.Parsed(whisper)
        }
    }

    private fun tryDecode(line: String): Whisper? = try {
        json.decodeFromString<Whisper>(line)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun encodeLine(w: Whisper): String = json.encodeToString(w)

    fun encode(doc: JsonlDocument): String {
        val body = doc.entries.joinToString("\n") { entry ->
            when (entry) {
                is JsonlEntry.Parsed -> encodeLine(entry.whisper)
                is JsonlEntry.Raw -> entry.line
            }
        }
        val terminatedBody = if (doc.entries.isEmpty()) "" else body + "\n"
        return terminatedBody + (doc.pendingTail ?: "")
    }
}
