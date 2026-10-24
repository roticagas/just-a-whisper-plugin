package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import java.time.Instant

sealed interface Breadcrumb {
    val at: Instant

    data class CaretMoved(override val at: Instant, val path: String, val line1: Int) : Breadcrumb

    data class FileSwitched(
        override val at: Instant,
        val fromPath: String?,
        val fromLine1: Int?,
        val toPath: String,
    ) : Breadcrumb

    data class FindPerformed(
        override val at: Instant,
        val how: How,
        val query: String,
        val path: String?,
        val line1: Int?,
    ) : Breadcrumb
}
