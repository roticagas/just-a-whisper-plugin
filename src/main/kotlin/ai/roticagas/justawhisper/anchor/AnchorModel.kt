package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.model.Whisper

enum class AnchorStatus { UNCHANGED, SHIFTED, DELETED }

data class ResolvedAnchor(val line: Int?, val status: AnchorStatus)

fun interface AnchorResolver {
    suspend fun resolve(w: Whisper): ResolvedAnchor?
}
