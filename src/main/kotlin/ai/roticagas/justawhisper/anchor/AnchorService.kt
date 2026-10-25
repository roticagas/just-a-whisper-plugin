package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.git.Git4IdeaContentSource
import ai.roticagas.justawhisper.git.GitContentSource
import ai.roticagas.justawhisper.git.HunkCache
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import git4idea.repo.GitRepository
import git4idea.repo.GitRepositoryChangeListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

@Service(Service.Level.PROJECT)
class AnchorService(
    private val project: Project,
    private val cs: CoroutineScope,
    private val store: WhisperStore,
    private val liveRegistry: LiveAnchorRegistry,
    private val git: GitContentSource,
    private val hunkCache: HunkCache,
    private val reAnchorer: ReAnchorer,
) : DocumentListener {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service(),
        Git4IdeaContentSource(project), HunkCache(Git4IdeaContentSource(project)),
        ReAnchorer(WhisperStore.getInstance(project), Git4IdeaContentSource(project)),
    )

    var resolver: AnchorResolver = GitAwareAnchorResolver(
        projectRoot = Path.of(project.basePath ?: "."),
        git = git,
        cache = hunkCache,
        differ = ComparisonManagerLineDiffer,
        live = { id -> liveRegistry.currentLine(id) },
        currentText = ::currentTextFor,
    )

    private val _anchors = MutableStateFlow<Map<String, ResolvedAnchor>>(emptyMap())
    val anchors: StateFlow<Map<String, ResolvedAnchor>> = _anchors.asStateFlow()

    // One head per repo root, so a change notification only triggers the (cache eviction,
    // live-marker clear, re-resolve, re-anchor) sequence when the HEAD actually moved.
    private val lastHeads = ConcurrentHashMap<Path, String>()

    // One pending debounce job per changed file, not a single shared debounce — otherwise an
    // edit in file B right after file A would cancel file A's still-pending refresh outright
    // instead of just delaying it.
    private val pendingDocumentRefresh = ConcurrentHashMap<String, Job>()

    init {
        cs.launch {
            store.whispers.collect { refresh() }
        }
    }

    fun refresh(ids: Collection<String>? = null) {
        cs.launch(Dispatchers.Default) { doRefresh(ids) }
    }

    private suspend fun doRefresh(ids: Collection<String>?): Map<String, ResolvedAnchor> {
        val whispers = store.whispers.value
        val targets = if (ids == null) whispers else whispers.filter { it.id in ids }
        val resolved = targets.mapNotNull { w -> resolver.resolve(w)?.let { w.id to it } }.toMap()
        _anchors.value = if (ids == null) resolved else _anchors.value + resolved
        return resolved
    }

    /** The testable core of [GitRepositoryChangeListener.repositoryChanged] — no [GitRepository] needed. */
    fun onRepositoryChanged(repoRoot: Path, newHead: String) {
        val previous = lastHeads.put(repoRoot, newHead)
        if (previous == newHead) return

        hunkCache.onHeadChanged(repoRoot, newHead)
        liveRegistry.clear()
        cs.launch(Dispatchers.Default) {
            val resolved = doRefresh(null)
            reAnchorer.onHeadChanged(repoRoot, newHead, resolved)
        }
    }

    override fun documentChanged(event: DocumentEvent) {
        val file = FileDocumentManager.getInstance().getFile(event.document) ?: return
        val path = relativePathOf(file) ?: return
        onDocumentPathChanged(path)
    }

    /** The testable core of [documentChanged] — no [DocumentEvent] needed. */
    fun onDocumentPathChanged(path: String) {
        pendingDocumentRefresh[path]?.cancel()
        pendingDocumentRefresh[path] = cs.launch {
            delay(500)
            val ids = store.whispers.value.filter { it.where?.filePath == path }.map { it.id }
            if (ids.isNotEmpty()) refresh(ids)
            pendingDocumentRefresh.remove(path)
        }
    }

    private fun relativePathOf(file: VirtualFile): String? {
        if (file is LightVirtualFile) return null
        val projectDir = project.guessProjectDir() ?: return null
        return VfsUtilCore.getRelativePath(file, projectDir, '/')
    }

    private fun currentTextFor(file: Path): String? {
        val vf = LocalFileSystem.getInstance().findFileByNioFile(file) ?: return null
        val cached = FileDocumentManager.getInstance().getCachedDocument(vf)
        if (cached != null) return cached.text
        return try {
            String(vf.contentsToByteArray(), vf.charset)
        } catch (e: Exception) {
            null
        }
    }
}

class AnchorServiceRepoListener(private val project: Project) : GitRepositoryChangeListener {
    override fun repositoryChanged(repository: GitRepository) {
        val newHead = repository.currentRevision ?: return
        project.service<AnchorService>().onRepositoryChanged(repository.root.toNioPath(), newHead)
    }
}
