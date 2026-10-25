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

data class JsonlDocument(val entries: List<JsonlEntry>) {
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
        val entries = text.split("\n")
            .filter { it.isNotBlank() }
            .map { line ->
                val whisper = try {
                    json.decodeFromString<Whisper>(line)
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
                when {
                    whisper == null -> JsonlEntry.Raw(line)
                    !WhisperValidator.isValid(whisper) -> JsonlEntry.Raw(line)
                    !seenIds.add(whisper.id) -> JsonlEntry.Raw(line) // duplicate id: later occurrence is Raw
                    else -> JsonlEntry.Parsed(whisper)
                }
            }
        return JsonlDocument(entries)
    }

    fun encodeLine(w: Whisper): String = json.encodeToString(w)

    fun encode(doc: JsonlDocument): String =
        doc.entries.joinToString("\n") { entry ->
            when (entry) {
                is JsonlEntry.Parsed -> encodeLine(entry.whisper)
                is JsonlEntry.Raw -> entry.line
            }
        } + "\n"
}
