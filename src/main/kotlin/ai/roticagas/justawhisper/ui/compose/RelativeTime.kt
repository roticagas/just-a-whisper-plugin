package ai.roticagas.justawhisper.ui.compose

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ABSOLUTE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun relativeTime(at: Instant, now: Instant = Instant.now()): String {
    val seconds = Duration.between(at, now).seconds.coerceAtLeast(0)
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86400}d ago"
    }
}

internal fun absoluteTime(at: Instant): String = at.atZone(ZoneId.systemDefault()).format(ABSOLUTE_TIME_FORMAT)
