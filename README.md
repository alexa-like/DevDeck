<div align="center">

# DevDeck

### Your development workspace, in your pocket.

Build and manage software projects from Android with an AI agent, project files, a Linux terminal, GitHub tools, and previews in one workspace.

<br />

<img src="docs/images/devdeck-agent-workspace.jpg" alt="DevDeck Android workspace showing an AI agent working through project tasks" width="320" />

<br />

**An AI-powered workspace for taking your projects further, wherever you are.**

</div>

<div align="center">

[Features](#designed-for-building) · [Getting started](#build-locally) · [Automated builds](#automated-builds) · [GitHub sign-in](#direct-github-sign-in)

</div>

## Designed for building

| <div align="center">🤖<br /><strong>AI agent</strong></div> | <div align="center">📁<br /><strong>Project workspace</strong></div> | <div align="center">⌘<br /><strong>Linux terminal</strong></div> |
| --- | --- | --- |
| Work through tasks with an agent, review changes, and control approvals. | Browse and edit your project files right from your phone. | Use an app-private Ubuntu environment with familiar developer tools. |

| <div align="center">🐙<br /><strong>GitHub</strong></div> | <div align="center">◉<br /><strong>Live previews</strong></div> | <div align="center">🔐<br /><strong>Private by design</strong></div> |
| --- | --- | --- |
| Connect repositories and manage branches and pull requests. | Preview supported projects as you work. | Provider keys are stored in the Android Keystore. |

Some integrations require credentials or a compatible sandbox configured by the user.

## Deployment

The Android APK is built and verified by GitHub Actions. Builds are retained as private, short-lived workflow artifacts and are not published to a separate download repository. The Vercel deployment hosts the optional backend API and does not distribute APKs.

### Ubuntu / Termux-style Linux runtime

The Linux environment runs inside DevDeck's app-private Ubuntu 24.04 ARM64 PRoot rootfs; it does not install or modify the separate Termux app. Initial setup downloads the Ubuntu Base archive, checks it against Ubuntu's adjacent `SHA256SUMS` file, then extracts and configures it. Interrupted downloads can resume when the server supports byte ranges. Setup preflights storage and needs at least about 2 GiB for rootfs expansion, plus the archive and existing project files.

Reinstalling Ubuntu stages and validates the replacement before activating it, and preserves files under `/root/projects`. Linux setup installs general developer tools (curl, Git, Python, Node.js/npm, and build tools) only; it does not install or require Claude Code, Codex, or other AI command-line clients. Setup refreshes package lists, calculates the required package archive size when apt can report it, downloads archives into apt's reusable cache, configures packages, and verifies that all requested packages are installed. Package-list downloads are additional and vary by mirror. Pause takes effect after the current safe setup step completes; it never kills dpkg mid-transaction. Apt waits up to three minutes for another package operation, and setup errors explicitly advise against deleting lock files. The built-in runtime diagnostic checks Ubuntu and those general tools. DevDeck's in-app AI provider integration is separate from the Linux runtime.

## Build locally

Requirements: JDK 17, Android SDK Platform 36.1, and Android SDK Build Tools 36.0.0.

```sh
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat :app:assembleDebug`.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Automated builds

`.github/workflows/build-apk.yml` runs for pushes to branches and manual dispatches. It runs focused unit tests, builds an R8-minified/resource-shrunk APK signed with the current DevDeck release certificate, verifies the certificate, and uploads a private seven-day Actions artifact. It does not publish APKs or manifests to a separate repository.

In the private source repository, open **Settings → Secrets and variables → Actions**. The workflow expects these exact signing secret names; it reuses the already-configured `ANDROID_DEBUG_KEYSTORE_BASE64` secret for the signing file, so you do not need to copy or recreate that key. Keep these signing secrets configured without documenting or committing their values:

- `ANDROID_DEBUG_KEYSTORE_BASE64` — base64-encoded established signing keystore.
- `ANDROID_KEYSTORE_PASSWORD` — password for the established signing key.
- `ANDROID_KEY_ALIAS` — alias for the established signing key.
- `ANDROID_KEY_PASSWORD` — key password for the established signing key.

Unit tests still run when signing secrets are unavailable, but the signed APK build and artifact upload are skipped with a notice. When configured, the workflow removes the temporary decoded keystore after the run and verifies the APK uses the current certificate fingerprint `58f6642b54c000b09448ee0a918f8e75e0ed15ec5f4281aaa08b425a9f5e9210`. This is a new signing identity: Android will not install its APK as an update over an existing app signed with the old certificate. Back up important app data before uninstalling an old installation; uninstalling may erase local data. APKs must be downloaded from the private Actions artifact and installed manually; the app no longer has an in-app updater.

## Direct GitHub sign-in

GitHub sign-in uses GitHub's OAuth device flow directly; it does not depend on Firebase. Create a GitHub OAuth App under **GitHub → Settings → Developer settings → OAuth Apps**, enable **Device flow**, and add its client ID as the repository Actions variable `SHELLPILOT_GITHUB_OAUTH_CLIENT_ID` in the private source repository (**Settings → Secrets and variables → Actions → Variables**). The client ID is public app configuration, not a secret. For local builds, set the `SHELLPILOT_GITHUB_OAUTH_CLIENT_ID` environment variable or the Gradle property `githubOAuthClientId`.

The app shows a one-time code and opens GitHub's device authorization page. After the user approves, the access and rotating refresh tokens are stored in the encrypted Android key vault. DevDeck requests `repo`, `read:user`, and `offline_access` to read and update private repositories, identify the user, and refresh expiring access tokens. GitHub OAuth Apps do not offer per-repository token restrictions: a user's approval grants this scope for repositories available to that account, even though the app lets them select which repository to work on. For strict selected-repository-only access, use a GitHub App with a backend token broker instead.

## License

Proprietary - All Rights Reserved. See [LICENSE](LICENSE) for details.
