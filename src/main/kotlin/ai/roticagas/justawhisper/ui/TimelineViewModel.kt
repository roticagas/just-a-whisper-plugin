package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.nio.file.Path

@Service(Service.Level.PROJECT)
class TimelineViewModel(val project: Project, private val cs: CoroutineScope) {
    private val store = WhisperStore.getInstance(project)
    private val anchorService = project.service<AnchorService>()
    private val captureService = project.service<WhisperCaptureService>()

    // Attachment thumbnails need the same .whisper-relative resolution as WhisperCaptureService's
    // own AttachmentStore; nullable for the no-project-root case it already has to handle.
    val paths: WhisperPaths? = project.basePath?.let { WhisperPaths(Path.of(it)) }

    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    private val _reveal = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val reveal: SharedFlow<String> = _reveal.asSharedFlow()

    val rows: StateFlow<List<TimelineRow>> =
        combine(store.whispers, anchorService.anchors, _expanded) { whispers, anchors, expanded ->
            TimelineRows.build(whispers, anchors, expanded)
        }.stateIn(cs, SharingStarted.Eagerly, emptyList())

    fun toggleGroup(key: String) {
        _expanded.value = if (key in _expanded.value) _expanded.value - key else _expanded.value + key
    }

    fun navigate(w: Whisper) {
        if (w.anchorType == AnchorType.FLOATING) return
        val where = w.where ?: return
        val anchor = anchorService.anchors.value[w.id]
        if (anchor?.status == AnchorStatus.DELETED) return

        val line1 = anchor?.line ?: where.originalLine
        val basePath = project.basePath ?: return
        val file = LocalFileSystem.getInstance().findFileByPath("$basePath/${where.filePath}") ?: return
        OpenFileDescriptor(project, file, line1 - 1, 0).navigate(true)
    }

    fun submitFloating(text: String) {
        if (text.isBlank()) return
        cs.launch { captureService.captureHuman(CaptureTarget(where = null, document = null, line1 = null), text, How.TYPED) }
    }

    fun edit(id: String, newText: String) {
        if (newText.isBlank()) return
        cs.launch { store.update(id) { it.copy(what = newText) } }
    }

    fun delete(id: String) {
        cs.launch { store.delete(id) }
    }

    fun reveal(id: String) {
        cs.launch { _reveal.emit(id) }
    }
}
