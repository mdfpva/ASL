#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE="$PROJECT_DIR/.android/asl-release.p12"
APK="$PROJECT_DIR/app/build/outputs/apk/standard/release/app-standard-release.apk"
DOWNLOAD_DIR="$HOME/storage/downloads"
VERSION="$(sed -n 's/^[[:space:]]*versionName = "\([^"]*\)"/\1/p' "$PROJECT_DIR/app/build.gradle.kts")"
DOWNLOAD_APK="$DOWNLOAD_DIR/ASL-v${VERSION}-release-test.apk"

if [[ ! -f "$KEYSTORE" ]]; then
    echo "Release keystore not found: $KEYSTORE" >&2
    exit 1
fi

export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"

read -r -s -p "Release keystore password: " ASL_RELEASE_PASSWORD
printf '\n'
if [[ -z "$ASL_RELEASE_PASSWORD" ]]; then
    echo "The keystore password cannot be empty." >&2
    exit 1
fi

export ASL_RELEASE_PASSWORD
export ANDROID_KEYSTORE_FILE="$KEYSTORE"
export ANDROID_KEYSTORE_PASSWORD="$ASL_RELEASE_PASSWORD"
export ANDROID_KEY_PASSWORD="$ASL_RELEASE_PASSWORD"
export ANDROID_KEY_ALIAS="asl"
trap 'unset ASL_RELEASE_PASSWORD ANDROID_KEYSTORE_FILE ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_PASSWORD ANDROID_KEY_ALIAS' EXIT

if ! keytool -list \
    -storetype PKCS12 \
    -keystore "$KEYSTORE" \
    -alias "$ANDROID_KEY_ALIAS" \
    -storepass:env ASL_RELEASE_PASSWORD >/dev/null; then
    echo "Could not open the keystore with that password or find alias 'asl'." >&2
    exit 1
fi

cd "$PROJECT_DIR"
gradle :app:assembleStandardRelease --no-daemon --console=plain

if [[ ! -f "$APK" ]]; then
    echo "Release APK was not created: $APK" >&2
    exit 1
fi

if [[ -d "$DOWNLOAD_DIR" ]]; then
    cp "$APK" "$DOWNLOAD_APK"
    chmod 644 "$DOWNLOAD_APK"
    echo "Signed test APK copied to: $DOWNLOAD_APK"
else
    echo "Signed test APK created at: $APK"
    echo "Downloads storage is not available; run termux-setup-storage and copy it manually."
fi
