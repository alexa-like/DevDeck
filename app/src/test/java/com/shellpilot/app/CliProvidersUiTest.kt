package com.shellpilot.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthSessionState
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliPackageDownloadProgress
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderRuntimeState
import com.shellpilot.app.domain.model.AppUpdateRelease
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.components.CliProvidersPane
import com.shellpilot.app.presentation.shell.components.AppUpdatesPane
import com.shellpilot.app.presentation.shell.components.ProviderConfigSection
import com.shellpilot.app.presentation.shell.components.SettingsScreen
import com.shellpilot.app.ui.theme.ShellPilotTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
class CliProvidersUiTest {

  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-cli",
      name = "cli-workspace",
      remotePath = "/root/projects/proj-cli",
      branch = "main",
      sandboxImage = "ubuntu-proot",
    )

  @Test
  fun `App updates pane shows release notes and starts download from Settings`() {
    var downloadRequested = false
    val release =
      AppUpdateRelease(
        versionName = "1.0.6",
        versionCode = 2_000_000_420L,
        releaseNotes = "Added reliable in-app updates.",
        releaseUrl = "https://github.com/alexa-like/DevDeck/releases/tag/devdeck-beta-build-420",
        apkUrl =
          "https://github.com/alexa-like/DevDeck/releases/download/devdeck-beta-build-420/" +
            "DevDeck-Beta-v1.0.6-build-420.apk",
        apkFileName = "DevDeck-Beta-v1.0.6-build-420.apk",
        apkSha256 = "b".repeat(64),
        buildNumber = 420L,
        signingCertSha256 = "c".repeat(64),
      )
    composeRule.setContent {
      ShellPilotTheme {
        AppUpdatesPane(
          state =
            AppUpdateState(
              currentVersionName = "1.0.6",
              currentVersionCode = 2_000_000_001L,
              latestRelease = release,
              isUpdateAvailable = true,
            ),
          onCheckForUpdates = {},
          onDownloadUpdate = { downloadRequested = true },
        )
      }
    }

    composeRule.onNodeWithTag("app_update_release_notes").assertTextEquals(release.releaseNotes)
    composeRule.onNodeWithText("Download DevDeck Beta").performClick()
    assertTrue(downloadRequested)
  }

  @Test
  fun `SettingsScreen shows CLI Providers section and routes to CliProvidersPane with flags and auth dialog`() {
    val captured = mutableListOf<MainUiEvent>()
    val initialState =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        isSettingsOpen = true,
        activeSettingsSection = null,
        prootEnvironment = ProotEnvironmentSnapshot(isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                config = CliProviderConfig(cliId = "opencode", timeoutSeconds = 120),
                installStatus = CliInstallStatus.INSTALLED,
                authStatus = CliAuthStatus.SIGNED_IN,
                resolvedBinaryPath = "/usr/local/bin/opencode",
                version = "1.19.6",
                authAccounts = listOf("OpenCode oauth"),
                authDetail = "OpenCode oauth",
                discoveredModels =
                  listOf(
                    ProviderModelInfo(
                      id = "opencode/gpt-5-nano",
                      displayName = "GPT-5 Nano",
                      tier = ModelTier.FREE,
                      supportsToolCalling = false,
                      isAlwaysFree = true,
                    )
                  ),
              ),
            "kilo" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.KILO,
                installStatus = CliInstallStatus.MISSING,
                authStatus = CliAuthStatus.UNKNOWN,
              ),
          ),
      )

    var currentState by mutableStateOf(initialState)
    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        SettingsScreen(
          uiState = currentState,
          onEvent = { ev ->
            captured.add(ev)
            if (ev is MainUiEvent.SelectSettingsSection) {
              currentState = currentState.copy(activeSettingsSection = ev.section)
            }
          },
        )
      }
    }

    composeRule.onNodeWithTag("settings_menu_list")
      .performScrollToNode(hasTestTag("settings_section_card_cli_providers"))
    composeRule.onNodeWithTag("settings_section_card_cli_providers").performClick()

    composeRule.onNodeWithTag("cli_providers_pane").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_provider_card_opencode").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_provider_card_kilo").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_sign_out_opencode").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_sign_in_kilo").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_install_kilo").performClick()
    assertTrue(captured.contains(MainUiEvent.InstallCliProvider("kilo")))

    composeRule.onNodeWithTag("cli_providers_pane")
      .performScrollToNode(hasTestTag("cli_config_toggle_opencode"))
    composeRule.onNodeWithTag("cli_config_toggle_opencode").performClick()
    composeRule.onNodeWithTag("cli_extra_args_input_opencode").performScrollTo()
    composeRule.onNodeWithTag("cli_extra_args_input_opencode").performTextReplacement("--print-logs")
    composeRule.onNodeWithTag("cli_save_config_opencode").performScrollTo()
    composeRule.onNodeWithTag("cli_save_config_opencode").performClick()

    assertTrue(
      "Expected SaveCliProviderConfig with --print-logs, captured=$captured",
      captured.any {
        it is MainUiEvent.SaveCliProviderConfig &&
          it.config.cliId == "opencode" &&
          it.config.extraArgs == "--print-logs"
      },
    )
  }

  @Test
  fun `CliProvidersPane renders interactive auth dialog and PRoot banner when unready`() {
    val captured = mutableListOf<MainUiEvent>()
    var currentState by mutableStateOf(
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(isRootfsReady = false),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                installStatus = CliInstallStatus.PROOT_NOT_READY,
              ),
          ),
        cliAuthSession = null,
      )
    )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = currentState, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_proot_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_open_sandbox_setup_button").assertIsDisplayed()

    composeRule.runOnUiThread {
      currentState =
        currentState.copy(
          cliAuthSession =
            CliAuthSessionState(
              cliId = "opencode",
              displayName = "OpenCode CLI",
              isActive = true,
              outputLines = listOf("Visit https://auth.example.test/device and enter code ABCD-1234"),
              detectedUrl = "https://auth.example.test/device",
              detectedCode = "ABCD-1234",
              needsTextInput = true,
              statusMessage = "Open link or enter input",
            ),
        )
    }

    composeRule.onNodeWithTag("cli_auth_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_auth_open_url").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_auth_copy_code").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_auth_key_up").performScrollTo().performClick()
    composeRule.onNodeWithTag("cli_auth_key_enter").performScrollTo().performClick()
    composeRule.onNodeWithTag("cli_auth_key_ctrl_c").performScrollTo().performClick()
    assertTrue(captured.contains(MainUiEvent.SendCliRawSignInInput("\u001B[A")))
    assertTrue(captured.contains(MainUiEvent.SendCliRawSignInInput("\r")))
    assertTrue(captured.contains(MainUiEvent.SendCliSignInInterrupt))

    composeRule.onNodeWithTag("cli_auth_input").performTextInput("1")
    composeRule.onNodeWithTag("cli_auth_send_button").performClick()
    assertTrue(captured.contains(MainUiEvent.SendCliSignInInput("1")))
  }

  @Test
  fun `ProviderConfigSection hides CLI_BACKED providers from HTTP Keys list`() {
    val providers =
      listOf(
        SavedProviderConfig(
          providerId = "openai",
          displayName = "OpenAI",
          slug = "openai",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://api.openai.com/v1",
          keystoreAlias = "byok_openai",
        ),
        SavedProviderConfig(
          providerId = "cli-opencode",
          displayName = "OpenCode CLI",
          slug = "opencode-cli",
          protocol = LlmProviderType.CLI_BACKED,
          baseUrl = "cli://opencode",
          keystoreAlias = "cli_opencode_store",
          requiresApiKey = false,
          isCliReady = true,
        ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        ProviderConfigSection(
          providers = providers,
          selectedProviderId = "openai",
          isDetailOpen = false,
          isTestingKey = false,
          keyValidationMessage = null,
          keyValidationSuccess = null,
          isFetchingModels = false,
          testingModelIds = emptySet(),
          onSelectProvider = {},
          onTestProviderKey = { _, _, _, _, _ -> },
          onSavePreconfiguredKey = { _, _ -> },
          onSaveCustomProvider = { _, _, _, _, _ -> },
          onRevokeProviderKey = {},
          onDeleteCustomProvider = {},
          onFetchModels = {},
          onTestSingleModel = { _, _ -> },
          onSaveEnabledModels = { _, _ -> },
        )
      }
    }

    composeRule.onNodeWithTag("provider_card_openai").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_card_cli-opencode").assertDoesNotExist()
    composeRule.onNodeWithText("OpenCode CLI").assertDoesNotExist()
  }

  @Test
  fun `CliProvidersPane keeps install logs visible after install failure`() {
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, hasProotLoaderBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                installStatus = CliInstallStatus.ERROR,
                isInstalling = false,
                installLogLines = listOf("npm http fetch GET 200", "npm error code ENOTEMPTY"),
                lastError = "npm error code ENOTEMPTY",
                lastErrorKind = com.shellpilot.app.domain.model.CliErrorKind.PROCESS_FAILED,
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = {})
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("cli_error_opencode").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_install_log_opencode").assertIsDisplayed()
  }

  @Test
  fun `tapping Use on discovered CLI model persists defaultModel and selects model in chat`() {
    val captured = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, hasProotLoaderBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                config = CliProviderConfig(cliId = "opencode", defaultModel = "openai/gpt-5"),
                installStatus = CliInstallStatus.INSTALLED,
                authStatus = CliAuthStatus.SIGNED_IN,
                resolvedBinaryPath = "/usr/local/bin/opencode",
                discoveredModels =
                  listOf(
                    ProviderModelInfo(
                      id = "opencode/gpt-5-nano",
                      displayName = "GPT-5 Nano",
                      tier = ModelTier.FREE,
                      supportsToolCalling = false,
                      isAlwaysFree = true,
                    )
                  ),
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_providers_pane")
      .performScrollToNode(hasTestTag("cli_models_toggle_opencode"))
    composeRule.onNodeWithTag("cli_models_toggle_opencode").performClick()
    composeRule.onNodeWithText("Use").performScrollTo().performClick()

    assertTrue(
      captured.any {
        it is MainUiEvent.SaveCliProviderConfig &&
          it.config.cliId == "opencode" &&
          it.config.defaultModel == "opencode/gpt-5-nano"
      }
    )
    assertTrue(
      captured.contains(
        MainUiEvent.SelectChatModel(
          ChatModelSelection.SpecificModel(
            providerId = "cli-opencode",
            providerName = "OpenCode CLI",
            modelId = "opencode/gpt-5-nano",
          )
        )
      )
    )
  }

  @Test
  fun `CliProvidersPane shows progress bar and Cancel button during active install`() {
    val captured = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, hasProotLoaderBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                installStatus = CliInstallStatus.MISSING,
                isInstalling = true,
                installLogLines = listOf("Downloading opencode-linux-arm64@1.19.6: 84.0 / 210.0 MB (40%)"),
                installDownloadProgress =
                  CliPackageDownloadProgress(
                    packageName = "opencode-linux-arm64",
                    downloadedBytes = 84L * 1024L * 1024L,
                    totalBytes = 210L * 1024L * 1024L,
                  ),
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_install_progress_opencode").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_install_progress_label_opencode")
      .assertTextEquals("Downloading opencode-linux-arm64: 84.0 / 210.0 MB (40%)")
    composeRule.onNodeWithTag("cli_install_log_opencode").assertDoesNotExist()
    composeRule.onNodeWithTag("cli_cancel_install_opencode").performScrollTo().assertIsDisplayed().performClick()
    assertTrue(captured.contains(MainUiEvent.CancelCliInstall("opencode")))
  }

  @Test
  fun `CliProvidersPane shows estimated npm download size before install`() {
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, hasProotLoaderBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "opencode" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.OPENCODE,
                installStatus = CliInstallStatus.MISSING,
                installDownloadEstimateBytes = 8L * 1024L * 1024L,
                installDownloadEstimateIsComplete = true,
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = {})
      }
    }

    composeRule.onNodeWithTag("cli_install_size_opencode")
      .performScrollTo()
      .assertTextEquals("Estimated download: about 8.0 MB")
    composeRule.onNodeWithTag("cli_install_opencode").assertIsDisplayed()
  }

  @Test
  fun `AnthropicCliControlPanel renders interactive parameters, toggles, and triggers test prompt`() {
    val captured = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "claude" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.CLAUDE,
                config = CliProviderConfig(cliId = "claude", defaultModel = "claude-3-7-sonnet-20250219"),
                installStatus = CliInstallStatus.INSTALLED,
                authStatus = CliAuthStatus.SIGNED_IN,
                resolvedBinaryPath = "/root/.npm-global/bin/claude",
                version = "1.0.5",
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_providers_pane")
      .performScrollToNode(hasTestTag("cli_provider_card_claude"))
    composeRule.onNodeWithTag("cli_provider_card_claude").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_default_model_input_claude").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cli_test_prompt_claude").performScrollTo().assertIsDisplayed().performClick()
    assertTrue(captured.any { it is MainUiEvent.TestCliProviderPrompt && it.cliId == "claude" })
  }

  @Test
  fun `OpenAiCliControlPanel renders dedicated GUI controls and toggles runtime configuration`() {
    val captured = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "codex" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.CODEX,
                config = CliProviderConfig(cliId = "codex", defaultModel = "gpt-4o"),
                installStatus = CliInstallStatus.INSTALLED,
                authStatus = CliAuthStatus.SIGNED_IN,
                resolvedBinaryPath = "/usr/local/bin/codex",
                version = "0.9.2",
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_providers_pane")
      .performScrollToNode(hasTestTag("cli_provider_card_codex"))
    composeRule.onNodeWithTag("cli_provider_card_codex").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_extra_args_input_codex").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cli_save_config_codex").performScrollTo().assertIsDisplayed().performClick()
    assertTrue(captured.any { it is MainUiEvent.SaveCliProviderConfig && it.config.cliId == "codex" })
  }

  @Test
  fun `AntigravityCliControlCard renders live configuration flags and status indicators`() {
    val captured = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        activeSettingsSection = SettingsSection.CLI_PROVIDERS,
        prootEnvironment = ProotEnvironmentSnapshot(hasProotBinary = true, isRootfsReady = true),
        cliProviderStates =
          mapOf(
            "antigravity" to
              CliProviderRuntimeState(
                definition = CliProviderCatalog.ANTIGRAVITY,
                config = CliProviderConfig(cliId = "antigravity", defaultModel = "gemini-2.5-pro"),
                installStatus = CliInstallStatus.INSTALLED,
                authStatus = CliAuthStatus.SIGNED_IN,
                resolvedBinaryPath = "/root/.npm-global/bin/agy",
                version = "2.1.0",
              )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        CliProvidersPane(uiState = state, onEvent = { captured.add(it) })
      }
    }

    composeRule.onNodeWithTag("cli_providers_pane")
      .performScrollToNode(hasTestTag("cli_provider_card_antigravity"))
    composeRule.onNodeWithTag("cli_provider_card_antigravity").assertIsDisplayed()
    composeRule.onNodeWithTag("cli_engine_antigravity").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("cli_timeout_input_antigravity").performScrollTo().assertIsDisplayed()
  }
}
