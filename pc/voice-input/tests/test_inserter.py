"""inserter.py 单元测试：UTF-16 编码逻辑与 SendInput 结构构造。"""

from __future__ import annotations

import sys

import pytest

from voice_input import inserter


def test_ascii_maps_one_unit_per_char():
    assert inserter.to_utf16_code_units("Ab") == [0x0041, 0x0062]


def test_cjk_uses_single_units():
    assert inserter.to_utf16_code_units("你好") == [0x4F60, 0x597D]


def test_emoji_splits_into_surrogate_pair():
    # U+1F600 😀 的 UTF-16 表示为高位代理 D83D + 低位代理 DE00
    assert inserter.to_utf16_code_units("\U0001F600") == [0xD83D, 0xDE00]


def test_empty_text_has_no_units():
    assert inserter.to_utf16_code_units("") == []


def test_units_roundtrip_through_utf16():
    text = "中文 mixed text，标点！😀"
    data = b"".join(unit.to_bytes(2, "little") for unit in inserter.to_utf16_code_units(text))
    assert data.decode("utf-16-le") == text


@pytest.mark.skipif(sys.platform != "win32", reason="SendInput 结构仅在 Windows 上定义")
def test_build_unicode_inputs_structure():
    inputs = inserter.build_unicode_inputs([0x4F60])
    assert len(inputs) == 2  # 每个码元一组按下 + 抬起
    down, up = inputs
    assert down.type == inserter.INPUT_KEYBOARD
    assert down.union.ki.wVk == 0
    assert down.union.ki.wScan == 0x4F60
    assert down.union.ki.dwFlags == inserter.KEYEVENTF_UNICODE
    assert up.union.ki.dwFlags == inserter.KEYEVENTF_UNICODE | inserter.KEYEVENTF_KEYUP


@pytest.mark.skipif(sys.platform != "win32", reason="SendInput 结构仅在 Windows 上定义")
def test_build_unicode_inputs_surrogate_pair_count():
    units = inserter.to_utf16_code_units("\U0001F600")
    inputs = inserter.build_unicode_inputs(units)
    assert len(inputs) == 4  # 两个码元，各一组按下 + 抬起
    assert inputs[0].union.ki.wScan == 0xD83D
    assert inputs[2].union.ki.wScan == 0xDE00
