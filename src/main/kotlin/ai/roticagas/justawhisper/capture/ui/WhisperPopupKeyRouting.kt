package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.voice.PttState

internal fun shouldSaveOnEnter(voiceState: PttState): Boolean = voiceState == PttState.IDLE

internal enum class EscAction { CANCEL_RECORDING, CLOSE_POPUP }

internal fun escActionFor(voiceState: PttState): EscAction =
    if (voiceState == PttState.IDLE) EscAction.CLOSE_POPUP else EscAction.CANCEL_RECORDING
