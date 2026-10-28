package ai.roticagas.justawhisper.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime

@Serializable
enum class WhisperKind {
    @SerialName("human") HUMAN,
    @SerialName("system") SYSTEM,
    @SerialName("machine") MACHINE,
}

@Serializable
enum class AnchorType {
    @SerialName("point") POINT,
    @SerialName("floating") FLOATING,
    @SerialName("block") BLOCK,
}

@Serializable
enum class How {
    @SerialName("typed") TYPED,
    @SerialName("voice") VOICE,
    @SerialName("find-usages") FIND_USAGES,
    @SerialName("find-text") FIND_TEXT,
}

@Serializable
data class Where(
    val filePath: String,
    val baseCommit: String? = null,
    val originalLine: Int,
    val baseLine: Int? = null,
    val lineContentSnapshot: String,
    val endLine: Int? = null,
    val baseEndLine: Int? = null,
    val endLineContentSnapshot: String? = null,
)

@Serializable
data class Whisper(
    val v: Int = 1,
    val id: String,
    val kind: WhisperKind,
    val anchorType: AnchorType,
    val what: String,
    @SerialName("when") val timestamp: String,
    val where: Where? = null,
    val who: String,
    val how: How? = null,
    val why: String? = null,
    val attachments: List<String> = emptyList(),
)

val Whisper.instant: Instant
    get() = OffsetDateTime.parse(timestamp).toInstant()
