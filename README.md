# ShellPilot

**ShellPilot** is an Android workspace for working on software projects from your phone. It brings an AI-assisted agent, project files, a terminal, GitHub access, and live previews together in one app.

> **Version 1.0 · Built by Alex**

## Download

Visit the [ShellPilot download page](https://alexa-like.github.io/ShellPilot/) for the latest APK. Published APKs are attached to [GitHub Releases](https://github.com/alexa-like/ShellPilot/releases).

The automated download is a **debug-signed APK for testing**. It is not a Play Store release.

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

## Automated builds and releases

GitHub Actions runs focused Ubuntu, update, and path-security tests before building a debug APK on pushes and pull requests. Push builds use the established ShellPilot signing key and are available as the `shellpilot-debug-apk` artifact; pull-request builds use a temporary key because repository signing secrets are never exposed to pull requests.

The app checks GitHub Releases on startup (at most once every six hours) and whenever the user checks under **Settings → Updates**. Every successful `main` build publishes an immutable, uniquely tagged release containing its APK, manifest, checksum, signing-certificate fingerprint, source commit, CI-generated Android build code, and commit-derived notes. The app discovers the newest complete release through GitHub’s Releases API, so publishing does not depend on overwriting an immutable release. Users do not need to find or enter a build ID; they can check and download the latest build in the app, then approve installation in Android. The updater verifies the package ID, version metadata, checksum, and signing identity before opening the installer.

To enable stable push builds and updatable test releases, save the existing stable debug signing keystore's base64-encoded contents as the repository Actions secret `ANDROID_DEBUG_KEYSTORE_BASE64`. The established certificate fingerprint is `05e71382b9369f1cb717ce9ebff05465c9476d567f1e3fc6fc418a81767a325e`; builds fail if the configured key or resulting APK does not match it. Keep the keystore private and back it up securely; every push build and release must use the exact same key. Version `1.0.6` is the one-time compatibility update for existing `1.0.5` installs: it keeps the semver-derived Android version code so the older updater can install it. After that bootstrap, CI generates increasing build codes from GitHub Actions run IDs, so builds with unchanged app version names are still offered as updates. Numeric version tags publish versioned releases, which the app also discovers through the Releases API. Do not generate a new key for later builds.

Releases published before configuring a stable signing key used per-run CI keys and cannot be updated in place by later builds signed with a different key. Those existing installations will need a one-time migration to the stable-key build before in-app updates can work.

GitHub Pages deploys the download page automatically when changes are pushed to `main` or the release branch. The repository must have GitHub Pages enabled with **GitHub Actions** as its source. A public download requires the repository and its release to be publicly accessible.

## License

ShellPilot is distributed under the [MIT License](LICENSE).
