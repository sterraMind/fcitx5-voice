"""录音缓冲与内存 WAV 生成（16kHz 单声道 int16）。"""

from __future__ import annotations

import io
import wave

SAMPLE_RATE = 16000
CHANNELS = 1
SAMPLE_WIDTH = 2  # int16


class AudioBuffer:
    """在内存中累积 int16 单声道 PCM 字节，可按需转成 WAV。"""

    def __init__(self, sample_rate: int = SAMPLE_RATE, channels: int = CHANNELS):
        self.sample_rate = sample_rate
        self.channels = channels
        self._chunks: list[bytes] = []
        self._frames = 0

    def append(self, pcm: bytes) -> None:
        """追加一段 PCM 字节；按采样宽度折算帧数，空数据忽略。"""
        if not pcm:
            return
        self._chunks.append(pcm)
        self._frames += len(pcm) // (SAMPLE_WIDTH * self.channels)

    @property
    def frames(self) -> int:
        return self._frames

    def duration(self) -> float:
        """已缓冲时长（秒）。"""
        return self._frames / self.sample_rate

    def pcm(self) -> bytes:
        return b"".join(self._chunks)

    def clear(self) -> None:
        self._chunks.clear()
        self._frames = 0

    def to_wav(self) -> bytes:
        return wav_bytes(self.pcm(), sample_rate=self.sample_rate, channels=self.channels)


def wav_bytes(pcm: bytes, sample_rate: int = SAMPLE_RATE, channels: int = CHANNELS) -> bytes:
    """用标准库 ``wave`` 把 int16 PCM 打包为内存中的 16-bit WAV。"""
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(channels)
        w.setsampwidth(SAMPLE_WIDTH)
        w.setframerate(sample_rate)
        w.writeframes(pcm)
    return buf.getvalue()
