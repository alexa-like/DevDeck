package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.PRECONFIGURED_SANDBOX_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class NavigationAndSettingsTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/edge-gateway-ts",
    )

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("nav_settings_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  private fun createViewModel(
    name: String,
    externalConnectorBaseUrls: Map<ExternalConnectorType, String> = emptyMap(),
  ): Pair<MainViewModel, SecureKeyVault> {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, name)
    val db = ShellPilotDatabase.createInMemory(app)
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_$name"))
    val gitClient =
      GitHubRepositoryClient(
        keyVault = vault,
        fileRepository = fileRepo,
        workspaceDao = db.workspaceDao(),
      )
    val gitAuth = GitHubAuthManager(vault, gitClient)
    val sbxClient = SandboxProviderClient(vault)
    val extClient =
      ExternalConnectorClient(vault, baseUrlOverrides = externalConnectorBaseUrls)
    val sandbox = SandboxTerminalClient(fileRepo, sandboxProviderClient = sbxClient)
    val market = MarketStreamEngine()
    val llm = LiveAgentLlmClient(vault, fileRepo)
    val wsRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo)
    val prefsRepo = UserPreferencesRepository.create(app)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = fileRepo,
        toolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient),
        initialMessages = wsRepo.getInitialMessages(),
        llmClient = llm,
        sandboxTransport = sandbox,
      )
    val vm =
      MainViewModel(
        application = app,
        keyVaultRepository = vault,
        sandboxTransport = sandbox,
        marketStreamSource = market,
        fileRepository = fileRepo,
        orchestrator = orchestrator,
        gitHubAuthPort = gitAuth,
        gitSyncPort = gitClient,
        workspaceRepository = wsRepo,
        userPreferencesRepository = prefsRepo,
        llmClient = llm,
        sandboxProviderClient = sbxClient,
        externalConnectorClient = extClient,
      )
    return vm to vault
  }

  @Test
  fun `main screen removes bottom bar and opens floating pages switcher with active and upcoming cards`() {
    val captured = mutableListOf<MainUiEvent>()
    var state by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject),
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = state,
          onEvent = { ev ->
            captured.add(ev)
            if (ev is MainUiEvent.SelectTab) {
              state = state.copy(activeTab = ev.tab)
            }
          },
        )
      }
    }

    // Bottom navigation bar and top-bar theme toggle are removed
    composeRule.onNodeWithTag("shell_bottom_bar").assertDoesNotExist()
    composeRule.onNodeWithTag("theme_toggle_button").assertDoesNotExist()

    composeRule.waitForIdle()

    // Streamlined top bar + centered empty welcome + floating composer controls
    composeRule.onNodeWithTag("top_bar_project_switcher_button").assertIsDisplayed()
    composeRule.onNodeWithTag("chat_sandbox_selector_button").assertDoesNotExist()
    composeRule.onNodeWithTag("top_bar_new_chat_button").assertIsDisplayed().performClick()
    assertTrue(captured.any { it is MainUiEvent.StartNewChat })

    composeRule.onNodeWithTag("empty_welcome_headline").assertIsDisplayed()
    composeRule.onNodeWithTag("empty_welcome_subtitle").assertIsDisplayed()
    composeRule.onNodeWithTag("composer_attach_button").assertIsDisplayed()

    // Open floating Pages Switcher
    composeRule.onNodeWithTag("pages_switcher_fab").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("pages_switcher_overlay").assertIsDisplayed()
    composeRule.onNodeWithText("Pages").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_agent").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_terminal").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_files").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_ide").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_git").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_browser").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_notes").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_private_space").assertIsDisplayed()

    // Tapping an upcoming page shows toast/snackbar and keeps overlay open
    composeRule.onNodeWithTag("page_card_private_space").performClick()
    composeRule.onNodeWithText("Under development — coming soon").assertIsDisplayed()
    composeRule.onNodeWithTag("pages_switcher_overlay").assertIsDisplayed()

    // Tapping an active page navigates and closes overlay
    composeRule.onNodeWithTag("page_card_files").performClick()
    assertTrue(captured.contains(MainUiEvent.SelectTab(com.shellpilot.app.domain.model.WorkspaceTab.FILES)))
    composeRule.onNodeWithTag("pages_switcher_overlay").assertDoesNotExist()
    composeRule.onNodeWithTag("top_bar_new_chat_button").assertDoesNotExist()
  }

  @Test
  fun `sidebar drawer lists workspaces and reserves new conversations for the Agent screen`() {
    val captured = mutableListOf<MainUiEvent>()
    val billingProject =
      sampleProject.copy(
        id = "proj-billing",
        name = "billing-worker",
        branch = "develop",
      )
    var uiState by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject, billingProject),
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = uiState,
          onEvent = { ev ->
            captured.add(ev)
            when (ev) {
              is MainUiEvent.OpenSettings ->
                uiState = uiState.copy(isSettingsOpen = true, activeSettingsSection = ev.section)
              is MainUiEvent.SelectSettingsSection ->
                uiState = uiState.copy(activeSettingsSection = ev.section)
              is MainUiEvent.CloseSettings ->
                uiState = uiState.copy(isSettingsOpen = false, activeSettingsSection = null)
              is MainUiEvent.SetRuntimeDiagnosticOpen ->
                uiState = uiState.copy(isRuntimeDiagnosticOpen = ev.open)
              else -> Unit
            }
          },
        )
      }
    }

    // Open collapsible sidebar drawer
    composeRule.onNodeWithTag("sidebar_menu_button").performClick()
    composeRule.onNodeWithTag("sidebar_drawer").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_workspace_item_proj-api").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_workspace_item_proj-billing").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_settings_button").assertIsDisplayed()

    composeRule.onNodeWithTag("sidebar_themes_button").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_pages_button").assertIsDisplayed()

    composeRule.onNodeWithTag("sidebar_new_workspace_button").assertIsDisplayed().performClick()
    assertTrue(captured.any { it == MainUiEvent.SetProjectSwitcherOpen(true) })
    composeRule.onNodeWithTag("sidebar_new_chat_button").assertDoesNotExist()

    // Reopen drawer and tap pinned bottom Settings button
    composeRule.onNodeWithTag("sidebar_menu_button").performClick()
    composeRule.onNodeWithTag("sidebar_settings_button").performClick()

    composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    SettingsSection.entries.forEach { section ->
      val tag = "settings_section_card_${section.name.lowercase()}"
      composeRule.onNodeWithTag("settings_menu_list").performScrollToNode(hasTestTag(tag))
      composeRule.onNodeWithTag(tag).assertIsDisplayed()
    }

    composeRule.onNodeWithTag("settings_menu_list").performScrollToNode(hasTestTag("settings_section_card_sandbox"))
    composeRule.onNodeWithTag("settings_section_card_sandbox").performClick()
    composeRule.onNodeWithTag("settings_proot_runtime_card").assertIsDisplayed()
    composeRule.onNodeWithTag("open_runtime_diagnostics_from_settings").performClick()
    composeRule.onNodeWithTag("linux_runtime_diagnostic_pane").assertIsDisplayed()
    composeRule.onNodeWithTag("close_runtime_diagnostics_from_settings").performClick()
    composeRule.onNodeWithTag("settings_proot_runtime_card").assertIsDisplayed()

    // Environmental Variables displays Coming Soon placeholder
    composeRule.onNodeWithTag("settings_back_button").performClick()
    composeRule.onNodeWithTag("settings_section_card_environment_variables").performClick()
    composeRule.onNodeWithTag("env_vars_coming_soon_card").assertIsDisplayed()
    composeRule.onNodeWithText("Under Development / Coming Soon").assertIsDisplayed()

    // Navigate back to Settings menu and check Appearance options
    composeRule.onNodeWithTag("settings_back_button").performClick()
    composeRule.onNodeWithTag("settings_section_card_appearance").performClick()
    composeRule.onNodeWithTag("appearance_theme_dark").performClick()
    composeRule.onNodeWithTag("appearance_accent_emerald").performClick()
    composeRule.onNodeWithTag("appearance_font_large").performClick()
    composeRule.onNodeWithTag("appearance_bubble_bubble").performClick()

    assertTrue(captured.contains(MainUiEvent.SetThemeMode(ThemeMode.DARK)))
    assertTrue(captured.contains(MainUiEvent.SetAccentPreset(UiAccentPreset.EMERALD)))
    assertTrue(captured.contains(MainUiEvent.SetFontScale(UiFontScale.LARGE)))
    assertTrue(captured.contains(MainUiEvent.SetChatBubbleStyle(ChatBubbleStyle.BUBBLE)))

    // Navigate back and check Account section
    composeRule.onNodeWithTag("settings_back_button").performClick()
    composeRule.onNodeWithTag("settings_section_card_account").performClick()
    composeRule.onNodeWithTag("account_username_input").performTextClearance()
    composeRule.onNodeWithTag("account_username_input").performTextInput("AdaDev")
    composeRule.onNodeWithTag("save_account_button").performClick()
    assertTrue(
      captured.any {
        it is MainUiEvent.UpdateAccountProfile && it.profile.username == "AdaDev"
      }
    )
  }

  @Test
  fun `sandbox usage tracker parses live headers credits and active count from provider API`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "usage_probe", dispatcher)
      val e2b = vault.observeSandboxProviders().value.first { it.providerId == "e2b" }
      vault.storeKey(e2b.keystoreAlias, "e2b_test_usage_key".toCharArray()).getOrThrow()

      val server = MockWebServer()
      server.start()
      try {
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("X-RateLimit-Remaining", "98")
            .addHeader("X-RateLimit-Limit", "100")
            .addHeader("X-Credits-Remaining", "$42.50")
            .setBody("""{"sandboxes":[{"id":"sbx-1"},{"id":"sbx-2"}]}""")
        )
        val client =
          SandboxProviderClient(
            keyVault = vault,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("").toString().trimEnd('/'),
          )
        val snapshot =
          client
            .fetchUsageAndLimits(
              provider = e2b,
              activeSessionCommands = 5,
              sessionDurationMs = 1230L,
            )
            .getOrThrow()

        assertTrue(snapshot.isSupportedByApi)
        assertEquals("$42.50", snapshot.remainingCreditsLabel)
        assertEquals("98 / 100 remaining", snapshot.rateLimitLabel)
        assertEquals(2, snapshot.activeSandboxesCount)
        assertEquals(5, snapshot.activeSessionCommands)
        assertEquals(1230L, snapshot.sessionDurationMs)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `external connectors verify GitLab and Vercel against REST APIs`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "connectors_rest", dispatcher)

      val server = MockWebServer()
      server.start()
      try {
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"username":"gl-ada"}"""))
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""[{"path_with_namespace":"org/core-api"}]""")
        )
        server.enqueue(
          MockResponse().setResponseCode(200).setBody("""{"user":{"username":"vercel-ada"}}""")
        )
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"projects":[{"name":"edge-web"}]}""")
        )

        val client =
          ExternalConnectorClient(
            keyVault = vault,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverrides =
              mapOf(
                ExternalConnectorType.GITLAB to baseUrl,
                ExternalConnectorType.VERCEL to baseUrl,
              ),
          )

        val glState =
          client.connectAndVerify(ExternalConnectorType.GITLAB, "glpat-secret-123").getOrThrow()
        assertEquals("@gl-ada", glState.connectedHandle)
        assertTrue(glState.projectsSummary!!.contains("org/core-api"))

        val vercelState =
          client.connectAndVerify(ExternalConnectorType.VERCEL, "vcp-secret-456").getOrThrow()
        assertEquals("vercel-ada", vercelState.connectedHandle)
        assertTrue(vercelState.projectsSummary!!.contains("edge-web"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `biometric gate blocks key view add edit and revoke in ViewModel and Settings UI when locked`() {
    val (vm, vault) = createViewModel("biometric_gate")

    vm.onEvent(MainUiEvent.SetBiometricLockEnabled(true))
    vm.onEvent(MainUiEvent.SetVaultUnlocked(false))
    ShadowLooper.idleMainLooper()

    // While locked, adding, editing, or revoking keys must be refused
    vm.onEvent(MainUiEvent.SaveProviderKey("openai", "sk-blocked-when-locked"))
    vm.onEvent(
      MainUiEvent.ConnectExternalTool(ExternalConnectorType.GITLAB, "glpat-blocked-when-locked")
    )
    ShadowLooper.idleMainLooper()
    Thread.sleep(50)
    ShadowLooper.idleMainLooper()

    assertTrue(kotlinx.coroutines.runBlocking { vault.readSecret("byok_openai_api_key") }.isNullOrEmpty())
    assertTrue(
      kotlinx.coroutines.runBlocking {
        vault.readSecret(ExternalConnectorType.GITLAB.keystoreAlias)
      }.isNullOrEmpty()
    )
    assertTrue(
      vm.uiState.value.vaultStatusMessage.orEmpty().contains("Unlock Key Vault", ignoreCase = true)
    )

    // After unlocking vault, storing & revoking keys succeed
    vm.onEvent(MainUiEvent.SetVaultUnlocked(true))
    vm.onEvent(MainUiEvent.SaveProviderKey("openai", "sk-allowed-after-unlock"))
    val deadline = System.currentTimeMillis() + 3000L
    while (
      kotlinx.coroutines.runBlocking { vault.readSecret("byok_openai_api_key") } !=
        "sk-allowed-after-unlock" &&
      System.currentTimeMillis() < deadline
    ) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertEquals(
      "sk-allowed-after-unlock",
      kotlinx.coroutines.runBlocking { vault.readSecret("byok_openai_api_key") },
    )

    // Lock again and confirm UI displays biometric gate inside Providers settings
    vm.onEvent(MainUiEvent.SetVaultUnlocked(false))
    vm.onEvent(MainUiEvent.OpenSettings(SettingsSection.PROVIDERS))
    ShadowLooper.idleMainLooper()

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = vm.uiState.value,
          onEvent = vm::onEvent,
        )
      }
    }

    composeRule.onNodeWithTag("settings_providers_pane").assertIsDisplayed()
    composeRule.onNodeWithTag("openrouter_sign_in_card").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_biometric_gate_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_vault_lock_badge").assertIsDisplayed()
  }

  @Test
  fun `disconnect active sandbox switches connection state to DISCONNECTED and resets local fallback`() {
    val (vm, _) = createViewModel("disconnect_sbx")
    vm.onEvent(MainUiEvent.DisconnectActiveSandbox)
    val deadline = System.currentTimeMillis() + 3000L
    while (
      vm.uiState.value.sandboxConnectionState != SandboxConnectionState.DISCONNECTED &&
      System.currentTimeMillis() < deadline
    ) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertEquals(SandboxConnectionState.DISCONNECTED, vm.uiState.value.sandboxConnectionState)
    assertEquals("docker_local", vm.uiState.value.activeSandboxProviderId)
  }

  @Test
  fun `sidebar trigger is shown only on Agent tab and hidden on all other workspace tabs`() {
    var uiState by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject),
          activeTab = com.shellpilot.app.domain.model.WorkspaceTab.AGENT,
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = uiState,
          onEvent = { ev ->
            if (ev is MainUiEvent.SelectTab) {
              uiState = uiState.copy(activeTab = ev.tab)
            }
          },
        )
      }
    }

    composeRule.onNodeWithTag("sidebar_menu_button").assertIsDisplayed()

    listOf(
      com.shellpilot.app.domain.model.WorkspaceTab.FILES,
      com.shellpilot.app.domain.model.WorkspaceTab.TERMINAL,
      com.shellpilot.app.domain.model.WorkspaceTab.IDE,
      com.shellpilot.app.domain.model.WorkspaceTab.GIT,
      com.shellpilot.app.domain.model.WorkspaceTab.BROWSER,
      com.shellpilot.app.domain.model.WorkspaceTab.NOTES,
    ).forEach { tab ->
      uiState = uiState.copy(activeTab = tab)
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("sidebar_menu_button").assertDoesNotExist()
      composeRule.onNodeWithTag("ide_drawer_button").assertDoesNotExist()
      composeRule.onNodeWithTag("browser_drawer_button").assertDoesNotExist()
      composeRule.onNodeWithTag("notes_drawer_button").assertDoesNotExist()
    }
  }

  @Test
  fun `browser top bar uses Chrome single-row layout without tab strip row`() {
    var browserState by
      mutableStateOf(
        com.shellpilot.app.domain.model.BrowserState(
          tabs =
            listOf(
              com.shellpilot.app.domain.model.BrowserTabState(
                id = "tab-1",
                currentUrl = com.shellpilot.app.domain.model.BrowserState.NEW_TAB_URL,
                pendingUrlInput = "",
                title = "New Tab",
                isNewTabPage = true,
                canGoBack = false,
                canGoForward = false,
              )
            ),
          activeTabId = "tab-1",
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        com.shellpilot.app.presentation.shell.components.BrowserPane(
          browserState = browserState,
          activePreviewUrl = null,
          onNavigate = { _, _ -> },
          onReload = {},
          onToggleDesktopMode = { _, _ -> },
          onNewTab = { _, _ -> },
          onSelectTab = {},
          onCloseTab = {},
          onCloseAllTabs = {},
          onSetTabSwitcherOpen = {},
          onNavigationMetaChanged = { _, _, _, _, _, _, _, _ -> },
          onSecurityWarning = { _, _ -> },
        )
      }
    }

    composeRule.onNodeWithTag("browser_drawer_button").assertDoesNotExist()
    composeRule.onNodeWithTag("browser_tab_strip").assertDoesNotExist()
    composeRule.onNodeWithTag("browser_back_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_url_input").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_reload_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_new_tab_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_tab_switcher_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_more_button").assertIsDisplayed()
    composeRule.onNodeWithTag("browser_forward_button").assertDoesNotExist()

    // Forward button appears next to Back when forward history exists on an active page
    browserState =
      browserState.copy(
        isTabSwitcherOpen = true,
        tabs =
          listOf(
            browserState.tabs.first().copy(
              currentUrl = "https://example.com",
              pendingUrlInput = "https://example.com",
              title = "Example",
              isNewTabPage = false,
              canGoBack = true,
              canGoForward = true,
            )
          ),
      )
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("browser_forward_button").assertIsDisplayed()
  }
}
