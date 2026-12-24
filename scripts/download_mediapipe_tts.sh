#!/usr/bin/env bash
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
CACHE_DIR=${MEDIAPIPE_CACHE_DIR:-"${TMPDIR:-/tmp}/gaming-learning-mediapipe"}
VENV_DIR=${MEDIAPIPE_VENV_DIR:-"${TMPDIR:-/tmp}/gaming-learning-mediapipe-venv"}
MODEL_REPOSITORY=litert-community/Kokoro-82M
MODEL_REVISION=8129e71b215716f408fc459ffc4b39cb98c9b8e0
MODEL_NAME=kokoro_int8_fp16.litertlm
MODEL_SHA=e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1
MODEL_PATH="$CACHE_DIR/$MODEL_NAME"

python3 -m venv "$VENV_DIR"
"$VENV_DIR/bin/pip" install --disable-pip-version-check -r "$ROOT/scripts/requirements-mediapipe.txt"
mkdir -p "$CACHE_DIR"

if [[ -f "$MODEL_PATH" ]] && printf '%s  %s\n' "$MODEL_SHA" "$MODEL_PATH" | sha256sum --check --status; then
  printf 'Using verified model %s\n' "$MODEL_PATH"
else
  curl -fL --retry 2 --connect-timeout 20 \
    "https://huggingface.co/$MODEL_REPOSITORY/resolve/$MODEL_REVISION/$MODEL_NAME?download=true" \
    -o "$MODEL_PATH.download"
  printf '%s  %s\n' "$MODEL_SHA" "$MODEL_PATH.download" | sha256sum --check --status
  mv "$MODEL_PATH.download" "$MODEL_PATH"
  printf 'Downloaded and verified model %s\n' "$MODEL_PATH"
fi

printf 'export MEDIAPIPE_PYTHON=%q\n' "$VENV_DIR/bin/python"
printf 'export MEDIAPIPE_KOKORO_MODEL=%q\n' "$MODEL_PATH"
