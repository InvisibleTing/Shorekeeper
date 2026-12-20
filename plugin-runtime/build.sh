#!/usr/bin/env bash
# Empaqueta las bibliotecas de los plugins. Lo ejecuta GitHub Actions antes de compilar.
set -euo pipefail
cd "$(dirname "$0")"
npm install --no-audit --no-fund --loglevel=error
npx esbuild entry.js --bundle --format=iife --global-name=SKLibs --platform=browser \
  --target=chrome80 --minify --outfile=../app/src/main/assets/runtime/libs.js
ls -la ../app/src/main/assets/runtime/libs.js
