package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import java.time.Clock
import java.time.Duration
import java.time.Instant

class PendingFindTracker(
    private val clock: Clock,
    private val emit: (Breadcrumb.FindPerformed) -> Unit,
) {
    private data class Pending(
        val how: How,
        val path: String?,
        val line1: Int?,
        val readQuery: () -> String?,
        val beganAt: Instant,
    )

    private var pending: Pending? = null

    @Synchronized
    fun begin(how: How, path: String?, line1: Int?, readQuery: () -> String?) {
        finalizePending()
        pending = Pending(how, path, line1, readQuery, clock.instant())
    }

    @Synchronized
    fun onNavigation() {
        finalizePending()
    }

    @Synchronized
    fun tick() {
        val current = pending ?: return
        if (Duration.between(current.beganAt, clock.instant()) >= TIMEOUT) {
            finalizePending()
        }
    }

    private fun finalizePending() {
        val current = pending ?: return
        pending = null
        val raw = current.readQuery() ?: return
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val query = trimmed.take(MAX_QUERY_LENGTH)
        emit(Breadcrumb.FindPerformed(clock.instant(), current.how, query, current.path, current.line1))
    }

    companion object {
        private val TIMEOUT: Duration = Duration.ofSeconds(60)
        private const val MAX_QUERY_LENGTH = 120
    }
}
