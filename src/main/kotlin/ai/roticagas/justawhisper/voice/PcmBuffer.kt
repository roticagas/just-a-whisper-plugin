package ai.roticagas.justawhisper.voice

/** A fixed-capacity, in-memory ring-free buffer of 16kHz mono 16-bit PCM audio. Never touches disk. */
class PcmBuffer(maxSeconds: Int = 61) {
    companion object {
        private const val BYTES_PER_SECOND = 32000 // 16kHz * 16-bit (2 bytes) * mono
    }

    internal val backing = ByteArray(maxSeconds * BYTES_PER_SECOND)
    private var size = 0

    val durationMs: Long get() = size.toLong() * 1000 / BYTES_PER_SECOND

    /** Appends up to [len] bytes from [bytes]; bytes beyond the buffer's capacity are dropped. */
    fun append(bytes: ByteArray, len: Int) {
        val n = minOf(len, backing.size - size)
        if (n <= 0) return
        System.arraycopy(bytes, 0, backing, size, n)
        size += n
    }

    /** Converts the buffered 16-bit little-endian PCM samples to float32 in `[-1, 1]`. */
    fun toFloatSamples(): FloatArray {
        val count = size / 2
        return FloatArray(count) { i ->
            val lo = backing[i * 2].toInt() and 0xFF
            val hi = backing[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            sample / 32768f
        }
    }

    /** Zero-fills the backing array and resets to empty, so no audio lingers in memory. */
    fun wipe() {
        backing.fill(0)
        size = 0
    }
}
