"""首次运行配置窗口（tkinter）。"""

from __future__ import annotations

import tkinter as tk
from tkinter import messagebox, ttk

from . import config as cfgmod

_TEXT_FIELDS = [
    ("server_url", "服务器地址（如 http://100.64.0.8:8765）"),
    ("token", "访问 token"),
    ("hotkey", "全局热键（pynput 格式）"),
    ("input_device", "输入设备名子串（可留空用默认麦克风）"),
]

_NUMBER_FIELDS = [
    ("timeout_sec", "请求超时（秒）"),
    ("max_record_seconds", "单次录音上限（秒）"),
]


def run_settings_dialog(cfg: dict) -> bool:
    """弹出配置窗口；保存成功返回 True，取消或关闭返回 False。"""
    result = [False]
    root = tk.Tk()
    root.title("语音输入 - 首次配置")
    root.resizable(False, False)

    frame = ttk.Frame(root, padding=12)
    frame.grid(column=0, row=0, sticky="nsew")
    vars: dict[str, tk.Variable] = {}

    for row, (key, label) in enumerate(_TEXT_FIELDS):
        ttk.Label(frame, text=label).grid(column=0, row=row, sticky="w", pady=2)
        var = tk.StringVar(value=str(cfg.get(key, "")))
        entry = ttk.Entry(frame, textvariable=var, width=44)
        if key == "token":
            entry.configure(show="*")
        entry.grid(column=1, row=row, sticky="we", pady=2, padx=(8, 0))
        vars[key] = var

    row = len(_TEXT_FIELDS)
    ttk.Label(frame, text="输入模式").grid(column=0, row=row, sticky="w", pady=2)
    mode_var = tk.StringVar(value=str(cfg.get("insert_mode", "unicode")))
    ttk.Combobox(
        frame, textvariable=mode_var, values=list(cfgmod.INSERT_MODES), state="readonly", width=41
    ).grid(column=1, row=row, sticky="we", pady=2, padx=(8, 0))
    vars["insert_mode"] = mode_var

    for offset, (key, label) in enumerate(_NUMBER_FIELDS, start=row + 1):
        ttk.Label(frame, text=label).grid(column=0, row=offset, sticky="w", pady=2)
        var = tk.StringVar(value=str(cfg.get(key, "")))
        ttk.Entry(frame, textvariable=var, width=44).grid(
            column=1, row=offset, sticky="we", pady=2, padx=(8, 0)
        )
        vars[key] = var

    def on_save() -> None:
        for key, var in vars.items():
            raw = var.get()
            if key in ("timeout_sec", "max_record_seconds"):
                try:
                    cfg[key] = float(raw) if "." in raw else int(raw)
                except ValueError:
                    messagebox.showerror("配置无效", f"{key} 必须是数字", parent=root)
                    return
            else:
                cfg[key] = raw
        errors = cfgmod.validate_config(cfg)
        if errors:
            messagebox.showerror("配置无效", "\n".join(errors), parent=root)
            return
        cfgmod.save_config(cfg)
        result[0] = True
        root.destroy()

    def on_cancel() -> None:
        root.destroy()

    button_row = row + len(_NUMBER_FIELDS) + 1
    buttons = ttk.Frame(frame)
    buttons.grid(column=0, row=button_row, columnspan=2, sticky="e", pady=(10, 0))
    ttk.Button(buttons, text="保存", command=on_save).pack(side="left", padx=4)
    ttk.Button(buttons, text="取消", command=on_cancel).pack(side="left", padx=4)

    root.protocol("WM_DELETE_WINDOW", on_cancel)
    root.mainloop()
    return result[0]
