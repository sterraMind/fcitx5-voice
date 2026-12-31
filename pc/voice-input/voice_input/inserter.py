"""把识别文本输入当前焦点窗口。

主路径用 ``user32.SendInput`` 以 ``KEYEVENTF_UNICODE`` 逐 UTF-16 码元输入
（代理对拆成两个码元），每个码元间隔约 1ms；
配置为 clipboard 模式或 SendInput 失败时，回退为
``pyperclip`` 写剪贴板 + ``Ctrl+V`` 粘贴，随后恢复原剪贴板内容。
"""

from __future__ import annotations

import sys
import time

INPUT_KEYBOARD = 1
KEYEVENTF_UNICODE = 0x0004
KEYEVENTF_KEYUP = 0x0002
CHAR_DELAY_SEC = 0.001


def to_utf16_code_units(text: str) -> list[int]:
    """把文本拆成 UTF-16 码元序列；增补平面字符（代理对）拆成两个码元。"""
    data = text.encode("utf-16-le")
    return [data[i] | (data[i + 1] << 8) for i in range(0, len(data), 2)]


if sys.platform == "win32":
    import ctypes
    from ctypes import wintypes

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", wintypes.WORD),
            ("wScan", wintypes.WORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", ctypes.c_size_t),
        ]

    class MOUSEINPUT(ctypes.Structure):
        _fields_ = [
            ("dx", wintypes.LONG),
            ("dy", wintypes.LONG),
            ("mouseData", wintypes.DWORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", ctypes.c_size_t),
        ]

    class HARDWAREINPUT(ctypes.Structure):
        _fields_ = [
            ("uMsg", wintypes.DWORD),
            ("wParamL", wintypes.WORD),
            ("wParamH", wintypes.WORD),
        ]

    class _INPUTunion(ctypes.Union):
        _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", wintypes.DWORD), ("union", _INPUTunion)]

    _user32 = ctypes.windll.user32

    def _make_input(unit: int, key_up: bool) -> INPUT:
        flags = KEYEVENTF_UNICODE | (KEYEVENTF_KEYUP if key_up else 0)
        item = INPUT(type=INPUT_KEYBOARD)
        item.union.ki = KEYBDINPUT(wVk=0, wScan=unit, dwFlags=flags, time=0, dwExtraInfo=0)
        return item

    def build_unicode_inputs(units: list[int]) -> list[INPUT]:
        """为每个码元构造按下与抬起两个 INPUT 结构，便于单测检查字段。"""
        result: list[INPUT] = []
        for unit in units:
            result.append(_make_input(unit, key_up=False))
            result.append(_make_input(unit, key_up=True))
        return result

    def send_text_unicode(text: str) -> bool:
        """逐码元 SendInput；返回是否每个码元都被系统接收。"""
        units = to_utf16_code_units(text)
        if not units:
            return True
        all_ok = True
        for unit in units:
            batch = (INPUT * 2)(_make_input(unit, key_up=False), _make_input(unit, key_up=True))
            sent = _user32.SendInput(2, batch, ctypes.sizeof(INPUT))
            if sent != 2:
                all_ok = False
                break
            time.sleep(CHAR_DELAY_SEC)
        return all_ok


def send_text_clipboard(text: str) -> bool:
    """写剪贴板后发送 Ctrl+V，再恢复原剪贴板内容。"""
    import pyperclip
    from pynput.keyboard import Controller, Key

    original = ""
    try:
        original = pyperclip.paste() or ""
    except Exception:
        original = ""
    try:
        pyperclip.copy(text)
    except Exception:
        return False
    try:
        kb = Controller()
        with kb.pressed(Key.ctrl):
            kb.press("v")
            kb.release("v")
    except Exception:
        return False
    # 留出粘贴落盘时间，再恢复原剪贴板
    time.sleep(0.05)
    try:
        pyperclip.copy(original)
    except Exception:
        pass
    return True


def insert_text(text: str, mode: str = "unicode") -> bool:
    """按配置模式输入文本；SendInput 失败时自动回退剪贴板。"""
    if not text:
        return True
    if mode == "clipboard":
        return send_text_clipboard(text)
    if sys.platform == "win32" and send_text_unicode(text):
        return True
    return send_text_clipboard(text)
