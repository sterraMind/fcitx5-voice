package org.fcitx.fcitx5.android.voice

internal interface AsrEngine {
    fun init()

    fun reset()

    fun acceptAudio(samples: ShortArray): List<String>

    fun finish(): List<String>

    fun release()
}
