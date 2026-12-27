#!/usr/bin/env bash
# Prints the versionName from app/build.gradle.kts and checks that versionCode matches it
# (MAJOR*10000 + MINOR*100 + PATCH, MINOR and PATCH up to 99). Exits with an error if it doesn't.
set -euo pipefail
file="${1:-app/build.gradle.kts}"

name=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$file")
code=$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' "$file")

if [[ ! "$name" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  echo "::error file=$file::versionName \"$name\" is not in the MAJOR.MINOR.PATCH format" >&2
  exit 1
fi
major=${BASH_REMATCH[1]} minor=$((10#${BASH_REMATCH[2]})) patch=$((10#${BASH_REMATCH[3]}))
if (( minor > 99 || patch > 99 )); then
  echo "::error file=$file::MINOR and PATCH go up to 99 (versionName $name)" >&2
  exit 1
fi
expected=$((major * 10000 + minor * 100 + patch))
if [[ "$code" != "$expected" ]]; then
  echo "::error file=$file::versionCode is $code, but for $name it should be $expected" >&2
  exit 1
fi
echo "$name"
