package ai.roticagas.justawhisper.voice.stt

/** One downloadable whisper.cpp ggml model. [url] resolves on the `ggerganov/whisper.cpp` Hugging Face repo. */
data class ModelSpec(val fileName: String, val sizeBytes: Long, val sha256: String) {
    val url: String get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$fileName"
}

/** The STT model/language choice from the Task 21 decision record (`docs/decisions/stt-engine.md`). */
object ModelCatalog {
    val DEFAULT = ModelSpec(
        fileName = "ggml-large-v3-turbo-q5_0.bin",
        sizeBytes = 574041195L,
        sha256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
    )
    const val LANGUAGE: String = "th"
}
