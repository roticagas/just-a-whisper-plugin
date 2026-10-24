package ai.roticagas.justawhisper.breadcrumb

import java.time.Clock
import java.time.Duration

class BreadcrumbBuffer(private val clock: Clock) {
    private val events = ArrayDeque<Breadcrumb>()
    private var lastCaret: Breadcrumb.CaretMoved? = null

    @Synchronized
    fun record(b: Breadcrumb) {
        pruneOld()

        if (b is Breadcrumb.CaretMoved) {
            val last = lastCaret
            if (last != null && last.path == b.path && last.line1 == b.line1) {
                return
            }
            if (last != null && last.path == b.path && Duration.between(last.at, b.at) <= CARET_COALESCE) {
                val index = events.indexOfLast { it === last }
                if (index >= 0) events.removeAt(index)
                events.addLast(b)
                lastCaret = b
                capEvents()
                return
            }
        }

        events.addLast(b)
        if (b is Breadcrumb.CaretMoved) lastCaret = b
        capEvents()
    }

    @Synchronized
    fun recent(within: Duration): List<Breadcrumb> {
        val cutoff = clock.instant().minus(within)
        return events.filter { !it.at.isBefore(cutoff) }
    }

    private fun pruneOld() {
        val cutoff = clock.instant().minus(MAX_AGE)
        while (events.isNotEmpty() && events.first().at.isBefore(cutoff)) {
            val removed = events.removeFirst()
            if (removed === lastCaret) lastCaret = null
        }
    }

    private fun capEvents() {
        while (events.size > MAX_EVENTS) {
            val removed = events.removeFirst()
            if (removed === lastCaret) lastCaret = null
        }
    }

    companion object {
        const val MAX_EVENTS = 500
        val MAX_AGE: Duration = Duration.ofMinutes(30)
        val CARET_COALESCE: Duration = Duration.ofMillis(500)
    }
}
