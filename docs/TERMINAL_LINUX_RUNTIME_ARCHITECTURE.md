# ShellPilot Android Terminal & Linux Runtime Architecture Report

## PHASE 1 — COMPLETE ARCHITECTURE AUDIT

### 1. Current Terminal Implementation
- **UI Layer**: Jetpack Compose `TerminalPane.kt` using a `LazyColumn` of `TerminalLine` elements and `BasicTextField` for user input, styled with `ShellCodeTextStyles.terminalLine`.
- **Text & Color Parsing**: Custom `AnsiParser.kt` parses standard ANSI 16/256-color escape sequences into Compose `AnnotatedString`.
- **Session Types**:
  - *Non-PTY (discrete command mode)*: Each entered command runs as an isolated execution via `ProotLinuxManager.executeCommand(...)`.
  - *PTY (interactive mode)*: Activated via `startPtySession(...)` which streams characters bidirectionally through `ProotInteractiveSession`.
- **Input & Control**:
  - Interactive input sends raw keystrokes or line strings into process `stdin`.
  - Terminal resizing is mediated via an in-band escape sequence `\u001B]999;resize;rows;cols\u0007` parsed by the guest PTY bridge helper.
  - Interrupts (Ctrl+C) write `\u0003` to `stdin` or destroy the active sub-process.

### 2. Current Shell and Execution Environment
- **Host Execution Mechanism**: Native ARM64 binary `libproot.so` executed via standard Android `java.lang.ProcessBuilder`.
- **Syscall Emulation**: PRoot intercepts guest system calls via `ptrace` and emulates root privileges (`-0`), chroot paths (`-r <rootfs>`), and mounts (`-b /dev -b /proc -b /sys`).
- **Guest Shell**: `/bin/bash` (fallback to `/bin/sh`) inside the isolated Linux rootfs.

### 3. Linux Distribution or Userspace Currently Installed
- **Distribution**: Ubuntu 24.04 LTS ("Noble Numbat") ARM64 base rootfs (`ubuntu-base-24.04.*-base-arm64.tar.gz`).
- **C Library**: GNU C Library (glibc 2.39).
- **Installed Packages**: Core Ubuntu packages plus development tools installed via apt (`curl`, `git`, `ca-certificates`, `build-essential`, `python3`, `python3-pip`, `nodejs`, `npm`).

### 4. Environment Installation and Initialization Process
- Orchestrated by `UbuntuProvisioner.kt`:
  1. *Binary Check*: Verifies presence of `libproot.so`, `libproot-loader.so`, and `libtalloc.so` in `context.applicationInfo.nativeLibraryDir` or extracts them from APK.
  2. *Download*: Fetches Ubuntu 24.04 ARM64 base tarball from `cdimage.ubuntu.com` with SHA-256 verification and HTTP 206 resume support.
  3. *Storage Check*: Ensures sufficient storage (archive size + expanded rootfs estimate + safety margin).
  4. *Extraction*: Uses `TarGzExtractor.kt` to unpack into `ubuntu-rootfs.provisioning`.
  5. *Baseline Configuration*: Stubs `policy-rc.d`, `mandb`, configures `etc/resolv.conf`, installs non-interactive apt configs, and installs `shellpilot-pty.py`.
  6. *Atomic Swap*: Backs up previous rootfs and moves newly provisioned rootfs to `ubuntu-rootfs`, preserving existing `/root/projects`.
  7. *Package Installation*: Runs `apt-get update`, calculates package size, downloads deb packages, and configures them.

### 5. Package Manager and Repository Configuration
- **Package Manager**: Debian `apt-get` and `dpkg`.
- **Repositories**: Official Ubuntu ports (`http://ports.ubuntu.com/ubuntu-ports noble main restricted universe multiverse`).
- **Configuration**:
  - `APT::Install-Recommends "0"`, `APT::Install-Suggests "0"`
  - `DPkg::Lock::Timeout=180` to wait on locks safely.
  - `path-exclude` in `dpkg.cfg.d/01_nodoc` to omit documentation and save storage.

### 6. PATH and Environment Variable Management
- Host variables passed to PRoot:
  - `PROOT_LOADER`: Path to `libproot-loader.so`.
  - `PROOT_TMP_DIR`: Points to `context.cacheDir`.
  - `LD_LIBRARY_PATH`: Includes app native library directory and `/system/lib64`.
- Guest variables:
  - `HOME=/root`, `TMPDIR=/tmp`, `TERM=xterm-256color`, `LANG=C.UTF-8`
  - `PATH=/root/projects/<projectId>/node_modules/.bin:/root/projects/node_modules/.bin:/root/.npm-global/bin:/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin`
  - Non-interactive Debian flags (`DEBIAN_FRONTEND=noninteractive`, etc.).

### 7. Filesystem and Working Directory Configuration
- **Rootfs Location**: `context.filesDir/ubuntu-rootfs`.
- **Project Workspaces**: `context.filesDir/ubuntu-rootfs/root/projects/<projectId>`.
- **Host Bindings**:
  - `-b /dev`, `-b /proc`, `-b /sys`
  - `-b <context.filesDir>:/mnt/app_files`
- **Synchronization**: `LocalWorkspaceFileRepository` reads and writes directly to `ubuntu-rootfs/root/projects/`, ensuring the Android UI File Explorer/Editor and the Linux environment share the exact same physical files.

### 8. Process Creation and Lifecycle Management
- **One-shot Commands**: `ProotLinuxManager.executeCommand(...)` spawns PRoot with `/bin/bash -c "<command>"`, reading stdout/stderr in background threads with a configurable timeout.
- **Interactive Shells**: `ProotLinuxManager.startInteractiveSession(...)` launches `/bin/bash` through `shellpilot-pty.py` (which allocates a pseudo-terminal pair via Python's `pty` module).
- **Background Processes**: `ProotBackgroundProcess` and `ProotBidirectionalProcess` maintain background reader threads and can be interrupted or destroyed.

### 9. Background Execution Implementation
- `AgentBackgroundService`: Android Foreground Service with `DATA_SYNC` / `SPECIAL_USE` service types, holding a partial `PowerManager.WakeLock` while background commands or agent loops are executing.
- `AgentBackgroundBridge`: In-memory state bridge keeping Service, Notification, and ViewModel synchronized.

### 10. Terminal Emulator Integration
- Custom Compose terminal emulator with ANSI color and style parsing (`AnsiParser.kt`).
- PTY sessions allocate an interactive pseudoterminal via Python's `pty.openpty()` inside PRoot.

### 11. Existing Go Bridge or Backend Services
- No native Go daemon or Go bridge binary currently exists on device.
- External backend services consist of Vercel serverless endpoints (`/vercel-backend`) for remote telemetry and catalog lookup.

### 12. Android Permissions and Storage Configuration
- Pure app-private internal storage (`context.filesDir`), complying with Google Play policies (no `MANAGE_EXTERNAL_STORAGE` or deprecated storage permissions).
- Standard permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `WAKE_LOCK`, `POST_NOTIFICATIONS`.

### 13. Communication Between Android, Runtime, and Agent Processes
- The AI Agent (`AgentOrchestrator` -> `FileToolExecutor` -> `AgentToolCall.RunCommand`) dispatches commands through `SandboxTerminalClient.executeCommand(...)`, which executes through `ProotProcessRunner` in the Linux container.
- Both the terminal and the AI agent share the same rootfs, packages, and `/root/projects/<id>` filesystem.

---

### Why the Current Implementation Fails for Certain Operations

1. **Glibc vs Bionic Kernel Mismatches**:
   Desktop Ubuntu binaries assume full Linux desktop kernel features (SysV IPC, epoll behaviors, `/dev/shm`, POSIX thread signals). When running on mobile Android kernels without real root, complex multithreaded binaries (such as Go compiler threads or Node.js native add-ons) can experience syscall translation failures or deadlock under PRoot's userspace `ptrace` tracer.
2. **Heavyweight Initial Setup & Fragility**:
   Downloading and installing Ubuntu base plus full `build-essential` and `nodejs` over `apt-get` downloads hundreds of megabytes of packages. On mobile networks or constrained storage, this frequently encounters apt lock contention, mirror timeouts, or unpacking failures.
3. **PTY Dependency on Python3**:
   The interactive terminal session previously relied entirely on `python3 -u /usr/local/share/shellpilot-pty.py`. If python3 was not yet installed or failed to install, the interactive terminal was unable to launch.
4. **Single-Session Limitation**:
   The existing PTY manager supported only a single active terminal session. If a background build or long-running command was executing, starting a new shell disrupted the previous session.

---

## PHASE 2 — NEW LINUX RUNTIME ARCHITECTURE

The new architecture introduces:
1. **Application-Managed Termux-Compatible Runtime**:
   - Dedicated private prefix directory: `$PREFIX = context.filesDir/usr`.
   - Android Bionic compatibility: binaries designed to run directly or under PRoot on Android ARM64.
   - Clean shell initialization with fallback from native PTY to Python PTY to direct shell.
2. **Lightweight Modular Installer**:
   - Fast, resilient bootstrap installation with SHA-256 verification and storage pre-checks.
   - Core base environment installed first; development tools (Git, Python, Node.js, Go) installable on demand via package management.
3. **Multi-Session Terminal Infrastructure**:
   - Session manager supporting multiple concurrent terminal sessions with tab switching and session restoration.
   - True interactive shell execution with Ctrl+C interrupt, EOF, and window resizing.
4. **Authoritative Unified Process Manager**:
   - Single authoritative process manager coordinating terminal commands, background processes, and AI agent execution.
   - Complete sharing of project filesystem, installed packages, and environment between the AI agent and the user terminal.
5. **Environment Health and Non-Destructive Recovery**:
   - Real-time diagnostic checks, package update detection, and non-destructive reset/reinstall preserving all user workspace projects.
