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
import java.nio.file.Path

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

    suspend fun add(w: Whisper) {
        val repo = repository ?: return
        mutex.withLock {
            runCatching {
                withContext(Dispatchers.IO) { repo.append(w) }
            }.onSuccess {
                document = JsonlDocument(document.entries + JsonlEntry.Parsed(w))
                _whispers.value = document.whispers
            }.onFailure { notifyFailure(it) }
        }
    }

    suspend fun update(id: String, transform: (Whisper) -> Whisper) {
        val repo = repository ?: return
        mutex.withLock {
            val newDoc = JsonlDocument(
                document.entries.map { entry ->
                    if (entry is JsonlEntry.Parsed && entry.whisper.id == id) {
                        JsonlEntry.Parsed(transform(entry.whisper))
                    } else {
                        entry
                    }
                }
            )
            runCatching {
                withContext(Dispatchers.IO) { repo.rewrite(newDoc) }
            }.onSuccess {
                document = newDoc
                _whispers.value = document.whispers
            }.onFailure { notifyFailure(it) }
        }
    }

    suspend fun delete(id: String) {
        val repo = repository ?: return
        mutex.withLock {
            val removed = document.whispers.find { it.id == id }
            val newDoc = JsonlDocument(
                document.entries.filterNot { it is JsonlEntry.Parsed && it.whisper.id == id }
            )
            runCatching {
                withContext(Dispatchers.IO) {
                    repo.rewrite(newDoc)
                    removed?.attachments?.forEach { rel -> Files.deleteIfExists(repo.paths.resolveAttachment(rel)) }
                }
            }.onSuccess {
                document = newDoc
                _whispers.value = document.whispers
            }.onFailure { notifyFailure(it) }
        }
    }

    suspend fun reload() {
        val repo = repository ?: return
        mutex.withLock {
            runCatching {
                withContext(Dispatchers.IO) { repo.load() }
            }.onSuccess { loaded ->
                document = loaded
                _whispers.value = document.whispers
            }.onFailure { notifyFailure(it) }
        }
    }

    fun get(id: String): Whisper? = _whispers.value.find { it.id == id }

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
            return WhisperRepository(WhisperPaths(Path.of(base)))
        }
    }
}
