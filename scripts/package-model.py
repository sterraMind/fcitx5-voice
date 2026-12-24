#!/usr/bin/env python3
"""Build a ZIP package that Fcitx5 Voice can import from its model settings."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

FAMILY_KEYS = {
    "SENSE_VOICE": ("model", "tokens", "vad"),
    "PARAFORMER": ("model", "tokens", "vad"),
    "WHISPER": ("encoder", "decoder", "tokens", "vad"),
    "FUNASR_NANO": ("encoderAdaptor", "llm", "embedding", "tokenizer", "vad"),
    "QWEN3_ASR": ("convFrontend", "encoder", "decoder", "tokenizer", "vad"),
}
ID_PATTERN = re.compile(r"^[a-z0-9][a-z0-9._-]{0,63}$")
SHA256_PATTERN = re.compile(r"^[0-9a-f]{64}$")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def validate_relative_path(value: str) -> str:
    normalized = value.replace("\\", "/")
    if not normalized or normalized.startswith("/") or "\x00" in normalized:
        raise ValueError(f"invalid relative path: {value!r}")
    if any(part == ".." for part in normalized.split("/")):
        raise ValueError(f"parent directory is not allowed: {value!r}")
    return normalized


def load_manifest(root: Path) -> dict:
    manifest_path = root / "manifest.json"
    if not manifest_path.is_file():
        raise ValueError(f"manifest.json not found in {root}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8-sig"))
    if not isinstance(manifest, dict):
        raise ValueError("manifest.json must contain a JSON object")

    model_id = str(manifest.get("id", "")).strip()
    if not ID_PATTERN.fullmatch(model_id):
        raise ValueError("id must match ^[a-z0-9][a-z0-9._-]{0,63}$")
    family = str(manifest.get("family", "")).strip()
    if family not in FAMILY_KEYS:
        raise ValueError(f"unsupported family: {family!r}")
    if not str(manifest.get("license", "")).strip():
        raise ValueError("license is required")
    if not str(manifest.get("sourceUrl", "")).strip():
        raise ValueError("sourceUrl is required")

    files = manifest.get("files")
    if not isinstance(files, dict) or not files:
        raise ValueError("files must be a non-empty object")
    normalized_files = {}
    for key, value in files.items():
        if not isinstance(key, str) or not isinstance(value, str):
            raise ValueError("files keys and values must be strings")
        normalized_files[key] = validate_relative_path(value)
    for required_key in FAMILY_KEYS[family]:
        if required_key not in normalized_files:
            raise ValueError(f"family {family} requires files key {required_key!r}")
    manifest["files"] = normalized_files
    return manifest


def package_model(directory: Path, output: Path) -> Path:
    root = directory.resolve()
    if not root.is_dir():
        raise ValueError(f"model directory not found: {directory}")
    manifest = load_manifest(root)
    files: dict[str, str] = manifest["files"]
    checksums = manifest.get("checksums") or {}
    if not isinstance(checksums, dict):
        raise ValueError("checksums must be an object when present")

    resolved: dict[str, Path] = {}
    for key, relative in files.items():
        path = (root / relative).resolve()
        try:
            path.relative_to(root)
        except ValueError as error:
            raise ValueError(f"file escapes model directory: {relative}") from error
        if not path.is_file() or path.stat().st_size == 0:
            raise ValueError(f"model file is missing or empty: {relative}")
        digest = sha256_file(path)
        declared = checksums.get(key)
        if declared is not None:
            declared = str(declared).lower()
            if not SHA256_PATTERN.fullmatch(declared):
                raise ValueError(f"checksum for {key} is not a SHA-256 hex digest")
            if declared != digest:
                raise ValueError(f"checksum mismatch for {key}: manifest={declared}, file={digest}")
        checksums[key] = digest
        resolved[key] = path

    manifest["checksums"] = checksums
    output = output.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_STORED) as archive:
        archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2))
        for key, relative in files.items():
            archive.write(resolved[key], relative)
    return output


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="directory containing manifest.json and model files")
    parser.add_argument("-o", "--output", type=Path, help="output ZIP path (default: <directory>.zip)")
    args = parser.parse_args()
    output = args.output or args.directory.with_suffix(".zip")
    try:
        result = package_model(args.directory, output)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    print(f"created {result}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
