package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.Whisper
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files

@Service(Service.Level.PROJECT)
class WhisperStore(
    private val project: Project,
    private val cs: CoroutineScope,
    private val repository: WhisperRepository?,
) {
    constructor(project: Project, cs: CoroutineScope) : this(project, cs, defaultRepository(project))

    private val mutex = Mutex()
    private val _whispers = MutableStateFlow<List<Whisper>>(emptyList())
    val whispers: StateFlow<List<Whisper>> = _whispers.asStateFlow()
    private var document: JsonlDocument = JsonlDocument(emptyList())

    // True once `document` is known to reflect the file on disk. Mutations that would rewrite
    // the whole file (update/delete) must never do so from a document that was never loaded, or
    // from one left stale by a failed load — that would silently replace every existing whisper
    // with whatever little the in-memory state happens to hold.
    private var loaded = false

    suspend fun add(w: Whisper) {
        val repo = repository ?: return
        mutex.withLock {
            if (!loadIfNeeded(repo)) return@withLock
            try {
                withContext(Dispatchers.IO) { repo.append(w) }
            } catch (e: IOException) {
                notifyFailure(e)
                return@withLock
            }
            document = JsonlDocument(document.entries + JsonlEntry.Parsed(w))
            _whispers.value = document.whispers
        }
    }

    suspend fun update(id: String, transform: (Whisper) -> Whisper) {
        val repo = repository ?: return
        mutex.withLock {
            if (!loadIfNeeded(repo)) return@withLock
            val newDoc = JsonlDocument(
                document.entries.map { entry ->
                    if (entry is JsonlEntry.Parsed && entry.whisper.id == id) {
                        JsonlEntry.Parsed(transform(entry.whisper))
                    } else {
                        entry
                    }
                }
            )
            try {
                withContext(Dispatchers.IO) { repo.rewrite(newDoc) }
            } catch (e: IOException) {
                notifyFailure(e)
                return@withLock
            }
            document = newDoc
            _whispers.value = document.whispers
        }
    }

    suspend fun delete(id: String) {
        val repo = repository ?: return
        mutex.withLock {
            if (!loadIfNeeded(repo)) return@withLock
            val removed = document.whispers.find { it.id == id } ?: return@withLock
            val newDoc = JsonlDocument(document.entries.filterNot { it is JsonlEntry.Parsed && it.whisper.id == id })
            try {
                withContext(Dispatchers.IO) { repo.rewrite(newDoc) }
            } catch (e: IOException) {
                notifyFailure(e)
                return@withLock
            }
            document = newDoc
            _whispers.value = document.whispers
            // Attachment cleanup is best-effort and never undoes the delete above: a bad or
            // escaping attachment path must not resurrect the whisper or touch files outside
            // .whisper/ (WhisperPaths.resolveAttachment already rejects those paths).
            withContext(Dispatchers.IO) {
                removed.attachments.forEach { rel ->
                    runCatching { Files.deleteIfExists(repo.paths.resolveAttachment(rel)) }
                }
            }
        }
    }

    suspend fun reload() {
        val repo = repository ?: return
        mutex.withLock { performLoad(repo) }
    }

    fun get(id: String): Whisper? = _whispers.value.find { it.id == id }

    private suspend fun loadIfNeeded(repo: WhisperRepository): Boolean {
        if (loaded) return true
        return performLoad(repo)
    }

    private suspend fun performLoad(repo: WhisperRepository): Boolean =
        try {
            val doc = withContext(Dispatchers.IO) { repo.load() }
            document = doc
            _whispers.value = document.whispers
            loaded = true
            true
        } catch (e: IOException) {
            loaded = false
            notifyFailure(e)
            false
        }

    private fun notifyFailure(e: Throwable) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Just A Whisper")
            .createNotification(e.message ?: "Just A Whisper: I/O error", NotificationType.ERROR)
            .notify(project)
    }

    companion object {
        fun getInstance(project: Project): WhisperStore = project.service()

        private fun defaultRepository(project: Project): WhisperRepository? {
            val base = project.basePath ?: return null
            return WhisperRepository(WhisperPaths(java.nio.file.Path.of(base)))
        }
    }
}
