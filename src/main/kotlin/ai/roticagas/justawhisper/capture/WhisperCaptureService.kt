package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.anchor.BaseLineComputer
import ai.roticagas.justawhisper.anchor.ComparisonManagerLineDiffer
import ai.roticagas.justawhisper.anchor.LineDiffer
import ai.roticagas.justawhisper.anchor.LiveAnchorRegistry
import ai.roticagas.justawhisper.anchor.repoRelative
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.git.Git4IdeaContentSource
import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperIds
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.AttachmentStore
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperStore
import ai.roticagas.justawhisper.system.WhyGuesser
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

@Service(Service.Level.PROJECT)
class WhisperCaptureService(
    private val project: Project,
    private val cs: CoroutineScope,
    private val store: WhisperStore,
    private val anchors: LiveAnchorRegistry,
    private val who: WhoProvider,
    private val attachmentStore: AttachmentStore?,
    private val breadcrumbLog: BreadcrumbLog,
    private val git: GitContentSource = Git4IdeaContentSource(project),
    private val differ: LineDiffer = ComparisonManagerLineDiffer,
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service(), WhoProvider.getInstance(project),
        project.basePath?.let { AttachmentStore(WhisperPaths(Path.of(it))) }, BreadcrumbLog.getInstance(project),
    )

    suspend fun captureHuman(
        target: CaptureTarget,
        text: String,
        how: How,
        images: List<PendingImage> = emptyList(),
    ): Whisper {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "Whisper text must not be blank" }

        val id = WhisperIds.next(ZonedDateTime.now())
        val attachments = if (images.isEmpty()) emptyList() else attachmentStore?.save(id, images) ?: emptyList()
        val why = WhyGuesser.forHuman(
            breadcrumbLog.recent(WHY_WINDOW),
            target.where?.filePath,
            Instant.now(),
        )

        val whisper = Whisper(
            id = id,
            kind = WhisperKind.HUMAN,
            anchorType = target.anchorType,
            what = trimmed,
            timestamp = now(),
            where = target.where,
            who = who.who(),
            how = how,
            why = why,
            attachments = attachments,
        )
        store.add(whisper)
        if (store.get(id) == null) {
            // WhisperStore already posted a notification; it swallows IO failures by design
            // (Phase 1's contract) so this is the only signal captureHuman gets that the write
            // never landed. Surface it so the popup keeps the typed text instead of closing.
            deleteOrphanedAttachments(attachments)
            throw IOException("Could not save whisper")
        }
        if (target.anchorType == AnchorType.POINT && target.document != null && target.line1 != null) {
            anchors.track(whisper.id, target.document, target.line1)
            computeBaseLineAsync(whisper.id, target.where!!, target.document.text)
        }
        if (target.anchorType == AnchorType.BLOCK && target.document != null && target.line1 != null && target.endLine1 != null) {
            anchors.trackBlock(whisper.id, target.document, target.line1, target.endLine1)
            computeBaseLineAsync(whisper.id, target.where!!, target.document.text)
        }
        return whisper
    }

    /**
     * Pins this whisper to the project's committed history as of capture time, so later resolves
     * (Task 19/20) start from a real base→HEAD diff instead of always falling back to the
     * snapshot-fuzzy match. `captureText` is read on the caller's thread (the document is only
     * safe to read there); everything after it — talking to git, updating the store — runs off
     * the EDT.
     *
     * A BLOCK also pins its end boundary (`baseEndLine`, from `where.endLine`). Both boundaries are
     * written together or not at all, so a block is never left half-pinned (ReAnchorer would then
     * have to repair it). A POINT has no `endLine`, so it pins exactly `baseLine` as before.
     */
    private fun computeBaseLineAsync(id: String, where: Where, captureText: String) {
        val basePath = project.basePath ?: return
        cs.launch(Dispatchers.Default) {
            val file = Path.of(basePath).resolve(where.filePath)
            val repo = git.repoRootFor(file) ?: return@launch
            // `where.filePath` is project-relative; git only ever speaks repo-relative paths —
            // the two only coincide when the project root is the repo root (Phase 5 review I1).
            val rel = repoRelative(repo, file) ?: return@launch
            val head = git.head(repo) ?: return@launch
            val baseText = git.fileAt(repo, head, rel) ?: return@launch
            val baseLine = BaseLineComputer.compute(baseText, captureText, where.originalLine, differ) ?: return@launch
            val endLine = where.endLine
            if (endLine == null) {
                store.update(id) { w -> w.copy(where = w.where?.copy(baseCommit = head, baseLine = baseLine)) }
            } else {
                val baseEndLine = BaseLineComputer.compute(baseText, captureText, endLine, differ) ?: return@launch
                store.update(id) { w ->
                    w.copy(where = w.where?.copy(baseCommit = head, baseLine = baseLine, baseEndLine = baseEndLine))
                }
            }
        }
    }

    suspend fun captureSystem(what: String, how: How, why: String?, target: CaptureTarget, fileText: String? = null): Whisper {
        val id = WhisperIds.next(ZonedDateTime.now())
        val whisper = Whisper(
            id = id,
            kind = WhisperKind.SYSTEM,
            anchorType = target.anchorType,
            what = what,
            timestamp = now(),
            where = target.where,
            who = who.who(),
            how = how,
            why = why,
            attachments = emptyList(),
        )
        store.add(whisper)
        if (store.get(id) == null) {
            throw IOException("Could not save whisper")
        }
        val where = target.where
        if (target.anchorType == AnchorType.POINT && where != null) {
            val doc = target.document
            if (doc != null && target.line1 != null) {
                ReadAction.run<Throwable> { anchors.track(whisper.id, doc, target.line1) }
            }
            val captureText = fileText
                ?: doc?.let { ReadAction.compute<String, Throwable> { it.text } }
                ?: project.basePath?.let { AnchorService.currentTextFor(project)(Path.of(it).resolve(where.filePath)) }
            if (captureText != null) {
                computeBaseLineAsync(whisper.id, where, captureText)
            }
        }
        return whisper
    }

    private fun deleteOrphanedAttachments(attachments: List<String>) {
        val paths = attachmentStore?.paths ?: return
        attachments.forEach { rel -> runCatching { Files.deleteIfExists(paths.resolveAttachment(rel)) } }
    }

    private fun now(): String = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()

    companion object {
        private val WHY_WINDOW: Duration = Duration.ofMinutes(5)
    }
}
