# Android Linux Container (WSL-like) - Agent Instructions

## 🎯 Contexto do Projeto
Estás a ajudar a desenvolver uma aplicação Android nativa que funciona como um "WSL para Android". O objetivo é permitir que o utilizador escolha e execute distribuições Linux completas (Debian, Arch, Ubuntu, Alpine) diretamente no Android, sem necessidade de root, usando PRoot.

**Requisitos Fundamentais:**
1. Escolha e instalação de múltiplas distribuições Linux (rootfs).
2. Execução via PRoot (sem root).
3. Integração total com o sistema de ficheiros do Android (bind mounts).
4. Interface moderna e intuitiva (Jetpack Compose).
5. Emulador de terminal funcional com suporte a cores e interatividade.
6. Capacidade de reajustar-se: a IA deve iterar, testar e corrigir erros de forma autónoma.

---

## 🛠️ Stack Tecnológico

### Frontend / UI
- **Linguagem:** Kotlin (100%)
- **UI Framework:** Jetpack Compose (Material 3)
- **Navegação:** Navigation Compose
- **Arquitetura UI:** MVVM (Model-View-ViewModel) com StateFlow

### Backend / Core
- **Motor Linux:** PRoot (binário estático compilado para ARM64/x86_64)
- **Gestão de Processos:** `java.lang.ProcessBuilder` com suporte a PTY (pseudoterminal)
- **Emulador de Terminal:** Biblioteca customizada ou adaptação de `termux-terminal-view`
- **Rede:** Socket forwarding via `socat` ou scripts shell para expor portas localhost

### Armazenamento
- **Ficheiros do Sistema:** `context.filesDir` (privado, não necessita permissões)
- **Ficheiros do Utilizador:** `context.getExternalFilesDir()` ou Storage Access Framework
- **Configurações:** DataStore (preferências) + Room (metadata de distros instaladas)

---

## 🏗️ Arquitetura do Projeto

### Estrutura de Diretórios

O projeto segue a arquitetura limpa (Clean Architecture) com separação clara de responsabilidades:

com.mdfpva.wslandroid/
├── data/
│   ├── local/
│   │   ├── db/              // Room Database - distros instaladas, configurações
│   │   └── datastore/       // DataStore - preferências do utilizador
│   └── repository/          // Repositórios - DistroRepository, FileSystemRepository
├── domain/
│   ├── model/               // Data classes - Distro, Container, MountPoint
│   └── usecase/             // Casos de uso - InstallDistroUseCase, StartContainerUseCase
├── presentation/
│   ├── distrostore/         // Ecrã de escolha e download de distros
│   ├── container/           // Ecrã de gestão de containers - start/stop/delete
│   ├── terminal/            // Ecrã do emulador de terminal
│   └── filemanager/         // Ecrã de navegação de ficheiros - Android <-> Linux
└── core/
    ├── proot/               // Wrapper do PRoot - ProcessBuilder, bind mounts
    ├── terminal/            // Emulador de terminal - PTY, parsing ANSI
    └── network/             // Port forwarding e gestão de rede

### Camadas da Arquitetura

**1. Presentation Layer (UI)**
- Jetpack Compose para toda a interface
- ViewModels com StateFlow para gestão de estado
- Navegação declarativa com Navigation Compose
- Separação clara entre estado e renderização

**2. Domain Layer (Lógica de Negócio)**
- Casos de uso que encapsulam a lógica principal
- Modelos de domínio puros (sem dependências Android)
- Interfaces para repositórios (inversão de dependência)
- Validação de dados e regras de negócio

**3. Data Layer (Dados e Persistência)**
- Repositórios que implementam interfaces do domain
- Room Database para dados estruturados (distros instaladas)
- DataStore para preferências simples
- Acesso a ficheiros e sistema de ficheiros

**4. Core Layer (Infraestrutura)**
- Wrapper do PRoot com ProcessBuilder
- Emulador de terminal com suporte a PTY
- Gestão de rede e port forwarding
- Utilitários comuns (logging, error handling)

### Fluxo de Dados

UI (Compose) --> ViewModel --> UseCase --> Repository --> DataSource
     |                |            |            |
   State            State       Domain       Data

Camadas:
- UI: State (estado visual)
- ViewModel: State (estado da aplicação)
- UseCase: Domain (lógica de negócio)
- Repository: Data (fonte de dados)

### Princípios de Design

- **Single Responsibility:** Cada classe tem uma única responsabilidade
- **Dependency Inversion:** Depende de abstrações, não de implementações
- **Separation of Concerns:** Separação clara entre UI, lógica e dados
- **Testability:** Código facilmente testável com injeção de dependências
- **Immutability:** Preferir dados imutáveis sempre que possível

---

## 📋 Regras de Código

### Kotlin
- Usar **coroutines** para todas as operações I/O (download, extração, execução de processos).
- Preferir **imutabilidade** (data classes, val em vez de var).
- Usar **sealed classes** para estados (Loading, Success, Error).
- **Tratamento de erros:** Nunca ignorar exceções. Usar `Result<T>` ou `Flow` com operadores de erro.
- **Nomes:** Seguir convenções Kotlin (camelCase para funções/variáveis, PascalCase para classes).

### Jetpack Compose
- Separar **estado** (ViewModel) de **UI** (Composables).
- Usar **State Hoisting** para componentes reutilizáveis.
- Preferir **Lambdas** em vez de passar ViewModels diretamente para Composables.
- Usar **preview** para todos os componentes visuais.

### PRoot e Processos
- **NUNCA** bloquear a thread principal com operações de processo.
- Usar `Dispatchers.IO` para `ProcessBuilder`.
- Implementar **timeout** e **cancelamento** para operações longas (download, extração).
- Fazer **logging** detalhado de todos os comandos PRoot executados (para debug).

---

## 🔧 Contexto Técnico Crítico

### 1. PRoot e Bind Mounts
O PRoot permite montar diretórios do Android dentro do Linux. O comando base é:
```bash
proot \
  -r /data/data/com.mdfpva.wslandroid/files/distros/alpine \
  -b /dev \
  -b /proc \
  -b /sys \
  -w /root \
  -0 \
  /bin/sh
```

**Notas (MVP):**
- O `applicationId`/`namespace` é `com.mdfpva.wslandroid` (o `filesDir` da app é `/data/data/com.mdfpva.wslandroid/files`).
- O Alpine minirootfs só traz BusyBox: **usar `/bin/sh`** (o `apk` pode instalar `bash` depois).
- `-0` (fake root) faz o shell ver-se como root dentro do container.
- Bind mounts de `/sdcard`/`/storage/emulated/0` ficam para a Semana 3-4 (permissões).
- O binário do PRoot é o do Termux (5.1.107.105), embutido em `jniLibs/arm64-v8a` como `libproot.so`, com `libtalloc.so`, `libandroid-shmem.so` e o loader `libproot_loader.so` (via env `PROOT_LOADER`). Ver `third_party/proot/README.md`.
- Variáveis de ambiente necessárias no `ProcessBuilder`: `PROOT_TMP_DIR` (pasta escribível), `PROOT_LOADER`, `HOME=/root`, `TERM=xterm-256color` e `PATH` limpo (sem o PATH do Termux).

**Regras de Bind Mount:**
- O diretório de destino dentro do Linux deve existir (criar com `mkdir -p` antes do mount).
- Usar caminhos absolutos.
- Para ficheiros do Android, usar permissões adequadas (READ_EXTERNAL_STORAGE, MANAGE_EXTERNAL_STORAGE se necessário).

### 2. Distro Store (Download e Extração)
- As distros são fornecidas como `rootfs.tar.gz` ou `rootfs.tar.xz`.
- **NUNCA** usar a Google Play Store para links de download (usar GitHub Releases ou servidor próprio).
- Exemplos de URLs:
  - Alpine: `https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.1-aarch64.tar.gz` (SHA256 em `.sha256` no mesmo diretório: `ec3045bc27d4fdb0a6f4405f7f8a71058477832225c03f853f062e949d442964`)
  - Debian: `http://deb.debian.org/debian/dists/bookworm/main/installer-arm64/current/images/netboot/debian-installer/arm64/rootfs.tar.gz`
  - Arch: `http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz`

**Fluxo de Instalação:**
1. Download do tarball para `context.filesDir/downloads/`.
2. Verificar checksum (SHA256) se disponível.
3. Extrair para `context.filesDir/distros/{distro_name}/`.
4. Criar estrutura de diretórios base (`/mnt/android_storage`, `/tmp`, `/dev`).
5. Registar na base de dados (Room).

### 3. Emulador de Terminal
- **PTY:** o `ProcessBuilder` do Java só fornece pipes, **não** um PTY. O terminal interativo usa um pequeno shim JNI (`openpty`/`fork`/`login_tty`/`execv` em `core/terminal`) que dá ao PRoot um terminal real; o `ProcessBuilder` fica para comandos não interativos.
- Suportar **sequências ANSI** (cores, cursor movement, clear screen). No MVP o parser ANSI é mínimo (sem cores).
- Suportar **PTY** (pseudoterminal) para interatividade (Vim, Nano, htop). Na Semana 3-4, avaliar substituir o renderer pelo `terminal-emulator`/`terminal-view` do Termux (copiado como fonte; os builds JitPack recentes falham).
- Implementar **scrollback buffer** (mínimo 1000 linhas).
- Suportar **teclas especiais** (Ctrl, Alt, Tab, setas).

### 5. Build e SDK (ambiente Termux/aarch64)
- `applicationId`/`namespace`: `com.mdfpva.wslandroid`; `minSdk 26`, `targetSdk 36`, `compileSdk 37` (`compileSdkMinor 2`).
- Stack: AGP 9.5.3 (Kotlin integrado, KGP 2.2.10), plugin Compose `org.jetbrains.kotlin.plugin.compose` 2.5.0, Compose BOM 2026.12.00, JDK 17.
- O `aapt2` do Maven é x86_64 e não corre em aarch64: definir `android.aapt2FromMavenOverride=$PREFIX/bin/aapt2` em `~/.gradle/gradle.properties` (o `aapt2` nativo do Termux é usado).
- `gradle.properties` do projeto limita memória (`-Xmx1280m`, `parallel=false`, `kotlin.compiler.execution.strategy=in-process`) para o LMK do Android não matar o daemon.
- Android SDK em `~/android-sdk` (`cmdline-tools` 19.0, `platforms;android-37.2`, `build-tools;37.0.0`); `local.properties` aponta `sdk.dir`.
- Sem `adb` no dispositivo: instalar o APK com
  `am start -a android.intent.action.VIEW -d file:///.../app-debug.apk -t application/vnd.android.package-archive`.

### 4. Rede e Port Forwarding
- O PRoot partilha a rede com o Android.
- Para expor portas do Linux para o Android (ex: servidor web na porta 8080):
```bash
  # Dentro do Linux
  socat TCP-LISTEN:8080,fork TCP:127.0.0.1:8080
```
- Ou usar `iptables` (se disponível) para redirecionamento.

---

## 🔄 Fluxo de Trabalho e Iteração (Reajustar-se)

### Quando Implementar uma Nova Funcionalidade
1. **Analisar requisitos:** Ler a issue/tarefa e identificar componentes afetados.
2. **Verificar contexto:** Consultar este `agents.md` para entender a arquitetura.
3. **Implementar em camadas:**
   - Domain (modelos e casos de uso)
   - Data (repositórios e fontes de dados)
   - Presentation (ViewModels e Composables)
4. **Testar:** Executar a app e verificar manualmente.
5. **Iterar:** Se houver erros, ler os logs (`logcat`), identificar a causa e corrigir.

### Quando Corrigir um Bug
1. **Reproduzir:** Entender os passos para reproduzir o erro.
2. **Analisar logs:** Usar `adb logcat | grep "com.mdfpva.wslandroid"` para filtrar logs relevantes.
3. **Isolar o problema:** Identificar se é UI, lógica de negócio, ou problema do PRoot.
4. **Corrigir:** Fazer a mudança mínima necessária.
5. **Verificar:** Testar se o bug foi resolvido e se não introduziu novos problemas.

### Quando Reajustar a Arquitetura
- Se uma funcionalidade estiver difícil de implementar, **refatorar** para seguir melhor a arquitetura MVVM.
- Se o código estiver duplicado, **extrair** para um caso de uso ou repositório.
- Se houver problemas de performance, **otimizar** (usar coroutines, caching, lazy loading).

---

## 🧪 Comandos Úteis para Desenvolvimento

### Build e Run
```bash
# Build debug
./gradlew assembleDebug

# Install no dispositivo conectado
./gradlew installDebug

# Run (build + install + launch)
./gradlew run
```

### Debug e Logs
```bash
# Ver logs da app em tempo real
adb logcat | grep "com.mdfpva.wslandroid"

# Ver logs do PRoot (se ativado)
adb logcat | grep "proot"

# Listar dispositivos conectados
adb devices

# Reiniciar o ADB server
adb kill-server && adb start-server
```

### Testes
```bash
# Executar testes unitários
./gradlew test

# Executar testes de UI (Espresso)
./gradlew connectedAndroidTest
```

### Limpeza
```bash
# Limpar build
./gradlew clean

# Limpar cache do Gradle
./gradlew --stop
rm -rf .gradle
rm -rf build
```

---

## ⚠️ Limitações e Considerações

### Sem Root
- **NÃO** tentar usar `chroot` (requer root).
- **NÃO** tentar aceder a `/dev/kvm` (virtualização não disponível sem root).
- **NÃO** tentar usar `systemd` (não suportado no PRoot).

### Performance
- O PRoot tem overhead de performance (tradução de chamadas de sistema).
- Operações de I/O intensivas (compilação, extração de tarballs grandes) serão lentas.
- Para melhorar performance, usar `proot -k` (kernel compatibility mode) se disponível.

### Permissões
- Para aceder a `/storage/emulated/0`, a app precisa de `READ_EXTERNAL_STORAGE` (Android 10-) ou `MANAGE_EXTERNAL_STORAGE` (Android 11+).
- Usar Storage Access Framework para acesso a ficheiros específicos se possível.

---

## 📚 Recursos de Referência

- **PRoot:** https://proot-me.github.io/
- **Termux:** https://termux.dev/
- **Jetpack Compose:** https://developer.android.com/jetpack/compose
- **Kotlin Coroutines:** https://kotlinlang.org/docs/coroutines-guide.html
- **Android Developers:** https://developer.android.com/

---

## 🎯 Checklist de Qualidade

Antes de submeter código, verificar:
- [ ] Código compila sem warnings
- [ ] UI está responsiva (testar em diferentes tamanhos de ecrã)
- [ ] Estados de loading/error estão tratados
- [ ] Logs de debug estão removidos ou condicionais
- [ ] Testes unitários passam (se aplicável)
- [ ] Documentação está atualizada (KDoc para funções públicas)
- [ ] Código segue as regras de estilo Kotlin (ktlint)

---

## 🚀 Próximos Passos (Roadmap)

1. **MVP (Semana 1-2):** ✅ concluído (`mvp-v0.1`)
   - Implementar download e extração de Alpine Linux (menor rootfs).
   - Criar wrapper básico do PRoot.
   - Implementar emulador de terminal simples (sem cores, com PTY via shim JNI).

2. **Funcionalidades Core (Semana 3-4):** 🔄 em curso (`v0.4.2`)
   - ✅ Adicionar suporte a múltiplas distros (Debian, Ubuntu).
   - ✅ Implementar bind mounts para ficheiros do Android (`/mnt/android_storage`
     via `getExternalFilesDir`, atalho `~/storage`).
   - ✅ Melhorar emulador de terminal (cores, PTY, reflow, zoom pinça,
     seleção/cópia/colagem, histórico persistente).

3. **Polimento (Semana 5-6):**
   - ✅ Criar UI moderna com Jetpack Compose (Distro Store + terminal).
   - ⏳ Implementar gestor de ficheiros visual.
   - ⏳ Adicionar suporte a port forwarding.

4. **Avançado (Semana 7+):**
   - Suporte a interface gráfica (Termux:X11 integration).
   - Marketplace de distros (download automático de rootfs).
   - Backup e restore de containers.

5. **Publicação e distribuição (`v0.4.2`):**
   - ✅ Licença AGPL-3.0-or-later para o código original, aviso legal na app
     e metadados iniciais em inglês.
   - ✅ Workflow de CI/GitHub Release e verificação por `make verify`.
   - ⏳ Configurar uma chave de assinatura persistente e os GitHub Actions
     secrets; só depois publicar uma tag de Release.
   - ⏳ Definir a migração dos APKs debug para a assinatura oficial sem perder
     os rootfs instalados (backup/export antes da primeira instalação oficial).
   - ⏳ Para F-Droid: incluir/obter fonte completa de PRoot e das bibliotecas
     nativas, compilar tudo de forma reproduzível e auditar as licenças.
   - ⏳ Preparar e submeter a receita de build ao repositório `fdroiddata`.
