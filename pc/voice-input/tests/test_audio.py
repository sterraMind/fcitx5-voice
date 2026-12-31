"""audio.py 单元测试：WAV 头字段、总长度与缓冲时长。"""

from __future__ import annotations

import struct

from voice_input import audio


def parse_wav(wav: bytes):
    assert wav[:4] == b"RIFF"
    riff_size = struct.unpack_from("<I", wav, 4)[0]
    assert wav[8:12] == b"WAVE"
    assert wav[12:16] == b"fmt "
    (
        fmt_size,
        audio_format,
        channels,
        sample_rate,
        byte_rate,
        block_align,
        bits,
    ) = struct.unpack_from("<IHHIIHH", wav, 16)
    assert wav[36:40] == b"data"
    data_size = struct.unpack_from("<I", wav, 40)[0]
    header = {
        "fmt_size": fmt_size,
        "audio_format": audio_format,
        "channels": channels,
        "sample_rate": sample_rate,
        "byte_rate": byte_rate,
        "block_align": block_align,
        "bits": bits,
        "data_size": data_size,
    }
    return riff_size, header


def test_wav_header_fields_and_length():
    pcm = b"\x01\x02" * 160  # 160 帧
    wav = audio.wav_bytes(pcm)
    riff_size, h = parse_wav(wav)
    assert riff_size == len(wav) - 8
    assert h["fmt_size"] == 16
    assert h["audio_format"] == 1  # PCM
    assert h["channels"] == 1
    assert h["sample_rate"] == 16000
    assert h["byte_rate"] == 16000 * 1 * 2
    assert h["block_align"] == 2
    assert h["bits"] == 16
    assert h["data_size"] == 320
    assert len(wav) == 44 + 320
    assert wav[44:] == pcm


def test_wav_empty_is_header_only():
    wav = audio.wav_bytes(b"")
    assert len(wav) == 44
    _, h = parse_wav(wav)
    assert h["data_size"] == 0


def test_wav_custom_rate_and_channels():
    wav = audio.wav_bytes(b"\x00\x00" * 8, sample_rate=48000, channels=2)
    _, h = parse_wav(wav)
    assert h["sample_rate"] == 48000
    assert h["channels"] == 2
    assert h["block_align"] == 4
    assert h["byte_rate"] == 48000 * 4


def test_buffer_counts_frames_and_duration():
    buf = audio.AudioBuffer()
    buf.append(b"\x00\x00" * 16000)  # 16000 帧 = 1 秒
    assert buf.frames == 16000
    assert abs(buf.duration() - 1.0) < 1e-9


def test_buffer_append_accumulates():
    buf = audio.AudioBuffer()
    buf.append(b"\x00\x00" * 8000)
    buf.append(b"\x00\x00" * 8000)
    assert buf.frames == 16000
    assert len(buf.pcm()) == 32000


def test_buffer_append_empty_is_ignored():
    buf = audio.AudioBuffer()
    buf.append(b"")
    assert buf.frames == 0


def test_buffer_clear():
    buf = audio.AudioBuffer()
    buf.append(b"\x00\x00" * 100)
    buf.clear()
    assert buf.frames == 0
    assert buf.pcm() == b""


def test_buffer_to_wav_length_matches_pcm():
    buf = audio.AudioBuffer()
    buf.append(b"\x00\x00" * 16000)
    wav = buf.to_wav()
    assert len(wav) == 44 + 32000
    riff_size, h = parse_wav(wav)
    assert riff_size == len(wav) - 8
    assert h["data_size"] == 32000
