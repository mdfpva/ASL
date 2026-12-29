#!/usr/bin/env bash
# Compatibility wrapper: linkfix.c is self-contained and built together with
# the other native artifacts by scripts/build-native-libs.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
exec bash "$ROOT/scripts/build-native-libs.sh" "$@"
