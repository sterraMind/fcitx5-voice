"""命令行入口：``uv run voice-input`` 或 ``python -m voice_input``。

支持 ``--server`` 与 ``--token`` 直接写入配置文件。
"""

from __future__ import annotations

import argparse
import sys

from . import config as cfgmod


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        prog="voice-input",
        description="Windows 托盘语音输入客户端（复用手机端本地 ASR HTTP 服务）",
    )
    parser.add_argument("--server", help="覆盖服务器地址并写入配置，例如 http://100.64.0.8:8765")
    parser.add_argument("--token", help="覆盖访问 token 并写入配置")
    args = parser.parse_args(argv)

    cfg = cfgmod.load_config()
    changed = False
    if args.server:
        cfg["server_url"] = args.server
        changed = True
    if args.token:
        cfg["token"] = args.token
        changed = True
    if changed:
        errors = cfgmod.validate_config(cfg)
        if errors:
            for err in errors:
                print(f"配置无效：{err}", file=sys.stderr)
            return 2
        cfgmod.save_config(cfg)
        print(f"已写入配置：{cfgmod.config_path()}")

    from .app import run

    return run(cfg)


if __name__ == "__main__":
    raise SystemExit(main())
