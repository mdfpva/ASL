# ASL v0.6.4 technical audit

Status: host verification passed on 2027-01-01; Android device verification
was reported successful by the user on a device reporting 4 KB pages.
Static 16 KB alignment checks passed for both debug APKs; runtime verification
on 16 KB hardware remains unavailable. Google Play Support guidance has now
confirmed that the current PRoot plus external rootfs/package-download design
is blocked. Do not bump the version, publish, or push without separate user
authorization.

## Scope and reproducibility

Audit security, data integrity, performance, stability and compatibility while
preserving existing user data and both `standard` and `play` flavors.

Run both variants:

```sh
ANDROID_HOME="$HOME/android-sdk" gradle \
  :app:testStandardDebugUnitTest :app:testPlayDebugUnitTest \
  :app:assembleStandardDebug :app:assemblePlayDebug :app:lintPlayDebug \
  --no-daemon --console=plain
```

For isolated offline rootfs lifecycle tests, use copies extracted only into
temporary test directories:

```sh
ASL_TEST_ARCHIVES="$HOME/.cache/wslandroid" \
ANDROID_HOME="$HOME/android-sdk" gradle \
  :app:testStandardDebugUnitTest :app:testPlayDebugUnitTest \
  --rerun-tasks --no-daemon --console=plain
```

This requires `alpine-3.25.1.tar.gz`, `ubuntu-26.04.1.tar.gz`, and
`debian-13-trixie.tar.xz` with the SHA-256 values pinned in `DistroCatalog`.
The test verifies those checksums. Existing device-installed distributions
are not used, modified or deleted. The user reports completing manual runtime
checks on a 4 KB Android environment. An ADB-connected device is not available
to this build session for collecting device logs or running instrumented tests.

## Confirmed findings and mitigations

- **Existing distro data:** installation markers recorded the catalog version,
  so a version change could make a user's installation appear absent and the
  next install recursively delete it. Installed markers now establish a
  completed image independently of the current catalog version. UI calls the
  displayed value "Catalog version".
- **Interrupted/retried install:** work now happens in a per-distro locked
  staging directory. Existing files are never removed to retry installation;
  incomplete files can be browsed before explicit deletion. Successful staged
  rootfs validation and preparation precede its move into place and marker
  creation.
- **Recursive deletion:** filesystem walkers now delete symlink entries
  themselves rather than traverse targets. This applies to Linux file
  operations, the Linux browser, distro removal and shared-storage file
  operations. Failed directory listings abort a cut rather than look empty.
- **Extraction/preparation:** extraction requires a fresh staging directory.
  Preparation checks parent components for links; reopening an installation
  preserves existing DNS and hosts files, and preload entries are retained.
  Changed managed compatibility files are replaced atomically.
- **Command execution:** stdout/stderr are drained concurrently with bounded
  diagnostic buffers; waiting is interruptible and timed-out processes are
  forcibly stopped.
- **Terminal history:** snapshots are streamed through gzip instead of being
  duplicated as complete compressed and uncompressed byte arrays in memory.
- **Android file rename:** removed an overly restrictive `canWrite()` check
  on the file itself. Renaming is authorized by the parent filesystem or SAF
  provider; no-overwrite behavior is retained for shared filesystem paths.
  SAF rename calls `DocumentsContract.renameDocument` directly because
  AndroidX `SingleDocumentFile.renameTo()` is unsupported and throws.
  A unit test covers renaming a read-only file in a writable parent and
  preserving an existing destination.

## Verification

- **Passed:** 147 JVM tests per flavor across 23 suites; zero failures,
  errors or skips. This included checksum-verified Alpine, Ubuntu and Debian
  archive install/prepare/uninstall tests using isolated temporary copies.
- **Passed:** standard and Play debug APK builds and Play lint (0 errors,
  36 warnings), and `check-android-package.py` parity verification for the
  ARM64 runtimes and offline privacy policy in both APKs.
- **Passed:** final source diff review and `git diff --check`; no blocking
  issue found in the reviewed changes.
- **Not covered by device report:** persistence of custom edits to
  `hosts`, `resolv.conf` and `ld.so.preload` specifically; report only confirms
  the checklist's test file persisted after restart.
- **Passed (static 16 KB check):** `zipalign -c -P 16 4` on both debug APKs;
  ARM64 native ELF LOAD segments, including both bundled compatibility
  libraries, have `p_align = 0x4000` (16 KB). This does not replace runtime
  testing on a 16 KB device. Release APK/AAB alignment was not checked.
- **User-reported passed:** manual Android checklist, including distro launch,
  package-manager checks, persistence after app restart and SAF folder access.
  The reported `getconf PAGE_SIZE` result was `4096` (4 KB). The user also
  confirmed Android file copy/paste, rename, and SAF cut/paste plus deletion
  of empty test folders work with the updated APK.
- **Still required:** test on 16 KB page-size hardware. The user's reported
  result only verifies the 4 KB environment. The device model, Android
  version and distro-by-distro outputs were not provided. The user has no
  16 KB device, so this runtime check is currently unavailable.
- SAF symlink handling remains unverified on device; the user tested cut/paste
  and deletion only with empty ordinary folders.
- Play release signatures and AAB delivery remain unverified and unauthorized.
