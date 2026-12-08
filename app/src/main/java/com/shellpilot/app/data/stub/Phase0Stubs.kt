package com.shellpilot.app.data.stub

import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.KeyCategory
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.PRECONFIGURED_SANDBOX_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.WorkspaceShellRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Legacy Phase 0-2 stub kept for isolated test compatibility; runtime uses [com.shellpilot.app.data.security.SecureKeyVault].
 * Contains zero hardcoded API keys.
 */
class Phase0KeyVaultStub : KeyVaultRepository {
  private val llmConfig = MutableStateFlow(LlmConfig())
  private val biometricEnabled = MutableStateFlow(false)
  private val vaultUnlocked = MutableStateFlow(true)
  private val providerConfigs =
    MutableStateFlow(
      PRECONFIGURED_PROVIDERS.map { entry ->
        SavedProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          protocol = entry.protocol,
          baseUrl = entry.defaultBaseUrl,
          keystoreAlias = entry.keystoreAlias,
          defaultModel = entry.defaultModel,
        )
      }
    )
  private val chatModelSelection = MutableStateFlow<ChatModelSelection>(ChatModelSelection.GlobalAuto)
  private val sandboxProviders =
    MutableStateFlow(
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
    )
  private val activeSandboxProviderId = MutableStateFlow("docker_local")
  private val slots =
    MutableStateFlow(
      listOf(
        ProviderKeySlot(
          id = "anthropic",
          providerName = "Anthropic Claude",
          alias = "byok_anthropic_api_key",
          category = KeyCategory.LLM_PROVIDER,
          storageBackend = "Android Keystore · AES256-GCM",
          isConfigured = false,
        ),
        ProviderKeySlot(
          id = "openai",
          providerName = "OpenAI Responses",
          alias = "byok_openai_api_key",
          category = KeyCategory.LLM_PROVIDER,
          storageBackend = "Android Keystore · AES256-GCM",
          isConfigured = false,
        ),
        ProviderKeySlot(
          id = "gemini",
          providerName = "Google Gemini",
          alias = "byok_gemini_api_key",
          category = KeyCategory.LLM_PROVIDER,
          storageBackend = "Android Keystore · AES256-GCM",
          isConfigured = false,
        ),
        ProviderKeySlot(
          id = "github",
          providerName = "GitHub OAuth / PAT",
          alias = "byok_github_pat",
          category = KeyCategory.GIT_PROVIDER,
          storageBackend = "EncryptedSharedPreferences",
          isConfigured = false,
        ),
        ProviderKeySlot(
          id = "sandbox",
          providerName = "Remote Sandbox Token",
          alias = "byok_sandbox_wss_bearer",
          category = KeyCategory.SANDBOX_AUTH,
          storageBackend = "Android Keystore · AES256-GCM",
          isConfigured = false,
        ),
      )
    )

  override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = slots.asStateFlow()

  override fun observeLlmConfig(): StateFlow<LlmConfig> = llmConfig.asStateFlow()

  override fun observeBiometricLockEnabled(): StateFlow<Boolean> = biometricEnabled.asStateFlow()

  override fun observeIsVaultUnlocked(): StateFlow<Boolean> = vaultUnlocked.asStateFlow()

  override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> =
    providerConfigs.asStateFlow()

  override fun observeChatModelSelection(): StateFlow<ChatModelSelection> =
    chatModelSelection.asStateFlow()

  override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> =
    sandboxProviders.asStateFlow()

  override fun observeActiveSandboxProviderId(): StateFlow<String> =
    activeSandboxProviderId.asStateFlow()

  override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> {
    secretChars.fill('\u0000')
    return Result.failure(UnsupportedOperationException("Use SecureKeyVault"))
  }

  override suspend fun revokeKey(alias: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun addProviderApiKey(
    providerId: String,
    label: String,
    secretChars: CharArray,
  ): Result<ProviderApiKeyEntry> {
    secretChars.fill('\u0000')
    return Result.failure(UnsupportedOperationException("Use SecureKeyVault"))
  }

  override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun setProviderKeyRoutingMode(
    providerId: String,
    mode: ProviderKeyRoutingMode,
  ): Result<Unit> = Result.success(Unit)

  override suspend fun updateKeyTestStatus(
    providerId: String,
    alias: String,
    success: Boolean,
    message: String?,
  ): Result<Unit> = Result.success(Unit)

  override suspend fun readSecret(alias: String): String? = null

  override suspend fun getMaskedPreview(alias: String): String? = null

  override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> {
    llmConfig.value = config
    return Result.success(Unit)
  }

  override suspend fun saveCustomProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
    protocol: LlmProviderType,
    defaultModel: String,
  ): Result<SavedProviderConfig> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun deleteCustomProvider(providerId: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun updateProviderFetchedModels(
    providerId: String,
    models: List<ProviderModelInfo>,
  ): Result<Unit> = Result.success(Unit)

  override suspend fun updateProviderEnabledModels(
    providerId: String,
    enabledModelIds: List<String>,
  ): Result<Unit> = Result.success(Unit)

  override suspend fun updateModelTestStatus(
    providerId: String,
    modelId: String,
    status: ModelTestStatus,
    message: String?,
  ): Result<Unit> = Result.success(Unit)

  override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> {
    chatModelSelection.value = selection
    return Result.success(Unit)
  }

  override suspend fun saveCustomSandboxProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
  ): Result<SavedSandboxProviderConfig> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Use SecureKeyVault"))

  override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> {
    activeSandboxProviderId.value = providerId
    return Result.success(Unit)
  }

  override suspend fun setBiometricLockEnabled(enabled: Boolean) {
    biometricEnabled.value = enabled
  }

  override fun setVaultUnlocked(unlocked: Boolean) {
    vaultUnlocked.value = unlocked
  }
}

class Phase0WorkspaceShellStub : WorkspaceShellRepository {
  override fun getAvailableProjects(): List<ProjectContext> =
    listOf(
      ProjectContext(
        id = "proj-api",
        name = "edge-gateway-ts",
        branch = "feat/jwt-rotation",
        sandboxImage = "node:22-alpine · isolated",
        remotePath = "/root/projects/proj-api",
      ),
      ProjectContext(
        id = "proj-cli",
        name = "rust-sandbox-daemon",
        branch = "main",
        sandboxImage = "rust:1.83-slim · isolated",
        remotePath = "/root/projects/proj-cli",
      ),
      ProjectContext(
        id = "proj-k8s",
        name = "infra-manifests",
        branch = "chore/network-policy",
        sandboxImage = "python:3.12-alpine · isolated",
        remotePath = "/root/projects/proj-k8s",
      ),
    )

  override fun getInitialMessages(): List<AgentMessage> =
    listOf(
      AgentMessage(
        id = "welcome-1",
        isAgent = true,
        timestamp = "READY",
        body =
          "ShellPilot Phase 2 online: scoped file engine, on-device Ubuntu with optional WebSocket sandbox, and market stream telemetry are active.",
      )
    )
}
