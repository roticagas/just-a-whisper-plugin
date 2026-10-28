package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.voice.PttState

internal fun shouldSaveOnEnter(voiceState: PttState): Boolean = voiceState == PttState.IDLE

internal enum class EscAction { CANCEL_RECORDING, CLOSE_POPUP }

/**
 * [escActionFor] only runs once Escape actually reaches the popup content's own `KeyListener`.
 * `ComponentPopupBuilderImpl`'s default `myCancelKeyEnabled = true` makes `AbstractPopup` close the
 * popup on Escape *before* that — so `WhisperPopup.show` must call `.setCancelKeyEnabled(false)` on
 * the builder for this function's `CLOSE_POPUP` branch to ever be reached by anything but this
 * code's own explicit `popup.cancel()` call.
 */
internal fun escActionFor(voiceState: PttState): EscAction =
    if (voiceState == PttState.IDLE) EscAction.CLOSE_POPUP else EscAction.CANCEL_RECORDING

/** Whisper metadata's How for this popup: once any text dictated through the popup's own mic
 * (🎙) button was inserted, the whisper was (at least partly) spoken, so it saves with [How.VOICE]. */
internal fun howFor(usedVoice: Boolean): How = if (usedVoice) How.VOICE else How.TYPED
