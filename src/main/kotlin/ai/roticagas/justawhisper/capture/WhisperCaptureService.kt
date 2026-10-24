package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.anchor.LiveAnchorRegistry
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperIds
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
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
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service(), WhoProvider.getInstance(project)
    )

    // Task 7 (AttachmentStore/PendingImage) adds an `images` parameter and attachment
    // persistence here; until then every captureHuman call saves no attachments.
    suspend fun captureHuman(target: CaptureTarget, text: String, how: How): Whisper {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "Whisper text must not be blank" }

        val whisper = Whisper(
            id = WhisperIds.next(ZonedDateTime.now()),
            kind = WhisperKind.HUMAN,
            anchorType = target.anchorType,
            what = trimmed,
            timestamp = now(),
            where = target.where,
            who = who.who(),
            how = how,
            why = null,
            attachments = emptyList(),
        )
        store.add(whisper)
        if (target.anchorType == AnchorType.POINT && target.document != null && target.line1 != null) {
            anchors.track(whisper.id, target.document, target.line1)
        }
        return whisper
    }

    suspend fun captureSystem(what: String, how: How, why: String?, target: CaptureTarget): Whisper {
        val whisper = Whisper(
            id = WhisperIds.next(ZonedDateTime.now()),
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
        return whisper
    }

    private fun now(): String = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()
}
