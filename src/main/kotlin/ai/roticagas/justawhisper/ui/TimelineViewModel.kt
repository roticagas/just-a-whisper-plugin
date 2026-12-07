package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.capture.CaptureTarget
import ai.roticagas.justawhisper.capture.WhisperCaptureService
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.nio.file.Path

enum class ViewMode {
    TIMELINE,
    BY_FOLDER,
}

@Service(Service.Level.PROJECT)
class TimelineViewModel(
    val project: Project,
    private val cs: CoroutineScope,
    private val store: WhisperStore,
    private val anchorService: AnchorService,
    private val captureService: WhisperCaptureService,
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service(), project.service(),
    )

    // Attachment thumbnails need the same .whisper-relative resolution as WhisperCaptureService's
    // own AttachmentStore; nullable for the no-project-root case it already has to handle.
    val paths: WhisperPaths? = project.basePath?.let { WhisperPaths(Path.of(it)) }

    private val _expanded = MutableStateFlow<Set<String>>(emptySet())
    private val _viewMode = MutableStateFlow(ViewMode.TIMELINE)
    val viewMode: StateFlow<ViewMode> = _viewMode.asStateFlow()
    private val _showSystem = MutableStateFlow(true)
    val showSystem: StateFlow<Boolean> = _showSystem.asStateFlow()
    private val _collapsedFolders = MutableStateFlow<Set<String>>(emptySet())

    // A StateFlow (not SharedFlow) so a reveal() call survives until TimelineScreen's collector
    // subscribes — e.g. when the tool window was closed/hidden at the moment of the click. The
    // screen clears it via consumeReveal() once it has scrolled there (Phase 4 review I1).
    private val _reveal = MutableStateFlow<String?>(null)
    val reveal: StateFlow<String?> = _reveal.asStateFlow()

    val rows: StateFlow<List<TimelineRow>> =
        combine(store.whispers, anchorService.anchors, _expanded, _showSystem) { whispers, anchors, expanded, showSys ->
            val filtered = if (showSys) whispers else whispers.filter { it.kind != WhisperKind.SYSTEM }
            TimelineRows.build(filtered, anchors, expanded, includeDateDividers = true)
        }.stateIn(cs, SharingStarted.Eagerly, emptyList())

    val treeNodes: StateFlow<List<TreeNode>> =
        combine(store.whispers, anchorService.anchors, _collapsedFolders, _showSystem) { whispers, anchors, collapsed, showSys ->
            CompactFolderTree.build(whispers, anchors, collapsed, includeSystem = showSys)
        }.stateIn(cs, SharingStarted.Eagerly, emptyList())

    fun setViewMode(mode: ViewMode) {
        _viewMode.value = mode
    }

    fun toggleShowSystem() {
        _showSystem.value = !_showSystem.value
    }

    fun toggleFolder(key: String) {
        _collapsedFolders.value = if (key in _collapsedFolders.value) {
            _collapsedFolders.value - key
        } else {
            _collapsedFolders.value + key
        }
    }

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

    // onResult reports whether the whisper was actually saved, so the composer (Phase 4 review
    // I6) can keep the typed text on failure instead of clearing it optimistically — the same
    // failed-save contract WhisperPopup already honors for the point/floating capture flow.
    fun submitFloating(text: String, onResult: (Boolean) -> Unit = {}) {
        if (text.isBlank()) {
            onResult(false)
            return
        }
        cs.launch {
            val success = try {
                captureService.captureHuman(CaptureTarget(where = null, document = null, line1 = null), text, How.TYPED)
                true
            } catch (e: IOException) {
                false
            }
            onResult(success)
        }
    }

    fun edit(id: String, newText: String) {
        if (newText.isBlank()) return
        cs.launch { store.update(id) { it.copy(what = newText) } }
    }

    fun delete(id: String) {
        cs.launch { store.delete(id) }
    }

    fun reveal(id: String) {
        _reveal.value = id
    }

    fun consumeReveal() {
        _reveal.value = null
    }
}
