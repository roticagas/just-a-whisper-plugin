package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.model.Whisper
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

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

    // SHA-256 of the bytes this store last read or wrote (D26). reload() is a no-op when the
    // file's current hash matches: this is what makes our own add/update/delete not trigger a
    // redundant reparse when the external-change watcher notices the write it caused.
    private var lastSeenHash: String? = null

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
            lastSeenHash = withContext(Dispatchers.IO) { currentFileHash(repo) }
        }
    }

    suspend fun update(id: String, transform: (Whisper) -> Whisper) {
        val repo = repository ?: return
        mutex.withLock {
            if (!loadIfNeeded(repo)) return@withLock
            val newDoc = try {
                withContext(Dispatchers.IO) {
                    repo.rewrite { freshDoc ->
                        JsonlDocument(
                            freshDoc.entries.map { entry ->
                                if (entry is JsonlEntry.Parsed && entry.whisper.id == id) {
                                    JsonlEntry.Parsed(transform(entry.whisper))
                                } else {
                                    entry
                                }
                            }
                        )
                    }
                }
            } catch (e: IOException) {
                notifyFailure(e)
                return@withLock
            }
            document = newDoc
            _whispers.value = document.whispers
            lastSeenHash = withContext(Dispatchers.IO) { currentFileHash(repo) }
        }
    }

    suspend fun delete(id: String) {
        val repo = repository ?: return
        mutex.withLock {
            if (!loadIfNeeded(repo)) return@withLock
            var removed: Whisper? = null
            val newDoc = try {
                withContext(Dispatchers.IO) {
                    repo.rewrite { freshDoc ->
                        removed = freshDoc.whispers.find { it.id == id }
                        JsonlDocument(freshDoc.entries.filterNot { it is JsonlEntry.Parsed && it.whisper.id == id })
                    }
                }
            } catch (e: IOException) {
                notifyFailure(e)
                return@withLock
            }
            document = newDoc
            _whispers.value = document.whispers
            lastSeenHash = withContext(Dispatchers.IO) { currentFileHash(repo) }
            val removedWhisper = removed ?: return@withLock
            // Attachment cleanup is best-effort and never undoes the delete above: a bad or
            // escaping attachment path must not resurrect the whisper or touch files outside
            // .whisper/ (WhisperPaths.resolveAttachment already rejects those paths).
            withContext(Dispatchers.IO) {
                removedWhisper.attachments.forEach { rel ->
                    runCatching { Files.deleteIfExists(repo.paths.resolveAttachment(rel)) }
                }
            }
        }
    }

    /** No-op when the file's hash matches [lastSeenHash]. Reschedules itself 500ms later if the
     * load leaves a [JsonlDocument.pendingTail] — an in-progress external write worth re-checking. */
    suspend fun reload() {
        val repo = repository ?: return
        mutex.withLock {
            val currentHash = withContext(Dispatchers.IO) { currentFileHash(repo) }
            if (loaded && currentHash == lastSeenHash) return@withLock
            if (performLoad(repo)) {
                lastSeenHash = currentHash
                if (document.pendingTail != null) {
                    cs.launch {
                        delay(PENDING_RELOAD_DELAY_MS)
                        reload()
                    }
                }
            }
        }
    }

    fun get(id: String): Whisper? = _whispers.value.find { it.id == id }

    private suspend fun loadIfNeeded(repo: WhisperRepository): Boolean {
        if (loaded) return true
        return performLoad(repo).also { if (it) lastSeenHash = withContext(Dispatchers.IO) { currentFileHash(repo) } }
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

    private fun currentFileHash(repo: WhisperRepository): String {
        if (!Files.exists(repo.paths.jsonl)) return NO_FILE_HASH
        return sha256(Files.readAllBytes(repo.paths.jsonl))
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun notifyFailure(e: Throwable) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Just A Whisper")
            .createNotification(e.message ?: "Just A Whisper: I/O error", NotificationType.ERROR)
            .notify(project)
    }

    companion object {
        private const val PENDING_RELOAD_DELAY_MS = 500L
        private const val NO_FILE_HASH = "no-file"

        fun getInstance(project: Project): WhisperStore = project.service()

        private fun defaultRepository(project: Project): WhisperRepository? {
            val base = project.basePath ?: return null
            return WhisperRepository(WhisperPaths(java.nio.file.Path.of(base)))
        }
    }
}
