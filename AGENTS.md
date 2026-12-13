# ShellPilot Android Engineering Instructions

These rules apply to every agent and contributor changing this repository. Read
them before editing code, build configuration, dependencies, or GitHub Actions.
The priority is to preserve user data, app stability, upgrade compatibility, and
the established Android release identity.

## 1. Start With Repository Context

- Inspect the relevant implementation, call sites, tests, and current Git diff
  before changing anything. Treat existing worktree changes as intentional;
  never discard or overwrite them without authorization.
- Keep changes scoped to the requested feature. Do not make opportunistic
  refactors to authentication, persistence, provider routing, permissions, or
  release configuration.
- Follow the existing Kotlin, Jetpack Compose, Room, coroutine, and Gradle
  patterns. Dependencies and versions belong in `gradle/libs.versions.toml`;
  do not hardcode dependency coordinates or versions in module build files.
- Do not add credentials, signing files, tokens, private keys, or real user data
  to source, tests, logs, build artifacts, or documentation. Use mocks and
  placeholders for tests.

## 2. Android Package and Signing Identity — Do Not Change

This identity is required for Android to install a new APK as an update to an
existing ShellPilot installation. A different application ID or signing
certificate makes Android reject the update.

- Keep `applicationId = "com.shellpilot.app"` in `app/build.gradle.kts`.
  Changing it creates a different app; do not do so unless the user explicitly
  requests an application migration and its consequences are documented.
- **Never generate, replace, rotate, rename, commit, or disclose the established
  release keystore or its credentials.** Never change the release signing
  configuration, release key aliases/passwords, the GitHub Actions signing
  secret references, or the certificate-verification check to make a build
  pass.
- The established release certificate SHA-256 fingerprint is
  `05e71382b9369f1cb717ce9ebff05465c9476d567f1e3fc6fc418a81767a325e`.
  Preserve the matching fingerprint checks in
  `.github/workflows/build-apk.yml`. If a proposed change would alter it, stop
  and ask the user; do not silently ship a new signing identity.
- The release key is supplied to GitHub Actions through repository secrets.
  `ANDROID_DEBUG_KEYSTORE_BASE64` is a legacy secret name used by this repo for
  the established release keystore; **do not rename it or substitute a debug
  keystore**. `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and
  `ANDROID_KEY_PASSWORD` are also required. Never print or retrieve their
  values.
- `debugConfig` and the ignored local `debug.keystore` are for local
  development only. Do not commit the keystore, change its credentials, or
  distribute a debug-signed APK as an upgrade for an installed release.
- APKs distributed as install-compatible artifacts must remain signed with the
  established release certificate and pass the workflow's `apksigner`
  fingerprint check. When signing secrets are missing, unit tests still run but
  the APK build and artifact upload are skipped; do not treat that run as
  producing an install-compatible APK.
- Preserve the monotonic GitHub build code policy:
  `2_000_000_000 + GITHUB_RUN_NUMBER`, within the Android-supported range.
  Do not lower an APK's `versionCode`; Android rejects downgrades.
- Keep all branch and main APK builds as private, short-lived Actions artifacts.
  Do not publish APKs or update manifests to a separate public repository.
- If an install reports a signature conflict, verify the APK certificate and
  package ID. Do not advise replacing or uninstalling the user's current app
  until the signing mismatch is understood; uninstalling can erase app data.

## 3. GitHub Actions and Release Requirements

- **Do not build APKs locally (`assembleDebug`, `assembleRelease`, or any APK-packaging task) unless explicitly requested by the user.** ShellPilot APKs are built exclusively on GitHub Actions (`.github/workflows/build-apk.yml`) and must remain cleanly buildable there. For local verification, use `:app:compileDebugKotlin` and `:app:testDebugUnitTest` without producing APK outputs.
- `.github/workflows/build-apk.yml` is part of the app's build contract. Keep
  its branch/main job separation, signing-secret checks, certificate
  verification, version metadata checks, temporary-key cleanup, and private
  artifact retention behavior intact. It does not publish APKs externally.
- The release build uses Java 17, Android SDK 36.1/build-tools 36.0.0, the
  Gradle wrapper, `:app:testDebugUnitTest`, and a minified
  `:app:assembleRelease`. Preserve compatible toolchain settings unless the
  user explicitly requests a toolchain upgrade and both debug and release
  builds are verified in GitHub Actions.
- When signing secrets are configured, the `main` build job requires the
  repository Actions variable `SHELLPILOT_GITHUB_OAUTH_CLIENT_ID` and the
  Android signing secrets above. Missing signing secrets skip only APK
  signing/build/upload; tests must still run and report failures normally.
  The OAuth client ID is a public client
  identifier, not a secret; configure it through repository Actions variables,
  never by hardcoding it. Do not weaken the workflow's checks when a setting is
  missing—report the missing configuration.
- Before changing an Actions workflow, inspect all consumers of its outputs,
  job conditions, permissions, triggers, and secrets. Keep permissions least
  privilege; do not expose release secrets to untrusted pull-request code.
- Never run a release job in a way that publishes an unintended version. A
  branch build must not create or modify a public release or upload source
  archives.

## 4. Safe Android and Kotlin Changes

- Keep network, disk, database, and process work off the UI thread. Use
  lifecycle-aware coroutines, propagate cancellation, and avoid blocking calls
  in Compose or main-thread callbacks.
- Represent loading, success, empty, and error states explicitly. Do not swallow
  exceptions, convert failures into success-shaped defaults, or leave loading
  indicators active after cancellation or failure. Never log access tokens,
  API keys, OAuth codes, private file contents, or sensitive provider payloads.
- In Compose, use stable item keys and appropriate content types for lazy
  collections. Do not force-scroll users away from history they are reading;
  limit streaming recomposition and auto-follow to users already near the
  latest message.
- For database/entity changes, increment the Room database version, provide a
  non-destructive migration from every supported prior version, and add or
  update migration/persistence tests. Never use destructive migration as a
  shortcut or silently drop user workspaces, chats, messages, credentials, or
  files.
- Treat Android permissions, SAF-granted URIs, credentials, and external
  connectors as security boundaries. Request only necessary permissions,
  validate untrusted paths and inputs, and preserve explicit user approval for
  destructive or externally mutating operations.
- For agent tools and sandbox execution, preserve workspace isolation,
  argument validation, approval policy, timeouts, cancellation, and clear
  reporting of command failures. Never add arbitrary host execution or widen
  sandbox access as a convenience.
- Keep provider/API changes resilient to malformed responses, HTTP errors,
  timeouts, and interrupted streams. Respect cancellation and prevent retries
  from duplicating tool calls or external side effects.
- Keep release shrinking in mind for every runtime dependency. Add required
  runtime annotations/classes as dependencies rather than suppressing R8 errors
  blindly. Unit tests that call `org.json` must use the test runtime
  implementation already declared in the version catalog.
- Do not change app permissions, exported components, cleartext/network
  security policy, ProGuard rules, minification, or resource shrinking without
  understanding the release and security impact and validating a release build.

## 5. Required Verification Before Handoff

Run the narrowest relevant tests first, then the checks required by the change.
Do not claim a check passed unless it actually completed successfully.

- For normal Android changes, run the directly affected unit/UI tests and
  `./gradlew --no-daemon :app:compileDebugKotlin` (use `.\gradlew.bat` on
  Windows) without building an APK locally. Do not run or claim the entire
  unit suite as a substitute for the relevant tests.
- GitHub Actions gates APK builds with these focused test classes:
  `ProotRuntimeAndProvisionerTest`, `PathSanitizerTest`,
  `WorkspacePersistenceAndEventsTest`, `ThemesAndChatRedesignTest`,
  `MainViewModelTest`, `GitHubOAuthDeviceFlowTest`,
  `ProviderRoutingAndModelsTest`, `VercelAndBackendIntegrationTest`,
  `OpenCodeAndKiloAdapterTest`, `CliProviderRegistryAndGatingTest`, and
  `CliProvidersUiTest`. Keep the workflow's selectors synchronized with tests
  that are added or renamed.
- Before declaring a change ready for CI APK builds, run the same focused
  selector set as the workflow (or verify the corresponding GitHub Actions job
  passed):

  ```sh
  ./gradlew --no-daemon :app:testDebugUnitTest \
    --tests "com.shellpilot.app.ProotRuntimeAndProvisionerTest" \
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

  On Windows, invoke the same arguments through `.\gradlew.bat`.
- For persistence changes, run the Room migration and workspace/chat tests. For
  UI changes, run the directly affected Compose tests. For provider/tool
  changes, run their focused parsing, cancellation, approval, and failure-path
  tests.
- Do **not** run `:app:assembleDebug` or `:app:assembleRelease` locally unless
  the user explicitly asks for a local APK build. For changes to dependencies,
  ProGuard/R8, resources, manifest, signing, versions, or build workflows,
  verify compilation/tests locally and verify the complete minified, signed
  `assembleRelease` APK build in GitHub Actions (only run
  `./gradlew --no-daemon :app:minifyReleaseWithR8` locally if release shrinking
  must be debugged without building an APK).
- For an APK intended to update an installed app, require GitHub Actions to
  produce a successful `assembleRelease`, matching `apksigner` certificate
  fingerprint, unchanged application ID, and a version code greater than the
  previous published build. Use the GitHub branch artifact for install testing;
  do not use a local debug-signed APK.
- Run `git diff --check`. Inspect `git status` and the final diff to ensure no
  generated keystores, build outputs, credentials, or unrelated files are
  included.
- If a relevant check fails, diagnose and fix it or clearly report the blocker.
  Do not remove tests, loosen assertions, skip release checks, or claim the
  build is ready merely because compilation succeeded. Run the full suite when
  requested or when focused failures require it; distinguish unrelated
  pre-existing failures from the changed code and the required CI selection.

## 6. Changes That Need User Direction

Stop and ask before changing the package ID, release certificate, signing
secrets, version-code policy, public publishing destination, OAuth app/client
identity, or data-deleting migration behavior. These choices affect existing
installations, user data, public releases, or account access and must not be
inferred from a build failure.
