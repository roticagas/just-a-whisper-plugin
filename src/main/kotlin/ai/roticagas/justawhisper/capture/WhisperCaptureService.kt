package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.anchor.LiveAnchorRegistry
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperIds
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.AttachmentStore
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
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
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service(), WhoProvider.getInstance(project),
        project.basePath?.let { AttachmentStore(WhisperPaths(Path.of(it))) },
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

        val whisper = Whisper(
            id = id,
            kind = WhisperKind.HUMAN,
            anchorType = target.anchorType,
            what = trimmed,
            timestamp = now(),
            where = target.where,
            who = who.who(),
            how = how,
            why = null,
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
        }
        return whisper
    }

    suspend fun captureSystem(what: String, how: How, why: String?, target: CaptureTarget): Whisper {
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
        return whisper
    }

    private fun deleteOrphanedAttachments(attachments: List<String>) {
        val paths = attachmentStore?.paths ?: return
        attachments.forEach { rel -> runCatching { Files.deleteIfExists(paths.resolveAttachment(rel)) } }
    }

    private fun now(): String = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()
}
