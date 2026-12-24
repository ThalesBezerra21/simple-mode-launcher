#!/usr/bin/env bash
# Imprime o versionName de app/build.gradle.kts e confere se o versionCode bate com ele
# (MAJOR*10000 + MINOR*100 + PATCH, MINOR e PATCH até 99). Sai com erro se não bater.
set -euo pipefail
file="${1:-app/build.gradle.kts}"

name=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$file")
code=$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' "$file")

if [[ ! "$name" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  echo "::error file=$file::versionName \"$name\" não está no formato MAJOR.MINOR.PATCH" >&2
  exit 1
fi
major=${BASH_REMATCH[1]} minor=$((10#${BASH_REMATCH[2]})) patch=$((10#${BASH_REMATCH[3]}))
if (( minor > 99 || patch > 99 )); then
  echo "::error file=$file::MINOR e PATCH vão até 99 (versionName $name)" >&2
  exit 1
fi
expected=$((major * 10000 + minor * 100 + patch))
if [[ "$code" != "$expected" ]]; then
  echo "::error file=$file::versionCode é $code, mas para $name deveria ser $expected" >&2
  exit 1
fi
echo "$name"
