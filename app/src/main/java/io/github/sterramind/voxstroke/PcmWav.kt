package io.github.sterramind.voxstroke

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Parses 16-bit PCM WAV payloads into mono 16 kHz samples the recognition engine accepts.
 *
 * Accepted inputs are RIFF/WAVE containers whose audio format is PCM (1) with 16-bit samples.
 * Mono payloads are used as-is; multi-channel payloads keep the first channel only. Payloads
 * whose sample rate differs from [TARGET_SAMPLE_RATE] are resampled with linear interpolation.
 *
 * Invalid inputs throw [IllegalArgumentException] with a readable message that is safe to
 * return to HTTP clients: it never contains the payload bytes or a filesystem path.
 */
internal object PcmWav {
    /** Sample rate the recognition engine and VAD expect. */
    const val TARGET_SAMPLE_RATE = 16_000

    /**
     * Encodes mono 16 kHz PCM16 samples into a RIFF/WAVE byte payload.
     * Mirror of [fromWav]: the output of this function is accepted by it unchanged.
     */
    fun encodeWav(samples: ShortArray, sampleRate: Int = TARGET_SAMPLE_RATE): ByteArray {
        val dataSize = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1) // PCM
        buffer.putShort(1) // mono
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2) // byte rate = sample rate * block align
        buffer.putShort(2) // block align = channels * bits / 8
        buffer.putShort(16) // bits per sample
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        for (sample in samples) buffer.putShort(sample)
        return buffer.array()
    }

    fun fromWav(bytes: ByteArray): ShortArray {
        require(bytes.size > 44) { "WAV payload too small" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "Not a RIFF WAV payload" }
        var pos = 12
        var audioFormat = 1
        var channels = 1
        var sampleRate = TARGET_SAMPLE_RATE
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = buffer.getInt(pos + 4)
            val body = pos + 8
            if (body + size > bytes.size) break
            when (id) {
                "fmt " -> {
                    audioFormat = buffer.getShort(body).toInt() and 0xffff
                    channels = buffer.getShort(body + 2).toInt() and 0xffff
                    sampleRate = buffer.getInt(body + 4)
                    bitsPerSample = buffer.getShort(body + 14).toInt() and 0xffff
                }
                "data" -> {
                    dataOffset = body
                    dataSize = size
                }
            }
            pos = body + size + (size and 1)
        }
        require(dataOffset >= 0) { "WAV payload has no data chunk" }
        require(audioFormat == 1 && bitsPerSample == 16) {
            "Unsupported WAV (format=$audioFormat bits=$bitsPerSample)"
        }
        require(channels >= 1) { "Unsupported WAV channel count: $channels" }
        require(sampleRate > 0) { "Unsupported WAV sample rate: $sampleRate" }
        val frames = dataSize / (2 * channels)
        require(frames > 0) { "WAV data chunk is empty" }
        val mono = ShortArray(frames)
        for (i in 0 until frames) {
            val base = dataOffset + i * 2 * channels
            mono[i] = buffer.getShort(base)
        }
        if (sampleRate == TARGET_SAMPLE_RATE) return mono
        return resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE)
    }

    private fun resampleLinear(samples: ShortArray, fromRate: Int, toRate: Int): ShortArray {
        val targetCount = (samples.size.toLong() * toRate / fromRate).toInt().coerceAtLeast(1)
        val out = ShortArray(targetCount)
        val ratio = fromRate.toDouble() / toRate
        for (i in 0 until targetCount) {
            val src = i * ratio
            val idx = src.toInt().coerceIn(0, samples.size - 1)
            val next = (idx + 1).coerceAtMost(samples.size - 1)
            val frac = src - idx
            out[i] = (samples[idx] * (1 - frac) + samples[next] * frac).toInt().toShort()
        }
        return out
    }
}
