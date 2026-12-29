#!/usr/bin/env bash
# Build all bundled native artifacts from the checked-in sources for
# arm64-v8a (Android API 26+):
#
#   jniLibs/arm64-v8a/libproot.so
#   jniLibs/arm64-v8a/libproot_loader.so
#   jniLibs/arm64-v8a/libtalloc.so
#   jniLibs/arm64-v8a/libandroid-shmem.so
#   jniLibs/arm64-v8a/libpty_shim.so
#   assets/liblinkfix.aarch64.so
#   assets/libapkprootfix.aarch64.so
#
# The Android NDK is used when available (ANDROID_NDK_HOME, ANDROID_NDK_ROOT,
# ANDROID_NDK, or $ANDROID_HOME/ndk/<version>). On Termux without an NDK, the
# installed clang with --target=aarch64-linux-android26 is used instead.
# No network access is required.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${ASL_NATIVE_OUT:-$ROOT/app/build/generated/native}"
WORK="${ASL_NATIVE_WORK:-$ROOT/build/native-work}"
PROOT_VERSION="5.1.107.105"
API_LEVEL=26
# Pinned NDK matching the CI/F-Droid build recipe; override with ASL_NDK_VERSION.
NDK_VERSION="${ASL_NDK_VERSION:-30.0.16248370}"

find_ndk() {
    if [[ -n "${ASL_NDK_DIR:-}" && -d "$ASL_NDK_DIR" ]]; then
        printf '%s\n' "$ASL_NDK_DIR"
        return 0
    fi

    local base sdk_with_ndk=0
    # Prefer the pinned NDK inside the SDK. CI images set ANDROID_NDK_HOME and
    # ANDROID_NDK_ROOT to a preinstalled default version, which must not
    # silently override the pinned NDK.
    for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/android-sdk" "/opt/android-sdk"; do
        [[ -n "$base" && -d "$base/ndk" ]] || continue
        sdk_with_ndk=1
        if [[ -d "$base/ndk/$NDK_VERSION/toolchains/llvm/prebuilt" ]]; then
            printf '%s\n' "$base/ndk/$NDK_VERSION"
            return 0
        fi
    done

    # Honor an explicit NDK environment variable only when it points at the
    # pinned version (F-Droid sets ANDROID_NDK_HOME to the recipe's ndk version).
    local var
    for var in ANDROID_NDK_HOME ANDROID_NDK_ROOT ANDROID_NDK; do
        if [[ -n "${!var:-}" && -d "${!var}/toolchains/llvm/prebuilt" && "$(basename "${!var}")" == "$NDK_VERSION" ]]; then
            printf '%s\n' "${!var}"
            return 0
        fi
    done

    # Distinguish "no SDK NDK installed" (Termux local fallback to clang) from
    # "an SDK exists but the pinned NDK version is missing" (configuration error).
    [[ "$sdk_with_ndk" -eq 0 ]] && return 1
    return 2
}

find_java_home() {
    local candidate
    for candidate in "${ASL_JAVA_HOME:-}" "${JAVA_HOME:-}"; do
        if [[ -n "$candidate" && -f "$candidate/include/jni.h" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    if command -v javac >/dev/null 2>&1; then
        candidate="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
        if [[ -f "$candidate/include/jni.h" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    fi
    for candidate in "$HOME"/android-sdk/jbrs/* /data/data/com.termux/files/usr/lib/jvm/*; do
        if [[ -f "$candidate/include/jni.h" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

set +e
NDK_DIR="$(find_ndk)"
NDK_STATUS=$?
set -e
CLANG=()
STRIP=""
OBJCOPY=""
OBJDUMP=""

if [[ "$NDK_STATUS" -eq 2 ]]; then
    echo "ERROR: Android SDK has an ndk/ directory, but pinned NDK $NDK_VERSION is not installed." >&2
    echo "Install ndk;$NDK_VERSION or set ASL_NDK_DIR/ANDROID_NDK_HOME to an explicit NDK." >&2
    exit 1
fi

if [[ "$NDK_STATUS" -eq 0 ]]; then
    PREBUILT="$NDK_DIR/toolchains/llvm/prebuilt"
    HOST_TAG=""
    for tag in linux-x86_64 darwin-x86_64; do
        if [[ -d "$PREBUILT/$tag" ]]; then
            HOST_TAG="$tag"
            break
        fi
    done
    if [[ -z "$HOST_TAG" ]]; then
        echo "ERROR: unsupported NDK host layout in $NDK_DIR" >&2
        exit 1
    fi
    LLVM_BIN="$PREBUILT/$HOST_TAG/bin"
    WRAPPER="$LLVM_BIN/aarch64-linux-android${API_LEVEL}-clang"
    if [[ -x "$WRAPPER" ]]; then
        CLANG=("$WRAPPER")
    else
        CLANG=("$LLVM_BIN/clang" "--target=aarch64-linux-android${API_LEVEL}" "--sysroot=$PREBUILT/$HOST_TAG/sysroot")
    fi
    STRIP="$LLVM_BIN/llvm-strip"
    OBJCOPY="$LLVM_BIN/llvm-objcopy"
    OBJDUMP="$LLVM_BIN/llvm-objdump"
    echo "Using Android NDK at $NDK_DIR"
else
    SYSTEM_CLANG="$(command -v clang || true)"
    if [[ -z "$SYSTEM_CLANG" ]]; then
        echo "ERROR: no Android NDK or clang found" >&2
        exit 1
    fi
    CLANG=("$SYSTEM_CLANG" "--target=aarch64-linux-android${API_LEVEL}")
    STRIP="$(command -v llvm-strip || command -v strip)"
    OBJCOPY="$(command -v llvm-objcopy || command -v objcopy)"
    OBJDUMP="$(command -v llvm-objdump || command -v objdump)"
    echo "Android NDK not found; using $SYSTEM_CLANG --target=aarch64-linux-android${API_LEVEL}"
fi

JAVA_HOME_FOUND="$(find_java_home || true)"
if [[ -z "$JAVA_HOME_FOUND" ]]; then
    echo "ERROR: could not locate JDK headers (include/jni.h)" >&2
    exit 1
fi
JAVA_INCLUDE="$JAVA_HOME_FOUND/include"
CLANG_STR="${CLANG[*]}"
JOBS="${ASL_NATIVE_JOBS:-2}"

# Deterministic paths and timestamps where the toolchain honours them.
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-0}"
STRICT_CFLAGS=(-Werror=implicit-function-declaration -Werror=int-conversion -Werror=incompatible-function-pointer-types)
COMMON_CFLAGS=(-O2 "${STRICT_CFLAGS[@]}" -ffile-prefix-map="$ROOT"=. -ffile-prefix-map="$WORK"=.)
LINK_FLAGS=(-Wl,--build-id=none -Wl,-z,noexecstack)

rm -rf "$OUT" "$WORK"
mkdir -p "$OUT/jniLibs/arm64-v8a" "$OUT/assets" "$WORK/include/sys" "$WORK/lib"
JNI_OUT="$OUT/jniLibs/arm64-v8a"
ASSET_OUT="$OUT/assets"

echo "Building libtalloc.so (talloc 2.6.0)"
"${CLANG[@]}" -shared -fPIC "${COMMON_CFLAGS[@]}" \
    -D__STDC_WANT_LIB_EXT1__=1 \
    -I"$ROOT/third_party/talloc" \
    -I"$ROOT/third_party/talloc/lib/replace" \
    -Wl,-soname,libtalloc.so "${LINK_FLAGS[@]}" \
    -o "$JNI_OUT/libtalloc.so" \
    "$ROOT/third_party/talloc/talloc.c"

echo "Building libandroid-shmem.so (libandroid-shmem 0.7)"
"${CLANG[@]}" -shared -fPIC "${COMMON_CFLAGS[@]}" -std=c11 -Wall -Wextra \
    -I"$ROOT/third_party/libandroid-shmem" \
    -Wl,--version-script="$ROOT/third_party/libandroid-shmem/exports.txt" \
    -Wl,-soname,libandroid-shmem.so "${LINK_FLAGS[@]}" \
    -o "$JNI_OUT/libandroid-shmem.so" \
    "$ROOT/third_party/libandroid-shmem/shmem.c" -llog -landroid

cp "$ROOT/third_party/talloc/talloc.h" "$WORK/include/"
cp "$ROOT/third_party/libandroid-shmem/shm.h" "$WORK/include/sys/shm.h"
cp "$JNI_OUT/libtalloc.so" "$JNI_OUT/libandroid-shmem.so" "$WORK/lib/"

echo "Building PRoot $PROOT_VERSION and its loader"
cp -R "$ROOT/third_party/proot/src" "$WORK/proot-src"
ORIGIN_RPATH='-Wl,-rpath,\$$ORIGIN'
(
    cd "$WORK/proot-src"
    CPPFLAGS="-DARG_MAX=131072 -DVERSION=\\\"$PROOT_VERSION\\\" -I$WORK/include" \
    CFLAGS="-O2 -fPIC -Wno-inline-asm ${STRICT_CFLAGS[*]} -ffile-prefix-map=$ROOT=. -ffile-prefix-map=$WORK=." \
    LDFLAGS="-L$WORK/lib $ORIGIN_RPATH -Wl,--build-id=none -Wl,-z,noexecstack" \
    make -j"$JOBS" -f GNUmakefile GIT=false \
        PROOT_WITH_LIBANDROID_SHMEM=true PROOT_UNBUNDLE_LOADER=/nonexistent \
        CC="$CLANG_STR" LD="$CLANG_STR" STRIP="$STRIP" OBJCOPY="$OBJCOPY" OBJDUMP="$OBJDUMP" \
        proot
)
cp "$WORK/proot-src/proot" "$JNI_OUT/libproot.so"
cp "$WORK/proot-src/loader/loader" "$JNI_OUT/libproot_loader.so"

echo "Building libpty_shim.so"
"${CLANG[@]}" -shared -fPIC "${COMMON_CFLAGS[@]}" -Wall -Wextra -Werror \
    -I"$JAVA_INCLUDE" -I"$JAVA_INCLUDE/linux" \
    -Wl,-soname,libpty_shim.so "${LINK_FLAGS[@]}" \
    -o "$JNI_OUT/libpty_shim.so" \
    "$ROOT/app/src/main/cpp/pty_shim.c"

echo "Building liblinkfix.aarch64.so"
"${CLANG[@]}" -shared -fPIC "${COMMON_CFLAGS[@]}" -nostdlib -fuse-ld=lld \
    -Wl,-soname,liblinkfix.so "${LINK_FLAGS[@]}" \
    -o "$ASSET_OUT/liblinkfix.aarch64.so" \
    "$ROOT/app/src/main/cpp/linkfix.c"

echo "Building libapkprootfix.aarch64.so"
"${CLANG[@]}" -shared -fPIC "${COMMON_CFLAGS[@]}" -nostdlib -fuse-ld=lld \
    -Wl,-soname,libapkprootfix.so "${LINK_FLAGS[@]}" \
    -o "$ASSET_OUT/libapkprootfix.aarch64.so" \
    "$ROOT/app/src/main/cpp/apkprootfix.c"

for binary in "$JNI_OUT"/*.so "$ASSET_OUT"/*.so; do
    "$STRIP" --strip-unneeded "$binary"
done
# The PRoot loader is a freestanding static executable.
"$STRIP" --strip-all "$JNI_OUT/libproot_loader.so"

echo "Native artifacts written to $OUT"
ls -l "$JNI_OUT" "$ASSET_OUT"
