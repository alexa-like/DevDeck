# ShellPilot Engineering Fix & Capability Roadmap

This document outlines the implementation plan for resolving identified defects in ShellPilot's CLI provider subsystem and expanding the platform's runtime, agent, desktop-bridge, and developer-tooling capabilities through structured engineering milestones.

---

## Executive Summary

ShellPilot currently provides a strong foundation for mobile software development: an app-private Ubuntu 24.04 ARM64 PRoot environment (`ProotLinuxManager.kt`), a Claude Agent SDK Node.js bridge with MCP and HITL diff approvals (`ClaudeAgentEngine.kt`, `bridge.mjs`), multi-provider HTTP/BYOK routing (`ProviderModelRouter.kt`), GitHub Device Flow & PR management, an in-app browser controller, local loopback live previews, and a biometric-gated Keystore vault (`SecureKeyVault.kt`).

However, an audit of the CLI subsystem and platform capabilities shows two priorities:
1. **Immediate Stabilization (Milestone 1):** Fixing routing, streaming, lazy initialization, process cancellation, and interactive PTY sign-in bugs in the `CLI_BACKED` pipeline (`CliProviderRegistry.kt`, `CliModelAdapter.kt`, `CliProcessExecutor.kt`, `ProviderModelRouter.kt`, `LiveAgentLlmClient.kt`, `CliProvidersPane.kt`).
2. **Platform Expansion (Milestones 2–6):** Consolidating multi-CLI agent harnesses, reducing Linux bootstrap footprint with modular Termux-compatible and optional rooted chroot tiers, introducing a desktop companion bridge (`Connect PC`), enabling installable developer skill packs and mini-apps, and adding hardware/GUI bridges while preserving ShellPilot's security boundaries and release contract (`AGENTS.md`).

---

## Milestone 1 — CLI Provider System Stabilization & Bug Fixes

**Goal:** Make all existing CLI-backed flows (`opencode`, `kilo`, `ProviderAuto`, `GlobalAuto`, `SpecificModel`, interactive login, model probing, and cancellation) reliable, clean, and free of regressions.

### 1.1 Fix `ProviderAuto` / `GlobalAuto` Tool-Mode Routing Contradiction
- **Current Defect:**
  - `ProviderModelRouter.supportsToolCalling` (`ProviderModelRouter.kt:792–793`) unconditionally returns `false` for `LlmProviderType.CLI_BACKED`, and `OpenCodeKiloCliAdapter.parseModelsVerboseOutput` (`CliModelAdapter.kt:669, 719`) hardcodes `supportsToolCalling = false`.
  - In `ProviderModelRouter.resolveCandidates`, `ProviderAuto` constructs `CLI_BACKED` candidates using `cliTask = task.copy(requiresTools = false, requiresVision = false)` (`lines 294–316`), but then falls through to the shared `healthy` filter (`lines 507–518`), which drops all candidates where `!supportsToolCalling(...)` whenever `disallowNonToolModels` is `true` (`AgentMode.BUILD` or action-classified prompts).
  - As a result, `LiveAgentLlmClient.buildCliPrompt` and `parseCliToolCalls` (`LiveAgentLlmClient.kt:869–887, 988–1052`) are unreachable in `ProviderAuto` and `GlobalAuto` during `BUILD` mode.
- **Planned Fix:**
  1. Explicitly model CLI XML-bridge tool support in `ProviderModelRouter.supportsToolCalling` (or distinguish native JSON function calling from XML tool-bridge capability via a dedicated flag on `SavedProviderConfig` / `CliProviderDefinition`) so `ProviderAuto` for `CLI_BACKED` is not wiped out by the `healthy` filter in `BUILD` mode.
  2. Decide and enforce clear `GlobalAuto` precedence: keep HTTP tool-capable BYOK/free providers prioritized first, and allow ready `CLI_BACKED` providers as an explicit fallback tier (or selectable toggle) rather than silently filtering them out when `buildCliPrompt` supports `AgentMode.BUILD`.
- **Target Files:** `ProviderModelRouter.kt`, `CliModelAdapter.kt`, `CliProviderRegistry.kt`.

### 1.2 Prevent Raw `<shellpilot_tool_call>` XML Streaming Leaks
- **Current Defect:**
  - `OpenCodeKiloCliAdapter.runStreamingTurn` (`CliModelAdapter.kt:394–399`) emits every JSON `"text"` delta directly as `LlmStreamEvent.TextDelta`.
  - `AgentOrchestrator.runLiveLlmLoop` (`AgentOrchestrator.kt:1002–1031`) appends `TextDelta` live into the chat bubble, while `LiveAgentLlmClient.parseCliToolCalls` (`LiveAgentLlmClient.kt:886–887, 1030–1052`) only strips `<shellpilot_tool_call>...</shellpilot_tool_call>` after the full CLI process completes.
- **Planned Fix:**
  1. Add a lightweight stateful streaming tag filter (buffering when `<shellpilot_tool_call>` opens until `</shellpilot_tool_call>` closes) in `LiveAgentLlmClient` / `CliProviderRegistry` before emitting `LlmStreamEvent.TextDelta` to the UI.
  2. Optionally emit `LlmStreamEvent.ToolCallStarted` as soon as a complete `<shellpilot_tool_call>` tag is parsed so the UI shows structured tool progress instead of raw XML/JSON.
- **Target Files:** `LiveAgentLlmClient.kt`, `CliModelAdapter.kt`, `AgentOrchestrator.kt`.

### 1.3 Fix Broken Lazy-Probe Fallback in `refreshModels()` & `testPrompt()`
- **Current Defect:**
  - `_runtimeStates` (`CliProviderRegistry.kt:49–54`) initializes every adapter key with `CliInstallStatus.UNKNOWN` and `resolvedBinaryPath = null`.
  - `refreshModels` (`line 414`) and `testPrompt` (`line 655`) use `_runtimeStates.value[cliId] ?: refreshProviderUnlocked(cliId)`. Because the map key always exists, `refreshProviderUnlocked(cliId)` is never called, causing immediate `MISSING_BINARY` failures if invoked before `refreshAll()`.
- **Planned Fix:**
  - Align `refreshModels` and `testPrompt` with `startInteractiveLogin` (`line 508`) and `runStreamingTurnForProvider` (`lines 784–791`): trigger `refreshProviderUnlocked(cliId)` whenever `state.resolvedBinaryPath == null`, `installStatus == UNKNOWN`, `authStatus == UNKNOWN`, or `installStatus == PROOT_NOT_READY && executor.checkEnvironment().isReady`.
- **Target Files:** `CliProviderRegistry.kt`.

### 1.4 Scope Cancellation to the Active Turn Handle
- **Current Defect:**
  - `CliProviderRegistry.runStreamingTurnForProvider` (`CliProviderRegistry.kt:829–832`) catches `CancellationException` and calls `executor.cancelAllActive()`, terminating **all** active CLI processes (including concurrent model refreshes, installs, or health checks) rather than only the cancelled turn.
- **Planned Fix:**
  - Rely on `ProotCliProcessExecutor.runStreaming` (`CliProcessExecutor.kt:261–270, 284–287`), which already cancels only its own process `handle` on coroutine cancellation, or track a per-execution handle ID in `CliProcessExecutor` instead of calling `cancelAllActive()` on single-turn cancellation. Reserve `cancelAllActive()` strictly for global abort/teardown (`MainUiEvent.AbortAgent`, `MainViewModel.onCleared`).
- **Target Files:** `CliProviderRegistry.kt`, `CliProcessExecutor.kt`.

### 1.5 Interactive CLI Auth (`CliAuthSessionDialog`) Reliability Fixes
- **Current Defects:**
  - **PTY Size Mismatch:** `ProotCliProcessExecutor.startInteractive` uses `cols = 80, rows = 28` (`CliProcessExecutor.kt:313–314`), while `CliProviderRegistry` initializes `VtTerminalEmulator(initialCols = 76, initialRows = 22)` (`CliProviderRegistry.kt:527, 870`), causing line-wrap and cursor-offset glitches on TUI menus.
  - **Sticky False-Positive `needsTextInput`:** `handleAuthChunk` (`CliProviderRegistry.kt:907, 914`) sets `needsInput = true` whenever `tailLower.contains(":")` and latches it permanently via `|| current.needsTextInput`, so `https://...` URLs or timestamps force the manual input box on.
  - **Missing Localhost OAuth URLs:** `URL_REGEX` (`CliProviderRegistry.kt:999`) matches only `https://`, missing `http://localhost:...` and `http://127.0.0.1:...` callback URLs.
  - **Handle Teardown Race:** `activeAuthHandle` (`CliProviderRegistry.kt:60`) is unsynchronized; an exiting PTY's `scope.launch` in `onExit` (`lines 548–550`) can null out a newly opened login session's handle.
- **Planned Fix:**
  1. Synchronize PTY columns/rows between `ProotCliProcessExecutor.startInteractive` and `VtTerminalEmulator` (e.g., `80x28` or dynamically measured viewport dimensions via `resize`).
  2. Strip URLs before checking prompt punctuation for `needsTextInput`, and avoid latching `:` on non-prompt lines.
  3. Update `URL_REGEX` to match `https?://[^\s\)\]>\"']+` (preserving existing host/scheme validation before opening).
  4. Track an explicit `authSessionToken` / `AtomicReference` for `activeAuthHandle` so stale `onExit` callbacks only clear their own session.
- **Target Files:** `CliProviderRegistry.kt`, `CliProcessExecutor.kt`, `CliProvidersPane.kt`.

### 1.6 Adapter, Probe & UI Hygiene Fixes
- **Token Summation:** Accumulate (`+`) `inputTokens` and `outputTokens` across multiple `"step_finish"` events instead of overwriting (`CliModelAdapter.kt:414–415`).
- **Redundant Finish Branch:** Remove the identical `if (!streamFinished) ... else ...` branch (`CliModelAdapter.kt:449–453`).
- **Avoid Heavy Startup/Sweep CLI Spawns:** Gate `ModelAutoProbeCoordinator` sweeps (`LiveAgentLlmClient.probeModelQuick`, `lines 345–366`) so automatic background probes do not launch heavyweight PRoot Node.js CLI processes unless explicitly requested by the user (`Test` button or CLI-specific check).
- **Persist Default Model on `"Use"` Tap:** In `CliProvidersPane.kt` (`lines 594–608`), persist `defaultModel = model.id` via `SaveCliProviderConfig` alongside `SelectChatModel`.
- **Clean Error/Model State Reset:** Clear stale `discoveredModels` when binary detection reports `MISSING` or `PROOT_NOT_READY`, and record `ModelTestStatus.FAILED` in `testPrompt`'s `catch (t: Throwable)` block (`CliProviderRegistry.kt:750–762`).

**Milestone 1 Exit Criteria:**
- Existing CI-gated tests pass (`CliProviderRegistryAndGatingTest`, `OpenCodeAndKiloAdapterTest`, `CliProvidersUiTest`, `ProviderRoutingAndModelsTest`).
- New unit tests verify: `ProviderAuto` in `BUILD` mode routes to ready CLI models; `<shellpilot_tool_call>` blocks are suppressed from live `TextDelta` emissions; `refreshModels`/`testPrompt` probe lazily from `UNKNOWN`; cancelling one turn leaves concurrent CLI processes alive; `http://127.0.0.1` login URLs and `80x28` VT frames render accurately.

---

## Milestone 2 — Unified Multi-CLI Agent Harness Support

**Goal:** Expand ShellPilot from two tool-disabled CLI wrappers (`opencode`, `kilo`) plus a standalone Claude SDK bridge into a unified, extensible CLI agent layer covering major coding CLIs with native tool execution under ShellPilot's workspace and HITL safety controls.

### What ShellPilot Currently Lacks
- Native `CliModelAdapter` implementations for **Codex CLI**, **Gemini CLI**, **Claude Code CLI** (direct CLI wrapper alongside the bundled `@anthropic-ai/claude-agent-sdk` bridge), and **DeepSeek / open-agent harnesses**. (Currently `MainViewModelSandboxAndRuntime.kt:965–968` recognizes `claude`, `codex`, and `gemini` only for interactive terminal PTY launching.)
- Unified native-tool / MCP bridge mode for non-Claude CLIs: currently OpenCode and Kilo are forced into text-only mode (`TOOLS_DISABLED_CONFIG_JSON`), forfeiting native multi-file context engines, ripgrep/glob pipelines, and structured tool streaming.

### Implementation Plan
1. **Standardize `CliAgentBridgeMode` in `CliProviderModels.kt`:**
   - Support two execution modes per CLI adapter:
     - `TEXT_BRIDGE` (current XML/JSON fallback for chat-only or restricted CLIs).
     - `MANAGED_MCP_HOOKS` (preferred for coding agents in `BUILD` mode): configure the CLI's MCP server / permission hook (similar to `bridge.mjs`'s `shellpilot` MCP server and `canUseTool` gate) so file edits and shell commands flow through `PermissionGateManager` and `DiffApprovalSheet` instead of bypassing HITL or running via text XML prompts.
2. **Add First-Class CLI Adapters (`data/cli/`):**
   - `CodexCliAdapter`: detect binary (`codex`), auth status, streaming JSONL event mapping, workspace `--cd` / `--sandbox` flags, and interactive login.
   - `GeminiCliAdapter`: detect binary (`gemini`), OAuth/API auth state, streaming JSON output mapping, and MCP wiring.
   - `ClaudeCodeCliAdapter`: unify direct `claude` CLI binary detection/auth with the existing `ClaudeAgentEngine` / `ProotClaudeBridgeTransport` so users see consistent install/auth status and version diagnostics in Settings → CLI Providers.
3. **Structured Tool-Call Rendering in Chat:**
   - Map native CLI tool events (`Read`, `Edit`, `Write`, `Bash`, `Search`) into `AgentToolCall` cards and `ExecutionPlanStep` updates in `AgentOrchestrator`, matching the UX already built for `ClaudeAgentEngine`.

**Milestone 2 Exit Criteria:**
- Users can install, authenticate, configure, and run OpenCode, Kilo Code, Codex, Gemini CLI, and Claude Code from a unified CLI Providers registry with live tool cards and HITL diff approvals.

---

## Milestone 3 — Lightweight Modular Linux Runtime & High-Speed Rooted Chroot Option

**Goal:** Eliminate heavyweight ~2 GiB Ubuntu PRoot setup friction by completing the Termux-compatible modular runtime (already partially scaffolded) and adding an optional rooted chroot execution backend for native compilation performance.

### What ShellPilot Currently Lacks
- **Lightweight Bootstrap Tier (~30–50 MB minimal vs. full dev stack):** Currently `ProotLinuxManager` + `UbuntuProvisioner` (`README.md:24–26`) require downloading the Ubuntu Base rootfs plus full `apt-get` dev packages (~2 GiB free storage preflight), which is slow and brittle on mobile connections. While `TermuxBootstrapInstaller.kt`, `TermuxRuntimeConfig.kt`, and `LinuxRuntimeManager.kt` exist as scaffolding, `TermuxBootstrapInstaller.installEnvironment()` (`lines 132–213`) only creates directories and writes `/etc/resolv.conf`—it does not download/extract `BOOTSTRAP_ARM64_URL` or run `pkg` installs.
- **Rooted Chroot Runtime Backend:** PRoot `ptrace` syscall interception incurs significant CPU/syscall overhead on large builds (`cargo`, `gradle`, `go`, `clang`) and can hit glibc/Bionic translation edge cases (`docs/TERMINAL_LINUX_RUNTIME_ARCHITECTURE.md:91–92`). There is no optional `su` + `chroot` execution driver for rooted devices.

### Implementation Plan
1. **Two-Tier Runtime Provisioning UI & Backend:**
   - **Minimal Mode (~35 MB):** Complete `TermuxBootstrapInstaller` to fetch, SHA-256 verify, and extract the Bionic-native ARM64 minimal bootstrap (`bash`, `coreutils`, `curl`, `ca-certificates`, `pkg`/`apt`) into app-private `$PREFIX` without requiring full Ubuntu glibc PRoot upfront.
   - **Full Ubuntu / Toolchain Mode (~350 MB+):** Keep Ubuntu 24.04 ARM64 PRoot with on-demand modular toolchain packs (`git`, `python3`, `nodejs`, `golang`, `clang`/`build-essential`) triggered via `LinuxRuntimeManager.installToolchainPackage`.
2. **Optional Rooted `chroot` Execution Driver:**
   - Add a `ChrootExecutionDriver` behind an explicit user opt-in toggle in Settings → Sandbox (gated by `su` availability check and clear security warning).
   - Bind-mount `/dev`, `/proc`, `/sys`, `/dev/pts`, and `/root/projects` cleanly on start and teardown cleanly on exit, sharing the exact same `ubuntu-rootfs` and `/root/projects/<id>` workspace path contract.
3. **Complete Multi-Session Terminal Restoration:**
   - Finish wiring `LinuxSessionManager` across `TerminalPane.kt` so multiple concurrent PTY tabs (shell, dev server, interactive CLI TUI) run independently without interrupting background tasks.

**Milestone 3 Exit Criteria:**
- Fresh install reaches a working shell in `< 60s` on minimal bootstrap mode without 2 GiB storage requirement.
- Rooted devices can opt into `chroot` execution with measurable build speedup and automatic fallback to PRoot when unrooted.

---

## Milestone 4 — Desktop Companion Bridge (`Connect PC`) & Remote Browser Relay

**Goal:** Enable mobile-to-desktop offloading so developers can use ShellPilot on Android as a portable control plane for heavier builds, IDE sessions, and desktop browser testing running on their workstation.

### What ShellPilot Currently Lacks
- **PC / VS Code Companion Bridge:** ShellPilot supports cloud sandboxes (`SandboxProviderClient`) and local PRoot, but has no local-network / tunneled companion bridge to connect to a user's own PC or VS Code workspace.
- **Desktop Browser Extension Relay:** `BrowserControllerService` only controls an in-app Android `WebView`, with no relay to drive a desktop Chrome instance when running remote/PC workflows.

### Implementation Plan
1. **Desktop Companion Daemon / VS Code Extension (`shellpilot-pc-bridge`):**
   - Expose an authenticated WebSocket/HTTP JSON-RPC bridge (paired via QR code or one-time device token over LAN/Tailscale/tunnel) implementing ShellPilot's `SandboxTransport` and `WorkspaceFileRepository` contracts.
   - Support two modes:
     - **VS Code Extension:** Mirrors active workspace files, terminal PTYs, Git status, and agent turns directly with the desktop editor.
     - **Standalone Headless / Browser UI:** Runs on Linux/macOS/Windows workstations without requiring VS Code.
2. **Android Pairing & Switching (`Sandbox` Settings + Top Bar Indicator):**
   - Register paired PC nodes in `SavedSandboxProviderConfig` alongside local PRoot and cloud sandboxes, persisting only encrypted session tokens in `SecureKeyVault` (never raw credentials).
   - Route `RunCommand`, file reads/writes (through `PathSanitizer` + desktop root confinement), and CLI agent invocations transparently to the paired PC when selected.
3. **Optional Desktop Browser Extension Relay:**
   - Extend `BrowserAutomationPort` (`domain/browser/BrowserAutomationPort.kt`) so `BrowserToolPlugins` (`browser_observe`, click, form fill, screenshot, console assertion) can target either the local Android `WebView` or a paired desktop Chrome extension session.

**Milestone 4 Exit Criteria:**
- Android client pairs with a desktop daemon via QR/token, browses remote workspace files, opens a bidirectional PTY terminal on the PC, and runs build/test commands through the existing HITL approval flow.

---

## Milestone 5 — Installable Skill Packs, On-Device Mobile Build Templates & Mini-Apps Runtime

**Goal:** Turn ShellPilot's connector/preview layer into a composable ecosystem of verifiable skill packs, mobile build workflows, and lightweight self-hosted HTML/CSS/JS utility mini-apps.

### What ShellPilot Currently Lacks
- **Downloadable Verified Skill Plugins:** `CuratedConnectorCatalog` + `McpClient` handle HTTP/MCP connectors, but there is no package format for installable local skill bundles (e.g., an Android/Kotlin/Compose/Flutter build skill, APK analyzer/reverse-engineering skill, or domain toolpacks with checksum verification and scoped permissions).
- **Mini-Apps Container (`.spapp` / HTML-CSS-JS Sandbox):** `LocalLoopbackPreviewServer` serves active project previews, but there is no dedicated launcher for standalone signed/sandboxed micro-apps (e.g., habit tracker, scratchpad, API tester, regex helper) with scoped storage/notification APIs.

### Implementation Plan
1. **Skill Package Manifest & Verifier (`data/connector/`):**
   - Define a `shellpilot-skill.json` manifest (name, version, SHA-256 content digest, required permissions such as `filesystem_read`, `terminal_exec`, `browser_control`, `network`, and prompt/MCP tool definitions).
   - Enforce `PermissionGateManager` scope checks before any installed skill executes a tool or accesses workspace paths.
2. **First-Party Developer Skill Packs:**
   - **Mobile Build Pack (`android-dev`):** Preconfigured templates and Gradle/Flutter/React Native environment checks inside the Linux container.
   - **APK & Binary Inspection Pack (`apk-inspect`):** `apktool`/`jadx`/manifest inspection commands wired as read-only agent tools.
3. **Sandboxed Mini-Apps Runtime:**
   - Add an isolated `WebView` mini-app runner (`WebViewSanitizer`-hardened, origin-isolated per app ID, explicit permission grants for local storage and notifications) accessible from the workspace switcher.
   - Allow the AI agent in `BUILD` mode to scaffold, install, and launch mini-apps directly inside ShellPilot.

**Milestone 5 Exit Criteria:**
- Users can install, verify checksums, grant/revoke permissions, and uninstall skill packs from Settings → Connectors.
- Mini-apps launch in isolated containers with scoped storage and zero access to `SecureKeyVault` or workspace secrets.

---

## Milestone 6 — Linux GUI Display (`X11`) & Device Hardware Bridges

**Goal:** Enable optional graphical Linux tooling and controlled Android device integration for CLI workflows while maintaining Google Play policy compliance.

### What ShellPilot Currently Lacks
- **Linux X11 Display Forwarding:** No embedded X11 display server or Wayland/Xwayland surface for running GUI Linux apps (browsers, desktop IDEs, plotting tools, Tkinter/Qt apps) launched from the Ubuntu/Termux environment.
- **Controlled Hardware/OS CLI Bridge (`shellpilot-api`):** CLI scripts inside the Linux sandbox cannot query Android clipboard, notifications, camera/photo picker, or sensors through a permission-gated bridge.

### Implementation Plan
1. **Permission-Gated Local IPC Bridge (`shellpilot-api`):**
   - Add a localhost/Unix-socket CLI helper installed into `/usr/local/bin/shellpilot-api` inside the guest runtime, authenticated per-session via an ephemeral token.
   - Expose Play-Policy-compliant actions (`clipboard`, `toast/notification`, `share`, `sensor-read`, `photo-pick` via `ActivityResultContracts.PickVisualMedia`), each gated by runtime Android permissions and an operator consent prompt in `PermissionGateManager`.
2. **Optional Embedded X11 Viewer Activity/Tab:**
   - Integrate a modular X11 display client view supporting `DISPLAY=:0` inside PRoot/chroot so GUI Linux developer tools render inside a dedicated ShellPilot tab with touch-to-pointer mapping and hardware/soft keyboard support.

**Milestone 6 Exit Criteria:**
- Guest CLI scripts can invoke `shellpilot-api` actions only when explicitly enabled and approved by the operator.
- Basic X11 applications started in the Linux terminal render interactively inside ShellPilot without impacting background agent stability.

---

## Cross-Cutting Constraints & Verification Plan (Per `AGENTS.md`)

All work across Milestones 1–6 must preserve the repository's release and safety invariants:
1. **Package & Signing Identity:** Never change `applicationId = "com.shellpilot.app"`, release signing configuration, or certificate verification checks in `.github/workflows/build-apk.yml`.
2. **Security & Secrets:** Never log tokens/keys/OAuth codes; confine all file operations via `PathSanitizer`; preserve HITL approval gates for mutating operations; increment Room database versions with non-destructive migrations whenever schemas change (`ShellPilotDatabase.kt`).
3. **Local Verification (No Local APK Builds):**
   - Verify Kotlin compilation without packaging APKs:
     ```sh
     ./gradlew --no-daemon :app:compileDebugKotlin
     ```
   - Run the CI-gated unit test selection (and expand it as new CLI adapters/routers are added):
     ```sh
     ./gradlew --no-daemon :app:testDebugUnitTest \
       --tests "com.shellpilot.app.ProotRuntimeAndProvisionerTest" \
       --tests "com.shellpilot.app.AppUpdateClientTest" \
       --tests "com.shellpilot.app.PathSanitizerTest" \
       --tests "com.shellpilot.app.WorkspacePersistenceAndEventsTest" \
       --tests "com.shellpilot.app.ThemesAndChatRedesignTest" \
       --tests "com.shellpilot.app.MainViewModelTest" \
       --tests "com.shellpilot.app.GitHubOAuthDeviceFlowTest" \
       --tests "com.shellpilot.app.ProviderRoutingAndModelsTest" \
       --tests "com.shellpilot.app.VercelAndBackendIntegrationTest" \
       --tests "com.shellpilot.app.OpenCodeAndKiloAdapterTest" \
       --tests "com.shellpilot.app.CliProviderRegistryAndGatingTest" \
       --tests "com.shellpilot.app.CliProvidersUiTest"
     ```
   - Verify backend changes via:
     ```sh
     node --test vercel-backend/tests/backend.test.mjs
     ```
   - Delegate signed release APK generation and `apksigner` fingerprint verification exclusively to GitHub Actions.
