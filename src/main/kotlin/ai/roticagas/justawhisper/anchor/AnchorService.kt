package ai.roticagas.justawhisper.anchor

import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Service(Service.Level.PROJECT)
class AnchorService(private val project: Project, private val cs: CoroutineScope) {
    var resolver: AnchorResolver = SnapshotAnchorResolver(project)

    private val _anchors = MutableStateFlow<Map<String, ResolvedAnchor>>(emptyMap())
    val anchors: StateFlow<Map<String, ResolvedAnchor>> = _anchors.asStateFlow()

    init {
        cs.launch {
            WhisperStore.getInstance(project).whispers.collect {
                refresh()
            }
        }
    }

    fun refresh(ids: Collection<String>? = null) {
        cs.launch(Dispatchers.Default) {
            val whispers = WhisperStore.getInstance(project).whispers.value
            val targets = if (ids == null) whispers else whispers.filter { it.id in ids }
            val resolved = targets.mapNotNull { w -> resolver.resolve(w)?.let { w.id to it } }.toMap()
            _anchors.value = if (ids == null) resolved else _anchors.value + resolved
        }
    }
}
