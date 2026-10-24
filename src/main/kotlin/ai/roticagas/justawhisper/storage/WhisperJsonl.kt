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
        val entries = text.split("\n")
            .filter { it.isNotBlank() }
            .map { line ->
                try {
                    JsonlEntry.Parsed(json.decodeFromString<Whisper>(line))
                } catch (_: SerializationException) {
                    JsonlEntry.Raw(line)
                } catch (_: IllegalArgumentException) {
                    JsonlEntry.Raw(line)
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
