# PRoot (binário embutido) — proveniência e licença

Os binários em `prebuilt/arm64-v8a/` são o PRoot do **Termux** (fork com os
patches de Android/Bionic do projeto `termux/proot`), versão **5.1.107.105**.
O PRoot é distribuído sob **GPL-2.0** (ver `COPYING` neste diretório).

## Origem

| Item | Valor |
|---|---|
| Fonte | https://github.com/termux/proot/archive/v5.1.107.105.zip |
| SHA256 da fonte | `d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971` |
| Receita de build | `termux-packages/packages/proot/build.sh` (guardada neste diretório) |
| Pacote usado | https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.105_aarch64.deb |
| Toolchain original | Android NDK r30, Bionic (`/system/bin/linker64`) |

O PRoot original é de STMicroelectronics (`proot-me/proot`); o fork do Termux
adiciona as correções necessárias para correr em Android sem root (seccomp,
fake root, loader para contornar as restrições W^X do Android 10+).

## Modificações feitas para embutir no APK

Nenhuma alteração ao código-fonte. Só ao binário ELF, com `patchelf 0.19.3`:

1. `proot` → `libproot.so`
   - `DT_RUNPATH` alterado de `/data/data/com.termux/files/usr/lib` para `$ORIGIN`
   - `DT_NEEDED` `libtalloc.so.2` → `libtalloc.so`
2. `libtalloc.so.2` → `libtalloc.so`
   - `DT_SONAME` alterado para `libtalloc.so`
3. `libandroid-shmem.so` mantido (o soname já era `libandroid-shmem.so`)
4. `libexec/proot/loader` → `libproot_loader.so` (ELF estático aarch64;
   passado ao PRoot pela variável de ambiente `PROOT_LOADER`)
5. `libexec/proot/loader32` não é incluído (MVP só suporta arm64-v8a)

Motivo dos nomes `lib*.so`: o Android só extrai de `jniLibs` para
`nativeLibraryDir` (diretório read-only e executável, obrigatório para
executar em Android 10+) ficheiros com esse padrão.

Os hashes dos binários embutidos estão em `prebuilt/SHA256SUMS`.
