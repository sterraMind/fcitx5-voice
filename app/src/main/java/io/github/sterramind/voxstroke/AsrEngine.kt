package io.github.sterramind.voxstroke

internal interface AsrEngine {
    fun init()

    fun reset()

    fun acceptAudio(samples: ShortArray): List<String>

    fun finish(): List<String>

    fun release()
}
