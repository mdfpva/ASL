# WSL for Android (MVP)

App Android em Kotlin + Jetpack Compose que corre uma distribuição Linux
(Alpine 3.25.1, arm64-v8a) sem root, usando **PRoot** e um **terminal PTY**
próprio via shim JNI em C.

> Especificação completa, decisões técnicas e roadmap: [`agents.md`](agents.md).

## Funcionalidades do MVP (v0.1)

- Download do Alpine minirootfs (~4 MB) com progresso, verificação SHA256 e
  extração `.tar.gz` em Kotlin puro (`commons-compress` + `Os.symlink/chmod`).
- Instalação em `filesDir/distros/alpine` com marcador de versão em
  `filesDir/meta/alpine.version` (sem Room no MVP).
- Wrapper PRoot (`ProotCommandBuilder` / `ProotExecutor`): rootfs `-r`,
  bind mounts `/dev`, `/proc`, `/sys`, `-w /root`, `-0`, shell `/bin/sh`.
- PRoot embutido no APK (`jniLibs/arm64-v8a`, `useLegacyPackaging = true`)
  com loader passado por `PROOT_LOADER` e `PATH`/ambiente limpos.
- Terminal interativo: shim PTY JNI (`app/src/main/cpp/pty_shim.c`),
  `TerminalSession` em `Dispatchers.IO`, buffer de texto sem cores ANSI
  (CR, backspace, tabs, CSI básicos, scrollback de 2000 linhas).
- UI Compose: ecrã inicial com estados `NotInstalled`, `Downloading`,
  `Verifying`, `Extracting`, `Ready`, `Error`; ecrã de terminal com campo
  de comando e teclas Ctrl+C / Tab / Esc.

## Estrutura

```
app/src/main/java/com/mdfpva/wslandroid/
  core/proot/        ProotCommandBuilder, ProotExecutor
  core/rootfs/       RootfsDownloader, RootfsExtractor, RootfsPaths, Sha256
  core/terminal/     PtyNative (JNI), TerminalSession, TerminalTextBuffer,
                     Utf8StreamDecoder
  data/repository/   FileDistroRepository
  domain/model/      Distro, DistroCatalog (Alpine 3.25.1), InstallState
  domain/repository/ DistroRepository
  presentation/      WslAndroidApp (NavHost), home/, terminal/, theme/
  AppContainer.kt    Injeção de dependências manual + WslApplication
app/src/main/cpp/    pty_shim.c
app/src/main/jniLibs/arm64-v8a/  libproot*.so, libtalloc.so,
                                 libandroid-shmem.so, libpty_shim.so
scripts/             build-pty-shim.sh
third_party/proot/   Origem, patch, licença (GPL-2.0) e binários PRoot
```

## Compilar

Pré-requisitos: JDK 17, Gradle 9.9.4, Android SDK em `~/android-sdk`
(`platforms;android-36`, `platforms;android-37.2`, `build-tools;37.0.0`),
clang do Termux para recompilar o shim PTY, `$JAVA_HOME` a apontar para o JDK.

```bash
# Shim PTY (só necessário se alterares o pty_shim.c)
bash scripts/build-pty-shim.sh

# Testes unitários + APK debug (no Termux usar em background: ~3-8 min)
export ANDROID_HOME="$HOME/android-sdk"
gradle :app:testDebugUnitTest :app:assembleDebug --console=plain

# Instalar (sem adb)
cp app/build/outputs/apk/debug/app-debug.apk /sdcard/Download/wslandroid-debug.apk
termux-open /sdcard/Download/wslandroid-debug.apk
```

`gradle.properties` está ajustado para dispositivos com pouca RAM
(`-Xmx1536m`, metaspace 768 MB, sem daemon persistente, 2 workers).

## Testes

- Unitários (JVM): `gradle :app:testDebugUnitTest` — 26 testes
  (`RootfsPaths`, `TerminalTextBuffer`, `Utf8StreamDecoder`,
  `ProotCommandBuilder`, `FileDistroRepository`).
- Instrumentados (dispositivo, requer adb): `app/src/androidTest/.../MvpDeviceTest.kt`
  — instalação real do Alpine, comando PRoot não interativo e terminal PTY.

## Licenças e créditos

- Binários PRoot/Termux (`third_party/proot/`) — GPL-2.0, ver
  `third_party/proot/COPYING` e `third_party/proot/README.md`.
- Alpine Linux minirootfs — disponibilizado pela Alpine Linux Development Team.
