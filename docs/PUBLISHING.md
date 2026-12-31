# Publishing

For APK signing identities, requested permissions, debug-vs-release scanner
behaviour, flavor differences, and why debug test builds can trigger Play
Protect warnings, see [`SECURITY.md`](SECURITY.md). For Google Play specifics,
see [`PLAY.md`](PLAY.md) and the privacy policy in [`PRIVACY.md`](PRIVACY.md).

## Debug test builds

Debug APKs handed over during development are **not releases**. They are
debuggable, signed by a local debug keystore, and may be flagged by security
scanners. Copy them to Android Downloads with a versioned filename, report
their SHA-256, and do not bump the app version, create a release tag, or
publish them as production artifacts unless the user explicitly asks.

The `standard` debug flavor is what `make apk` / `make verify` produce:

```text
app/build/outputs/apk/standard/debug/app-standard-debug.apk
```

## Distribution flavors

| Flavor | Use | Restricted permissions | Feature flags |
| --- | --- | --- | --- |
| `standard` | GitHub Releases, F-Droid, direct sideload | `MANAGE_EXTERNAL_STORAGE` and `REQUEST_INSTALL_PACKAGES` declared | all-files access and APK handoff available |
| `play` | Google Play App Bundle | neither restricted permission is declared | shared-storage access and APK handoff hidden/disabled; SAF folders and app-private storage remain |

Both flavors share `applicationId = "com.mdfpva.asl"`, `INTERNET`,
`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, and
`POST_NOTIFICATIONS`. The same version code/name applies to both flavors.

## GitHub Releases

Pushing a version tag (`v*`) runs unit tests for both flavors, builds a signed
`standard` release APK and a signed `play` release AAB, verifies their
signatures, and publishes both artifacts with a `SHA256SUMS` file on the GitHub
Release. The `play` AAB is intended for upload to Google Play Console.

### One-time signing setup

Create a persistent Android release keystore in the repository-local
`.android/` directory, which is ignored by Git, and keep two secure backups.
Never commit the keystore or passwords. The same key must
be used for every update published through GitHub, or Android will reject
updates over the previous APK. For Google Play, register this same key as the
upload key for Play App Signing (see [`PLAY.md`](PLAY.md)).

For example, create one locally (choose and safely store your own passwords):

```sh
mkdir -p .android
read -rsp "New release keystore password: " ASL_RELEASE_PASSWORD
printf '\n'
export ASL_RELEASE_PASSWORD
keytool -genkeypair -v \
  -keystore ".android/asl-release.p12" \
  -storetype PKCS12 \
  -alias asl \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=mdfpva, OU=Android, O=mdfpva, L=Porto, C=PT" \
  -storepass:env ASL_RELEASE_PASSWORD \
  -keypass:env ASL_RELEASE_PASSWORD
unset ASL_RELEASE_PASSWORD
```

Enter a strong password at the hidden prompt and keep it in a password manager.
The `:env` options keep the password value out of shell history and the
keytool command line. This uses the same password for the PKCS12 keystore and
private key.

Check that the alias is present:

```sh
read -rsp "Release keystore password: " ASL_RELEASE_PASSWORD
printf '\n'
export ASL_RELEASE_PASSWORD
keytool -list -v -storetype PKCS12 \
  -keystore ".android/asl-release.p12" -alias asl \
  -storepass:env ASL_RELEASE_PASSWORD
unset ASL_RELEASE_PASSWORD
```

Add these repository **Actions secrets**:

- `ANDROID_KEYSTORE_BASE64`: base64-encoded keystore file
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

In Termux, the keystore can be encoded with:

```sh
base64 -w 0 ".android/asl-release.p12"
```

On GitHub, open **Settings → Secrets and variables → Actions → New repository
secret** once for each name above. Paste the base64 output as the keystore
secret and enter each password/alias in its matching secret. Do not send these
values in chat or commit them to Git.

To publish a release after the secrets are configured:

```sh
# Replace with the next version after updating versionCode/versionName in
# app/build.gradle.kts (the Makefile reads versionName from there).
NEXT_VERSION=v0.6.1
git push origin main
git tag -a "v$NEXT_VERSION" -m "ASL v$NEXT_VERSION"
git push origin "v$NEXT_VERSION"
```

The workflow intentionally fails if the signing secrets are absent; it will
not publish a changing debug key or an unsigned APK. Local signing for testing
can use `scripts/build-local-release-apk.sh` (`standard` APK) or the same
environment variables with `gradle :app:bundlePlayRelease`.

## F-Droid readiness

F-Droid closed [MR !64888](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64888)
on 2026-12-29 because ASL needs more than six months of public maintenance.
The first commit dates to 2026-12-24; GitHub records repository creation on
2026-12-25. Reassess eligibility from 2027-06-26 if active public maintenance
continues. Check the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy/)
and use the latest tested release when resubmitting.

The [submission pipeline](https://gitlab.com/mdfpva/asl/-/pipelines/3260853807)
reported metadata formatting differences and stopped the native build because
`make` was missing. The revised example below installs GNU Make, GNU awk
(`strtonum` in `loader-info.awk`) and binutils (`readelf`) in the `sudo`
stage, before the builder drops privileges. Run `fdroid rewritemeta` and
verify the full APK against the signed release in F-Droid CI before claiming
reproducibility.

Every native component is now built from checked-in source with the
F-Droid-provided Android NDK; no prebuilt ELF binaries are stored in Git.

1. **License visibility:** the app is `AGPL-3.0-or-later` (`LICENSE`) and the
   in-app **Licenses** dialog documents ASL, PRoot (GPL-2.0), talloc
   (LGPL-3.0-or-later), and libandroid-shmem (BSD-3-Clause). License texts and
   source provenance are in `third_party/`.
2. **Complete native sources:**
   - PRoot (Termux fork) `5.1.107.105`: `third_party/proot/src/` (upstream
     source tree plus an explicit `<string.h>` include for NDK clang), license
     `third_party/proot/COPYING`.
   - talloc `2.6.0`: `third_party/talloc/` (`talloc.c`, `talloc.h`,
     `lib/replace/replace.h`, `LICENSE`, and ASL's minimal Android `config.h`).
   - libandroid-shmem `0.7`: `third_party/libandroid-shmem/` (includes a
     small documented patch to place keyed shared-memory symlinks under
     `PROOT_TMP_DIR`, since the NDK `<paths.h>` lacks `_PATH_TMP`).
   - ASL shims: `app/src/main/cpp/pty_shim.c`, `linkfix.c`, `apkprootfix.c`.
   - Source URLs and archive SHA-256 checksums are recorded in
     `third_party/README.md` and each component's `README.md`.
3. **Build-time compilation:** `scripts/build-native-libs.sh` compiles PRoot,
   its loader, talloc, libandroid-shmem, `libpty_shim.so`,
   `liblinkfix.aarch64.so`, and `libapkprootfix.aarch64.so` into
   `app/build/generated/native/`. Gradle's `buildNativeLibs` task runs it
   automatically before `merge*JniLibFolders`, `merge*Assets`, and `preBuild`.
   The script uses NDK `30.0.16248370` from `ANDROID_NDK_HOME`,
   `ANDROID_NDK_ROOT`, `ANDROID_NDK`, or `$ANDROID_HOME/ndk/30.0.16248370` and
   fails if an SDK has an `ndk/` directory without that pinned version. It falls
   back to Termux clang targeting `aarch64-linux-android26` only when no SDK NDK
   is installed (local Termux verification). No network access is needed during
   the native build. The repository includes a Gradle 9.9.4 wrapper
   (`gradlew`/`gradle/wrapper/`) so F-Droid's `gradlew-fdroid` selects the
   matching Gradle version.
   `linkfix.c` is self-contained aarch64 code using the glibc ABI with no guest
   headers (`-nostdlib`), and `apkprootfix.c` is self-contained.
4. **Offline/reproducible validation:** run a clean build with network disabled
   after dependencies are cached:

   ```sh
   rm -rf app/build/generated/native app/build/intermediates \
     app/build/outputs/apk/standard/release build/native-work
   ANDROID_HOME="$HOME/android-sdk" gradle \
     :app:testStandardDebugUnitTest :app:assembleStandardRelease \
     --offline --no-daemon --console=plain
   ```

   Check that `app/build/outputs/apk/standard/release/` contains the unsigned
   APK, inspect native ELF dependencies with `readelf -d`, and repeat the clean
   build to compare hashes of the generated native libraries/APK. The native
   build defaults `SOURCE_DATE_EPOCH` to 0, omits build IDs, strips outputs,
   and maps source paths with `-ffile-prefix-map` for reproducibility. Locally
   validated on 2026-12-29 with the Termux clang fallback and the NDK 30
   headers: clean native builds from separate work directories produced
   bit-identical SHA-256 values for all seven native artifacts. If F-Droid
   verifies the full APK using `Binaries` and `AllowedAPKSigningKeys`, it can
   distribute the developer-signed APK and preserve update compatibility.
5. **Submit to `fdroiddata`:** the store texts and version changelog are in
   `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`,
   `full_description.txt`, `changelogs/<versionCode>.txt`). Add store graphics
   under `fastlane/metadata/android/en-US/images/` if available. A recipe like
   the following belongs in `fdroiddata/metadata/com.mdfpva.asl.yml` and must
   be submitted as a merge request; update the commit/version fields for each
   release. The example below matches the `v0.6.1` release that introduced this
   source-built native build (the earlier `v0.6.0` tag predates it):

   ```yaml
   Categories:
     - System
   License: AGPL-3.0-or-later
   AuthorName: mdfpva
   AuthorEmail: miguelvazandre@outlook.com
   SourceCode: https://github.com/mdfpva/ASL
   IssueTracker: https://github.com/mdfpva/ASL/issues
   Changelog: https://github.com/mdfpva/ASL/releases

   AutoName: ASL

   RepoType: git
   Repo: https://github.com/mdfpva/ASL.git
   Binaries: https://github.com/mdfpva/ASL/releases/download/v%v/ASL-v%v.apk

   Builds:
     - versionName: 0.6.1
       versionCode: 12
       commit: d3789c4e4f0596cfe9995d61718cd9102bc7d01d
       sudo:
         - apt-get update
         - apt-get install -y --no-install-recommends make gawk binutils
       gradle:
         - standard
       output: app/build/outputs/apk/standard/release/app-standard-release-unsigned.apk
       prebuild: sdkmanager --install "platforms;android-37.2" "build-tools;37.0.0"
       ndk: 30.0.16248370

   AllowedAPKSigningKeys: 0f749f957903d978cb8723bb3e7d5804ad490a7632b682f0349d2f3355e7c73c

   AutoUpdateMode: Version
   UpdateCheckMode: Tags ^v\d+\.\d+\.\d+$
   UpdateCheckData: app/build.gradle.kts|versionCode\s*=\s*(\d+)|.|versionName\s*=\s*"([^"]+)"
   CurrentVersion: 0.6.1
   CurrentVersionCode: 12
   ```

   Use `git rev-list -n 1 v0.6.1` for the full commit hash. The
   `AllowedAPKSigningKeys` value is the SHA-256 of the release signing
   certificate (from `apksigner verify --print-certs`); rotate it only if the
   signing key changes. For future releases,
   replace the version codes/names/tag, hash, and add
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. Use the
   `standard` flavor (not `play`) for F-Droid. The `standard` flavor
   retains the optional all-files opt-in, which F-Droid permits when explained
   and disabled by default; the app must keep working without that permission.
   F-Droid metadata normally requires a `changelogs/<versionCode>.txt` entry
   and may run its own reproducible-build scanner.

## Google Play

For each paired build, run `python3 scripts/check-android-package.py STANDARD.apk PLAY.aab`.
The check requires identical ASL native libraries and compatibility shims
across both packages. CI also runs it on the two debug APKs. Run the
checker separately when inspecting packages from different builds.

See [`PLAY.md`](PLAY.md) for the Play Console setup, data safety/app content
answers, signing/upload-key notes, and store asset checklist.
