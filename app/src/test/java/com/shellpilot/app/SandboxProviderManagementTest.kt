package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.PRECONFIGURED_SANDBOX_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.presentation.shell.components.CUSTOM_SANDBOX_SELECTION_ID
import com.shellpilot.app.presentation.shell.components.SandboxProviderSection
import com.shellpilot.app.ui.theme.ShellPilotTheme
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class SandboxProviderManagementTest {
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
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("sandbox_provider_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `catalog exposes 10 preconfigured sandboxes and vault persists custom sandbox and active selection`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "catalog_custom", dispatcher)

      assertEquals(10, PRECONFIGURED_SANDBOX_PROVIDERS.size)
      val expectedIds =
        setOf(
          "e2b",
          "daytona",
          "modal",
          "codesandbox",
          "gitpod",
          "fly",
          "runloop",
          "codespaces",
          "northflank",
          "docker_local",
        )
      assertEquals(expectedIds, vault.observeSandboxProviders().value.map { it.providerId }.toSet())
      assertEquals("docker_local", vault.observeActiveSandboxProviderId().value)

      // Reject non-HTTPS remote custom URL
      val insecure =
        vault.saveCustomSandboxProvider(
          providerId = null,
          displayName = "Insecure Box",
          baseUrl = "http://remote.insecure.example.com",
        )
      assertTrue(insecure.isFailure)

      // Activating unconfigured cloud sandbox fails cleanly
      assertTrue(vault.setActiveSandboxProvider("e2b").isFailure)

      // Configure Modal requires BOTH Token ID and Token Secret
      val modal = vault.observeSandboxProviders().value.first { it.providerId == "modal" }
      vault.storeKey(modal.keystoreAlias, "ak-modal-id".toCharArray()).getOrThrow()
      assertFalse(
        vault.observeSandboxProviders().value.first { it.providerId == "modal" }.isConfigured
      )
      vault.storeKey(modal.secondaryKeystoreAlias!!, "as-modal-secret".toCharArray()).getOrThrow()
      assertTrue(
        vault.observeSandboxProviders().value.first { it.providerId == "modal" }.isConfigured
      )
      vault.setActiveSandboxProvider("modal").getOrThrow()
      assertEquals("modal", vault.observeActiveSandboxProviderId().value)

      // Revoking Modal secret resets active sandbox safely back to docker_local fallback
      vault.revokeKey(modal.secondaryKeystoreAlias!!).getOrThrow()
      assertEquals("docker_local", vault.observeActiveSandboxProviderId().value)

      // Save and activate custom HTTPS sandbox
      val custom =
        vault
          .saveCustomSandboxProvider(
            providerId = null,
            displayName = "Corp Runner",
            baseUrl = "https://sandbox.corp.internal/",
          )
          .getOrThrow()
      assertEquals("https://sandbox.corp.internal", custom.baseUrl)
      vault.storeKey(custom.keystoreAlias, "sbx-secret-123".toCharArray()).getOrThrow()
      vault.setActiveSandboxProvider(custom.providerId).getOrThrow()
      assertEquals(custom.providerId, vault.observeActiveSandboxProviderId().value)

      // Deleting custom sandbox reverts active sandbox to docker_local
      vault.deleteCustomSandboxProvider(custom.providerId).getOrThrow()
      assertEquals("docker_local", vault.observeActiveSandboxProviderId().value)
    }

  @Test
  fun `sandbox client validates E2B X-API-Key, Modal dual headers, and handles 401 failure`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "mock_validation", dispatcher)

      val server = MockWebServer()
      server.start()
      try {
        val baseUrl = server.url("").toString().trimEnd('/')
        val client =
          SandboxProviderClient(
            keyVault = vault,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = baseUrl,
          )

        // 1. E2B validation with X-API-Key -> GET /sandboxes
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        val e2b = vault.observeSandboxProviders().value.first { it.providerId == "e2b" }
        val e2bRes = client.testSandboxConnection(e2b, primaryKeyInput = "e2b_test_key")
        assertTrue(e2bRes.isSuccess)
        val e2bReq = server.takeRequest()
        assertEquals("GET", e2bReq.method)
        assertEquals("/sandboxes", e2bReq.path)
        assertEquals("e2b_test_key", e2bReq.getHeader("X-API-Key"))

        // 2. Modal validation with Modal-Key + Modal-Secret -> GET /v1/apps
        val modal = vault.observeSandboxProviders().value.first { it.providerId == "modal" }
        val missingSecret = client.testSandboxConnection(modal, primaryKeyInput = "tok_id_only")
        assertTrue(missingSecret.isFailure)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"apps":[]}"""))
        val modalRes =
          client.testSandboxConnection(
            modal,
            primaryKeyInput = "ak-modal-123",
            secondaryKeyInput = "as-modal-456",
          )
        assertTrue(modalRes.isSuccess)
        val modalReq = server.takeRequest()
        assertEquals("/v1/apps", modalReq.path)
        assertEquals("ak-modal-123", modalReq.getHeader("Modal-Key"))
        assertEquals("as-modal-456", modalReq.getHeader("Modal-Secret"))

        // 3. Daytona Bearer auth 401 error
        server.enqueue(
          MockResponse().setResponseCode(401).setBody("""{"error":"Unauthorized token"}""")
        )
        val daytona = vault.observeSandboxProviders().value.first { it.providerId == "daytona" }
        val daytonaRes = client.testSandboxConnection(daytona, primaryKeyInput = "bad-token")
        assertTrue(daytonaRes.isFailure)
        assertTrue(daytonaRes.exceptionOrNull()?.message?.contains("401") == true)
        val daytonaReq = server.takeRequest()
        assertEquals("Bearer bad-token", daytonaReq.getHeader("Authorization"))
        assertEquals("/sandbox", daytonaReq.path)

        // 4. SandboxTerminalClient routes execution to active cloud sandbox REST when selected
        vault.storeKey(e2b.keystoreAlias, "e2b_live_key".toCharArray()).getOrThrow()
        val configuredE2b = vault.observeSandboxProviders().value.first { it.providerId == "e2b" }
        val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"))
        val terminal =
          SandboxTerminalClient(
            fileRepository = fileRepo,
            dispatcher = dispatcher,
            sandboxProviderClient = client,
          )
        terminal.setActiveSandboxProvider(configuredE2b)
        assertEquals("e2b://api.e2b.app", terminal.currentEndpointUrl())

        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"exit_code":0,"stdout":"cloud-ok","stderr":""}""")
        )
        val cmdRes = terminal.executeCommand("proj-api", "uname -a", "/workspace").getOrThrow()
        assertEquals(0, cmdRes.exitCode)
        assertEquals("cloud-ok", cmdRes.stdout)
        val execReq = server.takeRequest()
        assertEquals("/sandboxes/exec", execReq.path)
        assertEquals("e2b_live_key", execReq.getHeader("X-API-Key"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `sandbox config UI hides URL for defaults, shows Modal secret, and exposes Custom Sandbox fields`() {
    val providers =
      PRECONFIGURED_SANDBOX_PROVIDERS.map { entry ->
        SavedSandboxProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          subtitle = entry.subtitle,
          adapterKind = entry.adapterKind,
          authScheme = entry.authScheme,
          baseUrl = entry.defaultBaseUrl,
          testEndpointPath = entry.testEndpointPath,
          keystoreAlias = entry.keystoreAlias,
          secondaryKeystoreAlias = entry.secondaryKeystoreAlias,
          primaryKeyLabel = entry.primaryKeyLabel,
          secondaryKeyLabel = entry.secondaryKeyLabel,
          requiresSecondarySecret = entry.requiresSecondarySecret,
          isLocalFallback = entry.isLocalFallback,
          isConfigured = entry.isLocalFallback,
        )
      }

    var selectedId by mutableStateOf("e2b")
    var testedProviderId: String? = null
    var savedProviderId: String? = null

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        SandboxProviderSection(
          providers = providers,
          activeSandboxProviderId = "docker_local",
          selectedSandboxProviderId = selectedId,
          isTestingConnection = false,
          validationMessage = null,
          validationSuccess = null,
          onSelectProvider = { selectedId = it },
          onTestConnection = { id, _, _, _, _ -> testedProviderId = id },
          onSaveAndActivatePreconfigured = { id, _, _ -> savedProviderId = id },
          onSaveAndActivateCustom = { _, _, _, _ -> },
          onActivateProvider = {},
          onRevokeSandboxKey = {},
          onDeleteCustomSandbox = {},
        )
      }
    }

    // Default E2B: URL input hidden, Secondary key hidden, Test Connection + Save & Activate visible
    assertEquals(0, composeRule.onAllNodesWithTag("custom_sandbox_url_input").fetchSemanticsNodes().size)
    assertEquals(0, composeRule.onAllNodesWithTag("sandbox_secondary_key_input").fetchSemanticsNodes().size)
    composeRule.onNodeWithTag("sandbox_api_key_input").performTextInput("e2b_key_123")
    composeRule.onNodeWithTag("sandbox_test_connection_button").performClick()
    assertEquals("e2b", testedProviderId)
    composeRule.onNodeWithTag("sandbox_save_activate_button").performClick()
    assertEquals("e2b", savedProviderId)

    // Switch to Modal: shows Secondary Secret input
    composeRule.onNodeWithTag("sandbox_provider_chip_modal").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sandbox_secondary_key_input").assertIsDisplayed()

    // Switch to Custom Sandbox: exposes Provider Name + Base Endpoint URL + API Key
    composeRule.onNodeWithTag("sandbox_provider_chip_custom").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("custom_sandbox_name_input").assertIsDisplayed()
    composeRule.onNodeWithTag("custom_sandbox_url_input").assertIsDisplayed()
  }

  @Test
  fun `agent chat bar sandbox selector switches between Docker Local and configured cloud sandbox`() {
    val sandboxes =
      listOf(
        SavedSandboxProviderConfig(
          providerId = "e2b",
          displayName = "E2B",
          slug = "e2b",
          subtitle = "Code Interpreter / Cloud Sandboxes",
          adapterKind = SandboxAdapterKind.E2B,
          authScheme = SandboxAuthScheme.X_API_KEY,
          baseUrl = "https://api.e2b.app",
          testEndpointPath = "/sandboxes",
          keystoreAlias = "byok_sandbox_e2b",
          isConfigured = true,
        ),
        SavedSandboxProviderConfig(
          providerId = "daytona",
          displayName = "Daytona",
          slug = "daytona",
          subtitle = "Cloud Development Environments",
          adapterKind = SandboxAdapterKind.DAYTONA,
          authScheme = SandboxAuthScheme.BEARER,
          baseUrl = "https://app.daytona.io/api",
          testEndpointPath = "/sandbox",
          keystoreAlias = "byok_sandbox_daytona",
          isConfigured = false, // not ready, should not appear as ready option
        ),
        SavedSandboxProviderConfig(
          providerId = "docker_local",
          displayName = "Ubuntu on device (PRoot)",
          slug = "local",
          subtitle = "Built-in Local & WSS Bridge Fallback",
          adapterKind = SandboxAdapterKind.DOCKER_LOCAL,
          authScheme = SandboxAuthScheme.NONE_LOCAL,
          baseUrl = "wss://localhost:8080/sandbox",
          testEndpointPath = "/health",
          keystoreAlias = "byok_sandbox_wss_bearer",
          isLocalFallback = true,
          isConfigured = true,
        ),
      )

    var activeSandboxId by mutableStateOf("docker_local")

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        com.shellpilot.app.presentation.shell.MainScreen(
          uiState =
            com.shellpilot.app.presentation.shell.MainUiState(
              activeProject =
                ProjectContext(
                  id = "proj-1",
                  name = "test",
                  branch = "main",
                  sandboxImage = "ubuntu:24.04",
                  remotePath = "/workspace/test",
                ),
              projects =
                listOf(
                  ProjectContext(
                    id = "proj-1",
                    name = "test",
                    branch = "main",
                    sandboxImage = "ubuntu:24.04",
                    remotePath = "/workspace/test",
                  )
                ),
              messages = listOf(AgentMessage(id = "m1", isAgent = true, timestamp = "READY", body = "Hi")),
              sandboxProviders = sandboxes,
              activeSandboxProviderId = activeSandboxId,
            ),
          onEvent = { event ->
            if (event is com.shellpilot.app.presentation.shell.MainUiEvent.ActivateSandboxProvider) {
              activeSandboxId = event.providerId
            }
          },
        )
      }
    }

    composeRule.onNodeWithTag("chat_sandbox_selector_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("chat_sandbox_dropdown").assertIsDisplayed()
    // Unconfigured Daytona should not clutter ready options
    assertEquals(0, composeRule.onAllNodesWithTag("sandbox_select_option_daytona").fetchSemanticsNodes().size)
    // Configured E2B should be selectable
    composeRule.onNodeWithTag("sandbox_select_option_e2b").performClick()
    assertEquals("e2b", activeSandboxId)
    composeRule.onNodeWithTag("chat_sandbox_selector_button").assertTextContains("E2B", substring = true)
  }
}
