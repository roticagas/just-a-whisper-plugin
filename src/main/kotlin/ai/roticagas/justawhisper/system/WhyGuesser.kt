package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.JustAWhisperBundle
import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.text.MarkdownText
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
                val lineText = switch.fromLine1?.toString() ?: "?"
                return JustAWhisperBundle.message("why.arrivedFrom", MarkdownText.codeSpan("$fileName:$lineText"))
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
            // The whisper id is already a plain token (not user-authored Markdown), so it is
            // never code-spanned — only find.query, a raw user-visible value, needs that.
            return JustAWhisperBundle.message("why.tracingAfter", MarkdownText.codeSpan(find.query), lastHuman.id)
        }
        if (previousFind != null && Duration.between(previousFind.at, now) <= SYSTEM_WINDOW) {
            // whatFor(previousFind) already contains a code span from its own query; passing it
            // through codeSpan again would double-fence it.
            return JustAWhisperBundle.message(
                "why.tracingAfter", MarkdownText.codeSpan(find.query), whatFor(previousFind)
            )
        }
        return null
    }

    fun whatFor(find: Breadcrumb.FindPerformed): String = when (find.how) {
        How.FIND_USAGES -> JustAWhisperBundle.message("what.findUsages", MarkdownText.codeSpan(find.query))
        How.FIND_TEXT -> JustAWhisperBundle.message("what.findText", MarkdownText.codeSpan(find.query))
        else -> find.query
    }

    private fun whyForFind(find: Breadcrumb.FindPerformed): String? = when (find.how) {
        How.FIND_USAGES -> JustAWhisperBundle.message("why.followingFindUsages", MarkdownText.codeSpan(find.query))
        How.FIND_TEXT -> JustAWhisperBundle.message("why.followingFindText", MarkdownText.codeSpan(find.query))
        else -> null
    }
}
