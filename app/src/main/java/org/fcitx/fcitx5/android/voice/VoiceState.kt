package org.fcitx.fcitx5.android.voice

internal enum class VoiceState {
    IDLE,
    STARTING,
    RECORDING,
    STOPPING,
    PROCESSING,
    RESULT,
    ERROR,
}

internal val VoiceState.canCancelRecording: Boolean
    get() = this == VoiceState.STARTING || this == VoiceState.RECORDING
