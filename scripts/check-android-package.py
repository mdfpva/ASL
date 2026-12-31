#!/usr/bin/env python3
"""Verify ASL's runtime and offline privacy policy in an APK or App Bundle."""

import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile


LIBRARIES = {
    "libproot.so", "libproot_loader.so", "libandroid-shmem.so",
    "libtalloc.so", "libpty_shim.so",
}
SHIMS = {"liblinkfix.aarch64.so", "libapkprootfix.aarch64.so"}
POLICY = Path(__file__).resolve().parents[1] / "docs" / "PRIVACY.md"


def check(path):
    prefix = "base/" if path.suffix == ".aab" else ""
    with ZipFile(path) as archive:
        names = set(archive.namelist())
        abis = {name.split("/")[-2] for name in names
                if name.startswith(prefix + "lib/") and name.endswith(".so")}
        if abis != {"arm64-v8a"}:
            raise SystemExit(f"{path}: expected arm64-v8a only, found {sorted(abis)}")
        required = {prefix + "lib/arm64-v8a/" + lib for lib in LIBRARIES}
        required.update(prefix + "assets/" + shim for shim in SHIMS)
        runtime = {}
        for entry in sorted(required):
            payload = archive.read(entry)
            header = payload[:20]
            if header[:6] != b"\x7fELF\x02\x01" or header[18:20] != b"\xb7\x00":
                raise SystemExit(f"{path}: invalid arm64 ELF: {entry}")
            runtime[entry[len(prefix):]] = hashlib.sha256(payload).digest()
        policy = archive.read(prefix + "assets/PRIVACY.md")
        if not policy.strip() or policy != POLICY.read_bytes():
            raise SystemExit(f"{path}: stale or empty privacy policy")
    print(f"{path}: arm64 runtime and offline policy verified")
    return runtime


if __name__ == "__main__":
    if not sys.argv[1:]:
        raise SystemExit("Usage: check-android-package.py PACKAGE [PACKAGE ...]")
    # CI passes the standard and Play outputs of the same build together.
    reference = check(Path(sys.argv[1]))
    for argument in sys.argv[2:]:
        actual = check(Path(argument))
        changed = sorted(name for name in reference if reference[name] != actual[name])
        if changed:
            raise SystemExit(f"{argument}: runtime differs from {sys.argv[1]}: {', '.join(changed)}")
    if len(sys.argv) > 2:
        print("Shared native libraries and compatibility shims match across packages")
