#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cache="$root/local-deps"
downloads="$cache/downloads"
extract="$cache/punctuation-2024-04-12"
archive="$downloads/sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8.tar.bz2"
archive_dir="sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8"
punct_source="$extract/$archive_dir/model.int8.onnx"
punct_target_dir="$root/sensevoice_models/src/main/assets/models/punctuation"
punct_target="$punct_target_dir/model.int8.onnx"

punct_url="https://github.com/k2-fsa/sherpa-onnx/releases/download/punctuation-models/sherpa-onnx-punct-ct-transformer-zh-en-vocab272727-2024-04-12-int8.tar.bz2"
archive_sha256="c0d5aa5f8eeb686032345e180bedf39319dc2e0556781c6264bcadba8328a6e1"
punct_sha256="65a3fb9f5ad7bfb96bf69e0dc4481df97f6ee60513c1d94ce981ba6effd524b1"

sha256() {
    shasum -a 256 "$1" | awk '{print $1}'
}

verify() {
    expected=$1
    file=$2
    actual=$(sha256 "$file")
    if [ "$actual" != "$expected" ]; then
        printf 'SHA-256 mismatch for %s\nexpected: %s\nactual:   %s\n' "$file" "$expected" "$actual" >&2
        exit 1
    fi
}

mkdir -p "$downloads" "$extract" "$punct_target_dir"

if [ ! -f "$archive" ]; then
    curl --fail --location --retry 3 --output "$archive.part" "$punct_url"
    verify "$archive_sha256" "$archive.part"
    mv "$archive.part" "$archive"
fi
verify "$archive_sha256" "$archive"

if [ ! -f "$punct_source" ]; then
    tar -xjf "$archive" -C "$extract"
fi
verify "$punct_sha256" "$punct_source"

cp "$punct_source" "$punct_target"
verify "$punct_sha256" "$punct_target"
printf 'Prepared local punctuation model: %s\n' "$punct_target"
