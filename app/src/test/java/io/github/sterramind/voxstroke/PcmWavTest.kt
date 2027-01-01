package io.github.sterramind.voxstroke

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmWavTest {
    @Test
    fun encodeWavRoundTripsThroughFromWav() {
        val samples = shortArrayOf(0, 1000, -1000, 32767, -32768)

        val wav = PcmWav.encodeWav(samples)

        assertEquals(44 + samples.size * 2, wav.size)
        assertArrayEquals(samples, PcmWav.fromWav(wav))
    }

    @Test
    fun parsesMono16kPcmWithoutResampling() {
        val samples = shortArrayOf(0, 100, -100, 32767, -32768)
        val wav = wav(sampleRate = 16_000, data = samples.toLittleEndianBytes())

        assertArrayEquals(samples, PcmWav.fromWav(wav))
    }

    @Test
    fun extractsFirstChannelFromStereoPcm() {
        val left = shortArrayOf(1, 2, 3, 4)
        val right = shortArrayOf(9, 8, 7, 6)
        val interleaved = ShortArray(left.size + right.size).apply {
            left.forEachIndexed { index, sample ->
                this[2 * index] = sample
                this[2 * index + 1] = right[index]
            }
        }
        val wav = wav(sampleRate = 16_000, channels = 2, data = interleaved.toLittleEndianBytes())

        assertArrayEquals(left, PcmWav.fromWav(wav))
    }

    @Test
    fun resamplesNon16kPcmTo16k() {
        // 44100 Hz, 4410 samples = 100 ms -> expect 1600 samples at 16 kHz.
        val samples = ShortArray(4410) { index -> (index % 100).toShort() }
        val wav = wav(sampleRate = 44_100, data = samples.toLittleEndianBytes())

        val resampled = PcmWav.fromWav(wav)

        assertEquals(1600, resampled.size)
        // Linear interpolation keeps the sample value at exact source positions.
        assertEquals(samples[0], resampled[0])
    }

    @Test
    fun resamplesUpscaledPcmTo16k() {
        // 8000 Hz, 80 samples = 10 ms -> expect 160 samples at 16 kHz.
        val samples = ShortArray(80) { it.toShort() }
        val wav = wav(sampleRate = 8_000, data = samples.toLittleEndianBytes())

        val resampled = PcmWav.fromWav(wav)

        assertEquals(160, resampled.size)
    }

    @Test
    fun skipsExtraChunksBeforeData() {
        val samples = shortArrayOf(5, 6, 7)
        val wav = fmtOnlyHeader(16_000) + extraChunk() + dataChunk(samples.size * 2) + samples.toLittleEndianBytes()

        assertArrayEquals(samples, PcmWav.fromWav(wav))
    }

    @Test
    fun rejectsPayloadWithoutRiffHeader() {
        val notWav = "OGGS".toAsciiBytes() + ByteArray(64)

        try {
            PcmWav.fromWav(notWav)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("RIFF"))
        }
    }

    @Test
    fun rejectsUndersizedPayload() {
        try {
            PcmWav.fromWav(ByteArray(16))
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("too small"))
        }
    }

    @Test
    fun rejectsPayloadWithoutDataChunk() {
        val fmtOnly = fmtOnlyHeader(16_000) + extraChunk()

        try {
            PcmWav.fromWav(fmtOnly)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("data chunk"))
        }
    }

    @Test
    fun rejectsNonPcmEncoding() {
        val wav = wav(sampleRate = 16_000, audioFormat = 85, bitsPerSample = 16, data = byteArrayOf(1, 2, 3, 4))

        try {
            PcmWav.fromWav(wav)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Unsupported WAV"))
        }
    }

    @Test
    fun rejectsNon16BitPcm() {
        val wav = wav(sampleRate = 16_000, bitsPerSample = 8, data = byteArrayOf(1, 2, 3, 4))

        try {
            PcmWav.fromWav(wav)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Unsupported WAV"))
        }
    }

    @Test
    fun rejectsEmptyDataChunk() {
        val wav = fmtOnlyHeader(16_000) + dataChunk(0) + extraChunk()

        try {
            PcmWav.fromWav(wav)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("empty"))
        }
    }

    private fun wav(
        sampleRate: Int,
        channels: Int = 1,
        audioFormat: Int = 1,
        bitsPerSample: Int = 16,
        data: ByteArray,
    ): ByteArray = fmtOnlyHeader(sampleRate, channels, audioFormat, bitsPerSample) + dataChunk(data.size) + data

    private fun fmtOnlyHeader(
        sampleRate: Int,
        channels: Int = 1,
        audioFormat: Int = 1,
        bitsPerSample: Int = 16,
    ): ByteArray {
        val header = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toAsciiBytes())
        header.putInt(0x7fffffff) // RIFF size is not used by the parser
        header.put("WAVE".toAsciiBytes())
        header.put("fmt ".toAsciiBytes())
        header.putInt(16)
        header.putShort(audioFormat.toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * bitsPerSample / 8)
        header.putShort((channels * bitsPerSample / 8).toShort())
        header.putShort(bitsPerSample.toShort())
        return header.array()
    }

    private fun dataChunk(dataSize: Int): ByteArray =
        "data".toAsciiBytes() + intLittleEndianBytes(dataSize)

    private fun extraChunk(): ByteArray =
        "LIST".toAsciiBytes() + intLittleEndianBytes(4) + byteArrayOf(1, 2, 3, 4)

    private fun ShortArray.toLittleEndianBytes(): ByteArray {
        val buffer = ByteBuffer.allocate(size * 2).order(ByteOrder.LITTLE_ENDIAN)
        forEach { buffer.putShort(it) }
        return buffer.array()
    }

    private fun intLittleEndianBytes(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun String.toAsciiBytes(): ByteArray = toByteArray(Charsets.US_ASCII)
}
