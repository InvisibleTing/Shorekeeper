#!/usr/bin/env bash
# Descarga sherpa-onnx (motor de voces Piper sin internet). Lo ejecuta GitHub Actions antes de compilar.
set -euo pipefail
VER=2.0.4
mkdir -p "$(dirname "$0")/../app/libs"
curl --fail --location --retry 3 -o "$(dirname "$0")/../app/libs/sherpa-onnx.aar" \
  "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${VER}/sherpa-onnx-${VER}.aar"
ls -la "$(dirname "$0")/../app/libs"
unzip -l "$(dirname "$0")/../app/libs/sherpa-onnx.aar" | grep -E "\.so$|classes.jar" || true
