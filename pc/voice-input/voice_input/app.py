"""托盘应用：状态机、全局热键、错误通知与脱敏日志。

状态机：``idle → recording → processing → idle``；托盘图标颜色区分状态
（灰=空闲、红=录音中、蓝=识别中）。日志只记录时间、状态、耗时与字符数，
不记录音频字节与完整转写文本。
"""

from __future__ import annotations

import logging
import logging.handlers
import os
import threading
import time

import pystray
from PIL import Image, ImageDraw

from . import config as cfgmod
from .client import AsrClient, AsrError
from .inserter import insert_text
from .recorder import Recorder, find_device

STATE_IDLE = "idle"
STATE_RECORDING = "recording"
STATE_PROCESSING = "processing"

STATE_TEXT = {
    STATE_IDLE: "空闲",
    STATE_RECORDING: "录音中",
    STATE_PROCESSING: "识别中",
}

ICON_COLORS = {
    STATE_IDLE: (128, 128, 128),
    STATE_RECORDING: (220, 48, 48),
    STATE_PROCESSING: (48, 96, 224),
}

ERROR_TEXT = {
    "offline": "无法连接手机端 ASR 服务，请检查 Tailscale 连接与手机端服务是否开启",
    "timeout": "识别请求超时，请检查手机端是否息屏或被省电策略限制",
    "auth": "token 无效，请打开配置重新填写",
    "server": "手机端服务出错，请查看手机端日志",
    "response": "服务返回了异常响应",
    "config": "尚未配置服务器地址或 token，请先完成首次配置",
}


def setup_logging() -> None:
    """日志写 %LOCALAPPDATA%\\fcitx5-voice-pc\\logs\\voice-input.log，滚动 1MB。"""
    log_dir = cfgmod.log_dir()
    log_dir.mkdir(parents=True, exist_ok=True)
    handler = logging.handlers.RotatingFileHandler(
        log_dir / "voice-input.log",
        maxBytes=1_000_000,
        backupCount=2,
        encoding="utf-8",
    )
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(message)s",
        handlers=[handler],
        force=True,
    )


def make_icon_image(rgb: tuple[int, int, int]) -> Image.Image:
    """画一个纯色圆形托盘图标。"""
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.ellipse((8, 8, 56, 56), fill=rgb + (255,))
    return img


class VoiceInputApp:
    """组合托盘图标、全局热键与录音-转写-输入流水线。"""

    def __init__(self, cfg: dict, logger: logging.Logger):
        self.cfg = cfg
        self.logger = logger
        self.state = STATE_IDLE
        self._state_lock = threading.Lock()
        self.recorder: Recorder | None = None
        self.icon = pystray.Icon(
            "voice-input",
            make_icon_image(ICON_COLORS[STATE_IDLE]),
            "语音输入（fcitx5-voice-pc）",
            menu=self._build_menu(),
        )
        self.hotkey_listener = self._build_hotkey()

    # ---- 托盘 ----

    def _build_menu(self) -> pystray.Menu:
        return pystray.Menu(
            pystray.MenuItem(lambda item: f"状态：{self.state_text()}", None, enabled=False),
            pystray.MenuItem("打开配置", self.on_open_config),
            pystray.MenuItem("打开日志", self.on_open_log),
            pystray.MenuItem("退出", self.on_quit),
        )

    def state_text(self) -> str:
        return STATE_TEXT.get(self.state, self.state)

    def _set_state(self, state: str) -> None:
        with self._state_lock:
            self.state = state
        self.icon.icon = make_icon_image(ICON_COLORS[state])
        self.logger.info("状态 -> %s", state)

    def _notify(self, message: str) -> None:
        self.logger.warning("通知：%s", message)
        try:
            self.icon.notify(message, title="语音输入")
        except Exception:
            # 托盘尚未就绪等场景下通知失败不影响主流程
            pass

    def on_open_config(self, icon, item) -> None:
        try:
            os.startfile(cfgmod.config_path())  # noqa: S606
        except Exception:
            self._notify("打开配置文件失败")

    def on_open_log(self, icon, item) -> None:
        try:
            os.startfile(cfgmod.log_dir())  # noqa: S606
        except Exception:
            self._notify("打开日志目录失败")

    def on_quit(self, icon, item) -> None:
        self.logger.info("收到退出请求")
        if self.hotkey_listener is not None:
            self.hotkey_listener.stop()
        icon.stop()

    # ---- 热键 ----

    def _build_hotkey(self):
        from pynput import keyboard

        hotkey = str(self.cfg.get("hotkey", cfgmod.DEFAULTS["hotkey"]))
        try:
            listener = keyboard.GlobalHotKeys({hotkey: self.on_hotkey})
        except Exception:
            self.logger.warning("热键 %r 无法解析，回退默认热键", hotkey)
            listener = keyboard.GlobalHotKeys({cfgmod.DEFAULTS["hotkey"]: self.on_hotkey})
        listener.daemon = True
        return listener

    def on_hotkey(self) -> None:
        with self._state_lock:
            if self.state == STATE_IDLE:
                self.state = STATE_RECORDING
                action = "start"
            elif self.state == STATE_RECORDING:
                self.state = STATE_PROCESSING
                action = "stop"
            else:
                action = "busy"
        if action == "start":
            self._start_recording()
        elif action == "stop":
            self._stop_and_process()
        else:
            self._notify("正在识别中，请稍候")

    # ---- 录音与转写 ----

    def _start_recording(self) -> None:
        device = find_device(str(self.cfg.get("input_device", "")))
        recorder = Recorder(
            device=device,
            max_seconds=float(self.cfg.get("max_record_seconds", 60)),
            on_auto_stop=self._on_auto_stop,
        )
        try:
            recorder.start()
        except Exception as exc:
            self.logger.error("打开麦克风失败：%s", type(exc).__name__)
            self._set_state(STATE_IDLE)
            self._notify("打开麦克风失败，请检查输入设备")
            return
        self.recorder = recorder
        self._set_state(STATE_RECORDING)

    def _stop_and_process(self) -> None:
        recorder, self.recorder = self.recorder, None
        wav = recorder.stop() if recorder is not None else None
        if not wav:
            # 录音被自动停止路径接走，或没有录到内容
            self._set_state(STATE_IDLE)
            return
        self._submit_processing(wav)

    def _on_auto_stop(self, wav: bytes) -> None:
        """达到录音上限的自动停止回调。"""
        with self._state_lock:
            if self.state != STATE_RECORDING:
                return
        self.recorder = None
        self._submit_processing(wav)

    def _submit_processing(self, wav: bytes) -> None:
        self._set_state(STATE_PROCESSING)
        thread = threading.Thread(target=self._process, args=(wav,), daemon=True)
        thread.start()

    def _process(self, wav: bytes) -> None:
        started = time.monotonic()
        try:
            client = AsrClient(
                str(self.cfg["server_url"]),
                str(self.cfg["token"]),
                timeout_sec=float(self.cfg.get("timeout_sec", 30)),
            )
            text = client.transcribe(wav)
        except AsrError as exc:
            elapsed_ms = int((time.monotonic() - started) * 1000)
            self.logger.error("转写失败 kind=%s 耗时=%dms", exc.kind, elapsed_ms)
            self._notify(ERROR_TEXT.get(exc.kind, ERROR_TEXT["response"]))
            self._set_state(STATE_IDLE)
            return
        except Exception as exc:
            elapsed_ms = int((time.monotonic() - started) * 1000)
            self.logger.error("转写异常 type=%s 耗时=%dms", type(exc).__name__, elapsed_ms)
            self._notify("发生未预期错误，请查看日志")
            self._set_state(STATE_IDLE)
            return
        elapsed_ms = int((time.monotonic() - started) * 1000)
        # 隐私边界：只记录字符数与耗时，不记录文本内容
        self.logger.info("转写完成 耗时=%dms 字符数=%d", elapsed_ms, len(text))
        if not insert_text(text, str(self.cfg.get("insert_mode", "unicode"))):
            self.logger.error("文本输入失败")
            self._notify("文本输入失败，可在配置中改用剪贴板模式")
        self._set_state(STATE_IDLE)

    # ---- 生命周期 ----

    def _startup_health_check(self) -> None:
        try:
            AsrClient(
                str(self.cfg["server_url"]),
                str(self.cfg["token"]),
                timeout_sec=float(self.cfg.get("timeout_sec", 30)),
            ).health()
        except AsrError as exc:
            self._notify(ERROR_TEXT.get(exc.kind, ERROR_TEXT["response"]))
            return
        self.logger.info("启动健康检查通过")

    def _on_ready(self, icon: pystray.Icon) -> None:
        icon.visible = True
        threading.Thread(target=self._startup_health_check, daemon=True).start()

    def run(self) -> None:
        self.hotkey_listener.start()
        try:
            self.icon.run(setup=self._on_ready)
        finally:
            self.hotkey_listener.stop()
            self.logger.info("客户端已退出")


def run(cfg: dict) -> int:
    """入口：必要时先弹首次配置窗口，再启动托盘与热键。"""
    setup_logging()
    logger = logging.getLogger("voice-input")
    logger.info("客户端启动")
    if not cfgmod.is_configured(cfg):
        from .settings_dialog import run_settings_dialog

        saved = run_settings_dialog(cfg)
        if not saved:
            logger.info("首次配置未完成，退出")
            return 1
        cfg = cfgmod.load_config()
    app = VoiceInputApp(cfg, logger)
    app.run()
    return 0
