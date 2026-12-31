"""配置读写与校验。

配置文件位于 ``%APPDATA%\\fcitx5-voice-pc\\config.json``；
日志目录位于 ``%LOCALAPPDATA%\\fcitx5-voice-pc\\logs\\``。
路径一律从环境变量解析，代码中不出现绝对路径。
测试可通过环境变量 ``FCITX5_VOICE_CONFIG_DIR`` 与 ``FCITX5_VOICE_LOG_DIR`` 覆盖根目录。
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any

CONFIG_DIR_NAME = "fcitx5-voice-pc"

INSERT_MODES = ("unicode", "clipboard")

DEFAULTS: dict[str, Any] = {
    "server_url": "http://100.64.0.8:8765",
    "token": "",
    "hotkey": "<ctrl>+<alt>+<space>",
    "input_device": "",
    "insert_mode": "unicode",
    "timeout_sec": 30,
    "max_record_seconds": 60,
}


def _config_root() -> Path:
    override = os.environ.get("FCITX5_VOICE_CONFIG_DIR")
    if override:
        return Path(override)
    base = os.environ.get("APPDATA")
    if not base:
        base = str(Path.home() / "AppData" / "Roaming")
    return Path(base) / CONFIG_DIR_NAME


def config_dir() -> Path:
    return _config_root()


def config_path() -> Path:
    return _config_root() / "config.json"


def log_dir() -> Path:
    override = os.environ.get("FCITX5_VOICE_LOG_DIR")
    if override:
        return Path(override)
    base = os.environ.get("LOCALAPPDATA")
    if not base:
        base = str(Path.home() / "AppData" / "Local")
    return Path(base) / CONFIG_DIR_NAME / "logs"


def log_file() -> Path:
    return log_dir() / "voice-input.log"


def load_config(path: Path | None = None) -> dict[str, Any]:
    """读取配置并与默认值合并；文件缺失或损坏时返回默认值。"""
    path = path if path is not None else config_path()
    cfg: dict[str, Any] = dict(DEFAULTS)
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        return cfg
    except (OSError, json.JSONDecodeError):
        return cfg
    if isinstance(raw, dict):
        for key in DEFAULTS:
            if key in raw:
                cfg[key] = raw[key]
    return cfg


def save_config(cfg: dict[str, Any], path: Path | None = None) -> Path:
    """先写临时文件再原子替换，避免写一半损坏配置。"""
    path = path if path is not None else config_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".json.tmp")
    tmp.write_text(json.dumps(cfg, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    tmp.replace(path)
    return path


def validate_config(cfg: dict[str, Any]) -> list[str]:
    """返回错误列表；列表为空表示配置可用。"""
    errors: list[str] = []
    server_url = cfg.get("server_url")
    if not isinstance(server_url, str) or not server_url.startswith(("http://", "https://")):
        errors.append("server_url 必须以 http:// 或 https:// 开头")
    token = cfg.get("token")
    if not isinstance(token, str) or not token.strip():
        errors.append("token 不能为空")
    hotkey = cfg.get("hotkey")
    if not isinstance(hotkey, str) or not hotkey.strip():
        errors.append("hotkey 不能为空")
    if cfg.get("insert_mode") not in INSERT_MODES:
        errors.append("insert_mode 必须是 unicode 或 clipboard")
    for key in ("timeout_sec", "max_record_seconds"):
        value = cfg.get(key)
        if isinstance(value, bool) or not isinstance(value, (int, float)) or value <= 0:
            errors.append(f"{key} 必须是正数")
    input_device = cfg.get("input_device")
    if not isinstance(input_device, str):
        errors.append("input_device 必须是字符串（设备名子串，可留空）")
    return errors


def is_configured(cfg: dict[str, Any]) -> bool:
    """首次运行判定：服务器地址与 token 都已填写才算配置完成。"""
    server_url = str(cfg.get("server_url", "")).strip()
    token = str(cfg.get("token", "")).strip()
    return bool(server_url) and bool(token)
