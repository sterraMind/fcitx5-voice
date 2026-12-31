"""config.py 单元测试：默认值、读写、校验。"""

from __future__ import annotations

import json

from voice_input import config


def test_defaults_pass_validation_with_token():
    cfg = {**config.DEFAULTS, "token": "secret"}
    assert config.validate_config(cfg) == []


def test_default_hotkey_is_ctrl_alt_space():
    assert config.DEFAULTS["hotkey"] == "<ctrl>+<alt>+<space>"


def test_default_server_url_matches_proposal():
    assert config.DEFAULTS["server_url"] == "http://100.64.0.8:8765"


def test_load_missing_file_returns_defaults(tmp_path):
    assert config.load_config(tmp_path / "config.json") == config.DEFAULTS


def test_load_corrupt_json_returns_defaults(tmp_path):
    p = tmp_path / "config.json"
    p.write_text("{not json", encoding="utf-8")
    assert config.load_config(p) == config.DEFAULTS


def test_unknown_keys_are_dropped(tmp_path):
    p = tmp_path / "config.json"
    p.write_text(json.dumps({**config.DEFAULTS, "token": "t", "bogus": 1}), encoding="utf-8")
    cfg = config.load_config(p)
    assert "bogus" not in cfg
    assert cfg["token"] == "t"


def test_save_load_roundtrip(tmp_path):
    p = tmp_path / "sub" / "config.json"
    cfg = {**config.DEFAULTS, "server_url": "http://10.0.0.2:9000", "token": "abc"}
    written = config.save_config(cfg, p)
    assert written == p
    assert config.load_config(p) == cfg


def test_save_config_is_valid_json_with_utf8(tmp_path):
    p = tmp_path / "config.json"
    config.save_config({**config.DEFAULTS, "token": "密钥"}, p)
    data = json.loads(p.read_text(encoding="utf-8"))
    assert data["token"] == "密钥"


def test_validate_rejects_bad_server_url():
    errors = config.validate_config({**config.DEFAULTS, "token": "t", "server_url": "ftp://x"})
    assert any("server_url" in e for e in errors)


def test_validate_requires_nonempty_token():
    errors = config.validate_config({**config.DEFAULTS, "token": "  "})
    assert any("token" in e for e in errors)


def test_validate_rejects_bad_insert_mode():
    errors = config.validate_config({**config.DEFAULTS, "token": "t", "insert_mode": "xx"})
    assert any("insert_mode" in e for e in errors)


def test_validate_rejects_nonpositive_numbers():
    errors = config.validate_config(
        {**config.DEFAULTS, "token": "t", "timeout_sec": 0, "max_record_seconds": -1}
    )
    joined = "\n".join(errors)
    assert "timeout_sec" in joined
    assert "max_record_seconds" in joined


def test_validate_rejects_boolean_numbers():
    errors = config.validate_config({**config.DEFAULTS, "token": "t", "timeout_sec": True})
    assert any("timeout_sec" in e for e in errors)


def test_is_configured():
    assert not config.is_configured(dict(config.DEFAULTS))
    assert config.is_configured({**config.DEFAULTS, "token": "t"})


def test_path_helpers_use_env_override(tmp_path, monkeypatch):
    monkeypatch.setenv("FCITX5_VOICE_CONFIG_DIR", str(tmp_path / "cfg"))
    monkeypatch.setenv("FCITX5_VOICE_LOG_DIR", str(tmp_path / "log"))
    assert config.config_path() == tmp_path / "cfg" / "config.json"
    assert config.log_file() == tmp_path / "log" / "voice-input.log"
