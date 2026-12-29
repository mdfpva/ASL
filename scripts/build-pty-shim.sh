#!/usr/bin/env bash
# Compatibility wrapper: all bundled native artifacts are now built from
# source by scripts/build-native-libs.sh (invoked automatically by Gradle).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
exec bash "$ROOT/scripts/build-native-libs.sh" "$@"
