package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.JustAWhisperBundle
import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.instant
import java.time.Duration
import java.time.Instant

object WhyGuesser {
    private val HUMAN_WINDOW: Duration = Duration.ofMinutes(5)
    private val SYSTEM_WINDOW: Duration = Duration.ofMinutes(30)

    fun forHuman(recent: List<Breadcrumb>, anchorPath: String?, now: Instant): String? {
        val window = recent.filter { !it.at.isAfter(now) && Duration.between(it.at, now) <= HUMAN_WINDOW }

        val latestFind = window.filterIsInstance<Breadcrumb.FindPerformed>().maxByOrNull { it.at }
        if (latestFind != null) {
            return whyForFind(latestFind)
        }

        if (anchorPath != null) {
            val switch = window.filterIsInstance<Breadcrumb.FileSwitched>()
                .filter { it.toPath == anchorPath && it.fromPath != null }
                .maxByOrNull { it.at }
            if (switch != null) {
                val fileName = switch.fromPath!!.substringAfterLast('/')
                // Pass a String, not an Int: DynamicBundle formats Number args through
                // MessageFormat/NumberFormat, which would insert thousands separators (1,234).
                val lineText = switch.fromLine1?.toString() ?: "?"
                return JustAWhisperBundle.message("why.arrivedFrom", fileName, lineText)
            }
        }

        return null
    }

    fun forSystem(
        find: Breadcrumb.FindPerformed,
        lastHuman: Whisper?,
        previousFind: Breadcrumb.FindPerformed?,
        now: Instant,
    ): String? {
        if (lastHuman != null && Duration.between(lastHuman.instant, now) <= SYSTEM_WINDOW) {
            return JustAWhisperBundle.message("why.tracingAfter", find.query, lastHuman.id)
        }
        if (previousFind != null && Duration.between(previousFind.at, now) <= SYSTEM_WINDOW) {
            return JustAWhisperBundle.message("why.tracingAfter", find.query, whatFor(previousFind))
        }
        return null
    }

    fun whatFor(find: Breadcrumb.FindPerformed): String = when (find.how) {
        How.FIND_USAGES -> JustAWhisperBundle.message("what.findUsages", find.query)
        How.FIND_TEXT -> JustAWhisperBundle.message("what.findText", find.query)
        else -> find.query
    }

    private fun whyForFind(find: Breadcrumb.FindPerformed): String? = when (find.how) {
        How.FIND_USAGES -> JustAWhisperBundle.message("why.followingFindUsages", find.query)
        How.FIND_TEXT -> JustAWhisperBundle.message("why.followingFindText", find.query)
        else -> null
    }
}
