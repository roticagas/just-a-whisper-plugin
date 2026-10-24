package ai.roticagas.justawhisper.model

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

object WhisperIds {
    private val formatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

    fun next(now: ZonedDateTime, random: Random = Random.Default, taken: (String) -> Boolean = { false }): String {
        val prefix = "w-${formatter.format(now)}"
        while (true) {
            val suffix = (1..3).joinToString("") { ALPHABET[random.nextInt(ALPHABET.length)].toString() }
            val candidate = "$prefix-$suffix"
            if (!taken(candidate)) return candidate
        }
    }
}
