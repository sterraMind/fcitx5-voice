#!/bin/sh
set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cache="$root/local-deps"
downloads="$cache/downloads"
extract="$cache/sensevoice-2024-07-17"
archive="$downloads/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2"
vad="$downloads/silero_vad.onnx"
model_source="$extract/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
model_target="$root/sensevoice_models/src/main/assets/models/sensevoice"
legacy_app_models="$root/app/src/main/assets/models"

model_url="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2"
vad_url="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"

archive_sha256="7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e"
model_sha256="c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"
tokens_sha256="f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"
vad_sha256="9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"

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

download() {
    url=$1
    destination=$2
    expected=$3
    if [ -f "$destination" ]; then
        verify "$expected" "$destination"
        return
    fi
    partial="$destination.part"
    curl --fail --location --retry 3 --continue-at - --output "$partial" "$url"
    verify "$expected" "$partial"
    mv "$partial" "$destination"
}

mkdir -p "$downloads" "$extract" "$model_target"

legacy_vad="$model_target/silero_vad_v5.onnx"
if [ -f "$legacy_vad" ]; then
    mv "$legacy_vad" "$downloads/silero_vad_v5.onnx"
fi

legacy_aar="$root/app/libs/sherpa-onnx-1.13.6.aar"
if [ -f "$legacy_aar" ]; then
    unlink "$legacy_aar"
fi

download "$model_url" "$archive" "$archive_sha256"
download "$vad_url" "$vad" "$vad_sha256"

if [ ! -f "$model_source/model.int8.onnx" ]; then
    tar -xjf "$archive" -C "$extract"
fi

verify "$model_sha256" "$model_source/model.int8.onnx"
verify "$tokens_sha256" "$model_source/tokens.txt"

cp "$model_source/model.int8.onnx" "$model_target/model.int8.onnx"
cp "$model_source/tokens.txt" "$model_target/tokens.txt"
cp "$vad" "$model_target/silero_vad.onnx"
if [ -f "$model_source/LICENSE" ]; then
    cp "$model_source/LICENSE" "$model_target/LICENSE"
elif [ -f "$model_target/LICENSE" ]; then
    unlink "$model_target/LICENSE"
fi

verify "$model_sha256" "$model_target/model.int8.onnx"
verify "$tokens_sha256" "$model_target/tokens.txt"
verify "$vad_sha256" "$model_target/silero_vad.onnx"

if [ -d "$legacy_app_models" ]; then
    rm -rf "$legacy_app_models"
fi

printf '%s\n' "Prepared fixed local ASR dependencies:"
printf '  SenseVoice model: %s\n' "$model_target/model.int8.onnx"
printf '  SenseVoice tokens: %s\n' "$model_target/tokens.txt"
printf '  Silero VAD model: %s\n' "$model_target/silero_vad.onnx"
