package ai.roticagas.justawhisper

import com.intellij.DynamicBundle

object JustAWhisperBundle : DynamicBundle("messages.JustAWhisperBundle") {
    @JvmStatic
    fun message(key: String, vararg params: Any): String = getMessage(key, *params)
}
