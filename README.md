# WSL for Android

App Android em Kotlin + Jetpack Compose que corre distribuições Linux
(arm64-v8a) sem root, usando **PRoot** e um **terminal PTY** próprio via
shim JNI em C.

> Especificação completa, decisões técnicas e roadmap: [`agents.md`](agents.md).

## Funcionalidades (v0.4.2)

- **Distro Store** com três distribuições (arm64-v8a):
  - **Alpine 3.25.1** (~4 MB, `.tar.gz`, BusyBox + `apk`)
  - **Ubuntu Base 26.04.1** (~35 MB, `.tar.gz`, `apt` + `bash`)
  - **Debian 13 (trixie)** (~35 MB, `.tar.xz`, rootfs do `proot-distro`)
- Download com progresso, verificação SHA256 e extração `.tar.gz`/`.tar.xz`
  em Kotlin puro (`commons-compress` + `xz` + `Os.symlink/chmod`), com
  proteção contra path traversal/symlinks intermédios e remoção automática de
  diretório de topo único (usado pelo rootfs Debian do proot-distro).
  Hard links do tar são recriados com `Os.link` e, quando o Android os recusa
  (`EACCES` em dados de apps, ex.: Ubuntu), copiados preservando o modo.
- Compatibilidade glibc (Ubuntu/Debian): pequena libraria `liblinkfix.so`
  (`app/src/main/cpp/linkfix.c`, `LD_PRELOAD` via `/etc/ld.so.preload` dentro
  do rootfs) substitui `link()`/`linkat()` por cópia quando o kernel recusa
  hard links; sem isto o `dpkg`/`apt` falha ao criar
  `/var/lib/dpkg/status-old`. É aplicada na instalação e também ao abrir o
  terminal (`ensurePrepared`), corrigindo rootfs já instalados.
- Instalação por distro em `filesDir/distros/<id>` com marcador de versão em
  `filesDir/meta/<id>.version`; gestão de estado por distro (instalar, abrir
  terminal, apagar com confirmação).
- Wrapper PRoot (`ProotCommandBuilder` / `ProotExecutor`): rootfs `-r`,
  bind mounts `/dev`, `/proc`, `/sys`, `-w /root`, `-0`; shell interativo
  `/bin/bash -l` em Ubuntu/Debian e `/bin/sh -l` (BusyBox ash) em Alpine.
- **Armazenamento Android**: a pasta externa privada da app
  (`Android/data/com.mdfpva.wslandroid/files`, via `getExternalFilesDir`) é
  montada em `/mnt/android_storage` em todas as distros, com atalho
  `~/storage`, sem permissões especiais; criada automaticamente se não existir.
- PRoot embutido no APK (`jniLibs/arm64-v8a`, `useLegacyPackaging = true`)
  com loader passado por `PROOT_LOADER` e `PATH`/ambiente limpos.
- Terminal interativo: shim PTY JNI (`app/src/main/cpp/pty_shim.c`),
  `TerminalSession` em `Dispatchers.IO` e emulador `TerminalEmulator`
  (grelha com cursor, scrollback de 2000 linhas, ecrã alternativo
  `?1049h/l`, regiões de scroll, edição de linha/ecrã, SGR com cores
  16/256/truecolor, bold/sublinhado/itálico/inverso).
- Entrada direta no PTY (teclado Android e físico): `TerminalInputView`
  capta `InputConnection` próprio sem caixa de texto visível, envia cada
  tecla/composição como delta (sem autocorreção), trata backspace/Enter/
  setas/Delete/Home/End e tem barra de teclas especiais (Esc, Ctrl, Tab,
  setas, Ctrl+C, Keyboard). Suporta Vim/nano em modo interativo.
- Terminal adaptativo: linhas/colunas medidas com `TextMeasurer`
  (`TerminalMetrics`), reflow com soft-wrap ao rodar/redimensionar, zoom por
  pinça (0,6×–2,5×), scroll manual do histórico e renderização apenas das
  linhas visíveis.
- Seleção/cópia/colagem no terminal: toque longo seleciona a palavra,
  puxadores arrastáveis ajustam início/fim (com auto-scroll nas margens),
  barra contextual **Copy / Paste / Cancel**, e colagem via área de
  transferência do Android.
- Histórico persistente: `HISTFILE=/root/.bash_history` (bash com
  `PROMPT_COMMAND=history -a`; BusyBox ash grava ao sair, com encerramento
  gracioso da sessão).
- UI Compose em inglês: Distro Store com estados `NotInstalled`,
  `Downloading`, `Verifying`, `Extracting`, `Ready`, `Error`; ecrã de
  terminal com renderização colorida, cursor e zoom por pinça.

## Estrutura

```
app/src/main/java/com/mdfpva/wslandroid/
  core/proot/        ProotCommandBuilder, ProotExecutor
  core/rootfs/       RootfsDownloader, RootfsExtractor, RootfsCompression,
                     RootfsPaths, Sha256
  core/terminal/     PtyNative (JNI), TerminalSession, TerminalEmulator,
                     TerminalKeys, TerminalSelection, Utf8StreamDecoder
  data/repository/   FileDistroRepository
  domain/model/      Distro, DistroCatalog (Alpine, Ubuntu, Debian),
                     InstallState
  domain/repository/ DistroRepository
  presentation/      WslAndroidApp (NavHost), distrostore/, terminal/,
                     TerminalInputView, TerminalMetrics, theme/
  AppContainer.kt    Injeção de dependências manual + WslApplication
app/src/main/cpp/    pty_shim.c, linkfix.c (compat hard links glibc)
app/src/main/assets/ liblinkfix.aarch64.so (gerada por build-linkfix.sh)
app/src/main/jniLibs/arm64-v8a/  libproot*.so, libtalloc.so,
                                 libandroid-shmem.so, libpty_shim.so
scripts/             build-pty-shim.sh, build-linkfix.sh
third_party/proot/   Origem, patch, licença (GPL-2.0) e binários PRoot
```

## Compilar

Pré-requisitos: JDK 17, Gradle 9.9.4, Android SDK em `~/android-sdk`
(`platforms;android-36`, `platforms;android-37.2`, `build-tools;37.0.0`),
clang do Termux para recompilar o shim PTY, `$JAVA_HOME` a apontar para o JDK.

```bash
# Build e cópia da APK para /sdcard/Download (recomendado)
make apk

# Testes unitários + build/cópia da APK
make verify

# Abrir o instalador da APK versionada (Termux)
make open

# Alternativa manual:
export ANDROID_HOME="$HOME/android-sdk"
gradle :app:testDebugUnitTest :app:assembleDebug --console=plain

# Shim PTY (só necessário se alterares o pty_shim.c)
bash scripts/build-pty-shim.sh

# Compat hard links glibc (só necessário se alterares o linkfix.c; requer
# headers glibc do guest — ver cabeçalho de scripts/build-linkfix.sh)
bash scripts/build-linkfix.sh

# Instalar (sem adb)
cp app/build/outputs/apk/debug/app-debug.apk /sdcard/Download/wslandroid-debug.apk
termux-open /sdcard/Download/wslandroid-debug.apk
```

`gradle.properties` está ajustado para dispositivos com pouca RAM
(`-Xmx1536m`, metaspace 768 MB, sem daemon persistente, 2 workers).

## Publicação

- Releases GitHub: ver [`docs/PUBLISHING.md`](docs/PUBLISHING.md). Tags `v*`
  executam testes e publicam o APK assinado e checksums; requer configurar
  uma chave persistente nos GitHub Actions secrets.
- F-Droid: metadados iniciais em `fastlane/metadata/android/en-US/`.
  O código original está sob AGPL-3.0-or-later (ver `LICENSE`); antes da
  submissão é necessário substituir/auditar os binários nativos pré-compilados
  e preparar um build reproduzível a partir do código-fonte.

## Testes

- Unitários (JVM): `gradle :app:testDebugUnitTest` — 72 testes
  (`RootfsPaths`, `RootfsCompression`, `RootfsExtractor`,
  `TerminalEmulator`, `TerminalKeys`, `TerminalSelection`,
  `TerminalMetrics`, `Utf8StreamDecoder`, `ProotCommandBuilder`,
  `FileDistroRepository`, `DistroCatalog`).
- Instrumentados (dispositivo, requer adb): `app/src/androidTest/.../MvpDeviceTest.kt`
  — instalação real do Alpine, comando PRoot não interativo e terminal PTY.

## Créditos e licenças

- Binários PRoot/Termux (`third_party/proot/`) — GPL-2.0, ver
  `third_party/proot/COPYING` e `third_party/proot/README.md`.
- Alpine Linux minirootfs — Alpine Linux Development Team.
- Ubuntu Base rootfs — Canonical Ltd. (cdimage.ubuntu.com).
- Rootfs Debian — projeto `termux/proot-distro` (GPL-2.0).
