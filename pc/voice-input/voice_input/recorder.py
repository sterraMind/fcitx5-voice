"""基于 ``sounddevice.InputStream`` 的录音器，达到上限时自动停止。"""

from __future__ import annotations

import threading
from typing import Callable

import sounddevice as sd

from .audio import AudioBuffer, CHANNELS, SAMPLE_RATE, wav_bytes


def find_device(name_substring: str) -> int | None:
    """按设备名子串查找输入设备，返回索引；空串或找不到时返回 None（默认设备）。"""
    if not name_substring:
        return None
    needle = name_substring.lower()
    for idx, dev in enumerate(sd.query_devices()):
        if needle in str(dev.get("name", "")).lower() and dev.get("max_input_channels", 0) > 0:
            return idx
    return None


class Recorder:
    """toggle 式录音器：``start()`` 开始采集，``stop()`` 停止并返回 WAV 字节。"""

    def __init__(
        self,
        sample_rate: int = SAMPLE_RATE,
        channels: int = CHANNELS,
        device: int | str | None = None,
        max_seconds: float = 60.0,
        on_auto_stop: Callable[[bytes], None] | None = None,
    ):
        self.sample_rate = sample_rate
        self.channels = channels
        self.device = device
        self.max_seconds = max_seconds
        self.on_auto_stop = on_auto_stop
        self.buffer = AudioBuffer(sample_rate, channels)
        self._stream: sd.InputStream | None = None
        self._lock = threading.Lock()
        self._timer: threading.Timer | None = None

    @property
    def recording(self) -> bool:
        with self._lock:
            return self._stream is not None

    def start(self) -> None:
        """打开输入流并开始采集；重复调用无效果。"""
        with self._lock:
            if self._stream is not None:
                return
            self.buffer.clear()
            stream = sd.InputStream(
                samplerate=self.sample_rate,
                channels=self.channels,
                dtype="int16",
                device=self.device,
                callback=self._callback,
            )
            stream.start()
            self._stream = stream
        self._timer = threading.Timer(self.max_seconds, self._on_limit)
        self._timer.daemon = True
        self._timer.start()

    def _callback(self, indata, frames, time_info, status) -> None:  # noqa: ANN001
        self.buffer.append(bytes(indata))
        if self.buffer.duration() >= self.max_seconds:
            raise sd.CallbackStop

    def _on_limit(self) -> None:
        """达到录音上限：自动停止并把 WAV 交给回调。"""
        wav = self.stop()
        if wav is not None and self.on_auto_stop is not None:
            self.on_auto_stop(wav)

    def stop(self) -> bytes | None:
        """停止采集并返回内存 WAV；未在录音时返回 None。可重复调用。"""
        with self._lock:
            stream = self._stream
            self._stream = None
        if stream is None:
            return None
        try:
            stream.stop()
        finally:
            stream.close()
        if self._timer is not None:
            self._timer.cancel()
            self._timer = None
        return wav_bytes(self.buffer.pcm(), sample_rate=self.sample_rate, channels=self.channels)
