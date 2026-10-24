package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.capture.ImageLimits
import ai.roticagas.justawhisper.capture.PendingImage

class WhisperComposerModel {
    var text: String = ""

    private val _images = mutableListOf<PendingImage>()
    val images: List<PendingImage> get() = _images.toList()

    val canSave: Boolean get() = text.isNotBlank()

    fun addImage(img: PendingImage): Boolean {
        if (_images.size >= ImageLimits.MAX_PER_WHISPER) return false
        _images.add(img)
        return true
    }

    fun removeImage(index: Int) {
        if (index in _images.indices) _images.removeAt(index)
    }
}
