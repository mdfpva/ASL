# Third-party native components

All native libraries in ASL are compiled from the checked-in sources below by
`scripts/build-native-libs.sh` (invoked automatically by Gradle before the APK
is packaged). No prebuilt ELF binaries are checked into this repository.

| Component | Version | Source | License | Location |
| --- | --- | --- | --- | --- |
| PRoot (Termux fork) | 5.1.107.105 | https://github.com/termux/proot/archive/v5.1.107.105.zip | GPL-2.0 | `third_party/proot/` |
| talloc | 2.6.0 | https://www.samba.org/ftp/talloc/talloc-2.6.0.tar.gz | LGPL-3.0-or-later | `third_party/talloc/` |
| libandroid-shmem | 0.7 | https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz | BSD-3-Clause | `third_party/libandroid-shmem/` |

Expected archive SHA-256 values:

```text
d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971  proot v5.1.107.105
26e4cfaaf37ef924b453079fcc08ef5deb612caf6579b11fe29ebedd6f60d93d  talloc-2.6.0.tar.gz
1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867  libandroid-shmem v0.7
```

ASL's own C sources in `app/src/main/cpp/` (`pty_shim.c`, `linkfix.c`,
`apkprootfix.c`) are licensed under `AGPL-3.0-or-later` like the rest of the
app. Each component's license text is preserved next to its source.
