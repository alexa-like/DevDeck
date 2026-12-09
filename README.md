# ShellPilot

**ShellPilot** is an Android workspace for working on software projects from your phone. It brings an AI-assisted agent, project files, a terminal, GitHub access, and live previews together in one app.

> **Version 1.0 · Built by Alex**

## Download

Download the latest signed APK from the public [ShellPilot-Download repository](https://github.com/alexa-like/ShellPilot-Download). That repository contains release binaries, notes, and licensing information only; the application source remains private.

## Features

- Browse and edit files in a project workspace.
- Use an AI agent with reviewable file changes and approval controls.
- Work in a terminal and configure supported sandbox environments.
- Connect to GitHub and manage project branches and pull requests.
- Preview supported projects locally.
- Store provider keys in the Android Keystore.

Some integrations require credentials or a compatible sandbox configured by the user.

### Ubuntu / Termux-style Linux runtime

The Linux environment runs inside ShellPilot's app-private Ubuntu 24.04 ARM64 PRoot rootfs; it does not install or modify the separate Termux app. Initial setup downloads the Ubuntu Base archive, checks it against Ubuntu's adjacent `SHA256SUMS` file, then extracts and configures it. Interrupted downloads can resume when the server supports byte ranges. Setup preflights storage and needs at least about 2 GiB for rootfs expansion, plus the archive and existing project files.

Reinstalling Ubuntu stages and validates the replacement before activating it, and preserves files under `/root/projects`. Linux setup installs general developer tools (curl, Git, Python, Node.js/npm, and build tools) only; it does not install or require Claude Code, Codex, or other AI command-line clients. Setup refreshes package lists, calculates the required package archive size when apt can report it, downloads archives into apt's reusable cache, configures packages, and verifies that all requested packages are installed. Package-list downloads are additional and vary by mirror. Pause takes effect after the current safe setup step completes; it never kills dpkg mid-transaction. Apt waits up to three minutes for another package operation, and setup errors explicitly advise against deleting lock files. The built-in runtime diagnostic checks Ubuntu and those general tools. ShellPilot's in-app AI provider integration is separate from the Linux runtime.

## Build locally

Requirements: JDK 17, Android SDK Platform 36.1, and Android SDK Build Tools 36.0.0.

```sh
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat :app:assembleDebug`.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The build tolerates a missing `google-services.json`; Firebase-backed features may require project-specific configuration.

## Automated builds

`.github/workflows/build-apk.yml` runs for pushes to `main` (ignoring Markdown and `docs/**`) and manual dispatches on `main`. It runs unit tests, builds an R8-minified/resource-shrunk release APK, uploads a private seven-day Actions artifact, and publishes the APK plus update manifest to the separate public download repository. The source repository does not publish GitHub Releases or GitHub Pages. Gradle dependencies are cached.

In the private source repository, open **Settings → Secrets and variables → Actions**. The workflow reuses the already-configured `ANDROID_DEBUG_KEYSTORE_BASE64` secret for the signing file, so you do not need to copy or recreate that key. Add these four secrets:

- `ANDROID_KEYSTORE_PASSWORD` — `android` for the established key.
- `ANDROID_KEY_ALIAS` — `androiddebugkey`.
- `ANDROID_KEY_PASSWORD` — `android` for the established key.
- `SHELLPILOT_DOWNLOAD_TOKEN` — fine-grained token or GitHub App token with **Contents: read and write** access only to `alexa-like/ShellPilot-Download`.

The workflow fails if a signing secret or the distribution token is missing, removes the temporary decoded keystore after the run, and verifies the APK uses the established certificate fingerprint `05e71382b9369f1cb717ce9ebff05465c9476d567f1e3fc6fc418a81767a325e`. Use the same signing key as existing installs to allow in-place updates; a different certificate will fail verification.

The in-app updater checks releases in `ShellPilot-Download`. Do not add source links, private commit identifiers, or signing secrets to public release notes or manifests.

## License

ShellPilot is distributed under the [MIT License](LICENSE).
