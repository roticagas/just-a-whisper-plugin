package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.GitExclude
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/**
 * D26: watches `.whisper/whispers.jsonl` for writes made outside this plugin (an AI tool, a
 * hand-edit) and reloads [WhisperStore] when it changes. Two triggers, both funneled into one
 * [DEBOUNCE_MS] debounce: a [BulkFileListener] event (fast, but only fires for files already known
 * to VFS) and a cheap NIO stat poll every [pollIntervalMs] (slower, but catches writers VFS never
 * saw). Invalid or pending records are a silent skip (D25/D26): no notification, no UI marker.
 */
@Service(Service.Level.PROJECT)
class ExternalChangeWatcher(
    private val project: Project,
    private val cs: CoroutineScope,
    private val paths: WhisperPaths?,
    private val store: WhisperStore?,
    private val pollIntervalMs: Long = 2000L,
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, project.basePath?.let { WhisperPaths(Path.of(it)) }, WhisperStore.getInstance(project),
    )

    companion object {
        private const val DEBOUNCE_MS = 300L
        private const val NEVER_POLLED = Long.MIN_VALUE
    }

    private var debounceJob: Job? = null
    private var sawWhisperDir = false
    private var lastSize: Long = NEVER_POLLED
    private var lastMtime: FileTime? = null

    fun start() {
        val p = paths ?: return
        sawWhisperDir = Files.exists(p.jsonl)
        if (sawWhisperDir) LocalFileSystem.getInstance().refreshAndFindFileByNioFile(p.jsonl)
        cs.launch(Dispatchers.IO) {
            while (isActive) {
                delay(pollIntervalMs)
                pollOnce(p)
            }
        }
    }

    /** Called by [ExternalChangeWatcherVfsListener] for every batch of VFS changes. */
    fun onVfsEvents(events: List<VFileEvent>) {
        val p = paths ?: return
        if (events.any { it.path == p.jsonl.toString() }) scheduleReload()
    }

    private fun pollOnce(p: WhisperPaths) {
        val exists = Files.exists(p.jsonl)
        if (exists && !sawWhisperDir) {
            sawWhisperDir = true
            runCatching { GitExclude.ensureExcluded(p.projectRoot) }
            runCatching { FormatGuideWriter(p).ensure() }
            LocalFileSystem.getInstance().refreshAndFindFileByNioFile(p.jsonl)
        }
        val size = if (exists) Files.size(p.jsonl) else -1L
        val mtime = if (exists) Files.getLastModifiedTime(p.jsonl) else null
        if (size != lastSize || mtime != lastMtime) {
            lastSize = size
            lastMtime = mtime
            scheduleReload()
        }
    }

    private fun scheduleReload() {
        val s = store ?: return
        debounceJob?.cancel()
        debounceJob = cs.launch {
            delay(DEBOUNCE_MS)
            s.reload()
        }
    }

}

/** Thin `<projectListeners>` entry: delegates to the actual [ExternalChangeWatcher] service instance. */
class ExternalChangeWatcherVfsListener(private val project: Project) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        project.service<ExternalChangeWatcher>().onVfsEvents(events)
    }
}
