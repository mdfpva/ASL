# Publishing

For APK signing identities, requested permissions, debug-vs-release scanner
behaviour, and why debug test builds can trigger Play Protect warnings, see
[`SECURITY.md`](SECURITY.md).

## Debug test builds

Debug APKs handed over during development are **not releases**. They are
debuggable, signed by a local debug keystore, and may be flagged by security
scanners. Copy them to Android Downloads with a versioned filename, report
their SHA-256, and do not bump the app version, create a release tag, or
publish them as production artifacts unless the user explicitly asks.

## GitHub Releases

Pushing a version tag (`v*`) runs unit tests and then builds a signed release
APK, attaches it to a GitHub Release, and publishes a `SHA256SUMS` file.

### One-time signing setup

Create a persistent Android release keystore in the repository-local
`.android/` directory, which is ignored by Git, and keep two secure backups.
Never commit the keystore or passwords. The same key must
be used for every update published through GitHub, or Android will reject
updates over the previous APK.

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
NEXT_VERSION=v0.5.4
git push origin main
git tag -a "v$NEXT_VERSION" -m "ASL v$NEXT_VERSION"
git push origin "v$NEXT_VERSION"
```

The workflow intentionally fails if the signing secrets are absent; it will
not publish a changing debug key or an unsigned APK.

## F-Droid readiness

The `fastlane/metadata/android/en-US` files contain initial English store
metadata. F-Droid's app entry and build recipe must still be submitted to the
`fdroiddata` repository; those recipes do not normally live in an app source
repository.

Before submission, address these source/reproducibility requirements:

1. The original app code is now licensed `AGPL-3.0-or-later`; the app has a
   visible **Licenses** dialog. The bundled PRoot remains separately GPL-2.0;
   preserve its license and notices.
2. Replace the checked-in PRoot ELF files in `app/src/main/jniLibs` with a
   reproducible build from source. The repository currently has PRoot's
   license, recipe and prebuilt binaries, but not the complete PRoot source
   required for an offline F-Droid build.
3. Audit every bundled native library (including libtalloc and
   libandroid-shmem), add all required source and license notices, and ensure
   `libpty_shim.so`, `liblinkfix.aarch64.so`, and
   `libapkprootfix.aarch64.so` are built from the checked-in C sources
   (`pty_shim.c`, `linkfix.c`, `apkprootfix.c`) using the F-Droid-provided
   NDK/toolchain, rather than being accepted as opaque binary inputs.
4. Test a clean F-Droid-style build with network access disabled after source
   and dependencies have been fetched, and verify that the produced APK is
   reproducible and contains no unexpected proprietary components.
5. Submit the app id `com.mdfpva.asl`, current version metadata, build
   recipe and store metadata to `fdroiddata`.

The GitHub workflow signs its APK with the project's release key. F-Droid
builds and signs its own APK with F-Droid's key; the two APKs therefore cannot
be installed as updates over one another.
