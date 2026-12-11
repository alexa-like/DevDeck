package com.shellpilot.app.domain.repository

import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitHubBranch
import com.shellpilot.app.domain.model.GitHubPullRequest
import com.shellpilot.app.domain.model.GitHubRepoSummary
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.ModelProbeResult
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderCatalogEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotSetupProgress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Security-First BYOK port.
 * Backed by Android Keystore MasterKey (AES256-GCM)
 * and EncryptedSharedPreferences (AES256-SIV / AES256-GCM).
 */
interface KeyVaultRepository {
  val clientInstanceId: String
    get() = "sp_default_instance"
  fun observeKeySlots(): Flow<List<ProviderKeySlot>>
  fun observeLlmConfig(): StateFlow<LlmConfig>
  fun observeBiometricLockEnabled(): StateFlow<Boolean>
  fun observeIsVaultUnlocked(): StateFlow<Boolean>
  fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>>
  fun observeChatModelSelection(): StateFlow<ChatModelSelection>
  fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>>
  fun observeActiveSandboxProviderId(): StateFlow<String>
  suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit>
  suspend fun revokeKey(alias: String): Result<Unit>
  suspend fun readSecret(alias: String): String?
  suspend fun getMaskedPreview(alias: String): String?
  suspend fun addProviderApiKey(
    providerId: String,
    label: String,
    secretChars: CharArray,
  ): Result<ProviderApiKeyEntry>
  suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit>
  suspend fun setProviderKeyRoutingMode(
    providerId: String,
    mode: ProviderKeyRoutingMode,
  ): Result<Unit>
  suspend fun updateKeyTestStatus(
    providerId: String,
    alias: String,
    success: Boolean,
    message: String?,
  ): Result<Unit>
  suspend fun updateLlmConfig(config: LlmConfig): Result<Unit>
  suspend fun saveCustomProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
    protocol: LlmProviderType = LlmProviderType.OPENAI_COMPATIBLE,
    defaultModel: String = "",
  ): Result<SavedProviderConfig>
  suspend fun deleteCustomProvider(providerId: String): Result<Unit>
  suspend fun updateProviderFetchedModels(
    providerId: String,
    models: List<ProviderModelInfo>,
  ): Result<Unit>
  suspend fun updateProviderEnabledModels(
    providerId: String,
    enabledModelIds: List<String>,
  ): Result<Unit>
  suspend fun updateModelTestStatus(
    providerId: String,
    modelId: String,
    status: ModelTestStatus,
    message: String? = null,
  ): Result<Unit>
  suspend fun updateModelProbeResult(
    providerId: String,
    modelId: String,
    status: ModelTestStatus,
    message: String? = null,
    latencyMs: Long? = null,
    testedAtMs: Long? = null,
  ): Result<Unit> = updateModelTestStatus(providerId, modelId, status, message)
  suspend fun addManualProviderModel(
    providerId: String,
    modelId: String,
    displayName: String? = null,
  ): Result<ProviderModelInfo> =
    Result.failure(UnsupportedOperationException("Manual model entry is not implemented"))
  suspend fun removeManualProviderModel(
    providerId: String,
    modelId: String,
  ): Result<Unit> =
    Result.failure(UnsupportedOperationException("Manual model removal is not implemented"))
  suspend fun updateProviderBaseUrl(
    providerId: String,
    baseUrl: String,
  ): Result<Unit> = Result.success(Unit)
  suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit>
  suspend fun saveCustomSandboxProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
  ): Result<SavedSandboxProviderConfig>
  suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit>
  suspend fun setActiveSandboxProvider(providerId: String): Result<Unit>
  suspend fun applyKeylessCatalogOverrides(entries: List<ProviderCatalogEntry>) = Unit
  suspend fun syncCliBackedProviders(configs: List<SavedProviderConfig>) = Unit
  suspend fun setBiometricLockEnabled(enabled: Boolean)
  fun setVaultUnlocked(unlocked: Boolean)
}

/**
 * Direct GitHub OAuth device-flow authentication port.
 */
interface GitHubAuthPort {
  val authState: StateFlow<GitHubAuthState>
  suspend fun refreshSession()
  fun signInWithGitHub()
  fun cancelSignIn()
  suspend fun signOut()
}

/**
 * GitHub repository listing, workspace pull, status inspection, and commit/push sync port.
 */
interface GitSyncPort {
  suspend fun listRepositories(): Result<List<GitHubRepoSummary>>
  suspend fun pullRepositoryIntoWorkspace(
    projectId: String,
    repoFullName: String,
    branch: String,
  ): Result<Int>
  suspend fun inspectWorkspaceStatus(projectId: String): Result<GitWorkspaceSyncState>
  suspend fun commitAndPushWorkspace(
    projectId: String,
    repoFullName: String,
    branch: String,
    commitMessage: String,
  ): Result<String>
  suspend fun listBranches(repoFullName: String): Result<List<GitHubBranch>>
  suspend fun createBranch(
    repoFullName: String,
    newBranchName: String,
    sourceBranch: String,
  ): Result<GitHubBranch>
  suspend fun listPullRequests(
    repoFullName: String,
    state: String = "open",
  ): Result<List<GitHubPullRequest>>
  suspend fun createPullRequest(
    repoFullName: String,
    title: String,
    body: String,
    headBranch: String,
    baseBranch: String,
    isDraft: Boolean = false,
  ): Result<GitHubPullRequest>

  suspend fun createRepository(
    name: String,
    description: String = "",
    isPrivate: Boolean = false,
    autoInit: Boolean = true,
  ): Result<GitHubRepoSummary> =
    Result.failure(UnsupportedOperationException("Repository creation is unavailable."))

  suspend fun cloneRepository(
    projectId: String,
    repoUrlOrSlug: String,
    branch: String? = null,
  ): Result<String> =
    Result.failure(UnsupportedOperationException("Git clone is unavailable."))

  suspend fun initRepository(projectId: String, defaultBranch: String = "main"): Result<String> =
    Result.failure(UnsupportedOperationException("Local git init is unavailable."))

  suspend fun configureRemote(
    projectId: String,
    remoteUrl: String,
    remoteName: String = "origin",
  ): Result<String> =
    Result.failure(UnsupportedOperationException("Remote configuration is unavailable."))

  suspend fun stageFile(projectId: String, path: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Staging is unavailable."))

  suspend fun stageAll(projectId: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Staging is unavailable."))

  suspend fun unstageFile(projectId: String, path: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Unstaging is unavailable."))

  suspend fun discardFileChanges(projectId: String, path: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("Discard changes is unavailable."))

  suspend fun loadFileDiff(
    projectId: String,
    path: String,
    staged: Boolean = false,
  ): Result<String> = Result.success("")

  suspend fun commitChanges(projectId: String, commitMessage: String): Result<String> =
    Result.failure(UnsupportedOperationException("Local commit is unavailable."))

  suspend fun pullChanges(projectId: String): Result<String> =
    Result.failure(UnsupportedOperationException("Git pull is unavailable."))

  suspend fun pushChanges(projectId: String, branch: String? = null): Result<String> =
    Result.failure(UnsupportedOperationException("Git push is unavailable."))

  suspend fun fetchRemote(projectId: String): Result<String> =
    Result.failure(UnsupportedOperationException("Git fetch is unavailable."))

  suspend fun checkoutBranch(
    projectId: String,
    branchName: String,
    createIfMissing: Boolean = false,
  ): Result<String> =
    Result.failure(UnsupportedOperationException("Branch checkout is unavailable."))
}

data class LlmTurnResponse(
  val assistantMessage: String,
  val toolCalls: List<AgentToolCall>,
  val providerUsed: LlmProviderType,
  val modelUsed: String,
  val candidateKey: String? = null,
)

sealed interface LlmStreamEvent {
  data class TextDelta(val text: String) : LlmStreamEvent

  data class ReasoningDelta(val text: String) : LlmStreamEvent

  data class ToolCallStarted(val toolName: String? = null) : LlmStreamEvent

  data class ProviderSelected(val providerId: String, val modelId: String) : LlmStreamEvent

  data class Usage(val inputTokens: Int? = null, val outputTokens: Int? = null) : LlmStreamEvent

  data object Finished : LlmStreamEvent
}

class LlmStreamInterruptedException(
  val partialText: String,
  val toolCallStarted: Boolean,
  cause: Throwable,
) : IOException("Provider stream ended before its completion marker.", cause)

/**
 * Live streaming multi-provider LLM client (Gemini, Anthropic, OpenAI/Custom).
 */
interface AgentLlmClient {
  suspend fun isConfigured(): Boolean
  suspend fun testConnection(): Result<String>
  suspend fun testProviderKey(
    protocol: LlmProviderType,
    baseUrl: String,
    apiKey: String,
    fallbackModel: String,
  ): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))
  suspend fun testProviderKey(
    protocol: LlmProviderType,
    baseUrl: String,
    apiKey: String,
    fallbackModel: String,
    requiresApiKey: Boolean = true,
  ): Result<String> = testProviderKey(protocol, baseUrl, apiKey, fallbackModel)
  suspend fun fetchProviderModels(provider: SavedProviderConfig): Result<List<ProviderModelInfo>> =
    Result.failure(UnsupportedOperationException("Not implemented"))
  suspend fun testSingleModel(provider: SavedProviderConfig, modelId: String): Result<String> =
    Result.failure(UnsupportedOperationException("Not implemented"))
  suspend fun probeModelQuick(
    provider: SavedProviderConfig,
    modelId: String,
  ): Result<ModelProbeResult> {
    val startNs = System.nanoTime()
    return testSingleModel(provider, modelId).map { summary ->
      val elapsed = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
      ModelProbeResult(
        providerId = provider.providerId,
        modelId = modelId,
        success = true,
        latencyMs = elapsed,
        message = summary,
      )
    }
  }
  suspend fun planNextTurn(
    project: ProjectContext,
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    onTokenDelta: (String) -> Unit = {},
  ): Result<LlmTurnResponse>

  suspend fun planNextTurnWithSelection(
    project: ProjectContext,
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    selectionOverride: ChatModelSelection? = null,
    onTokenDelta: (String) -> Unit = {},
  ): Result<LlmTurnResponse> =
    planNextTurn(
      project = project,
      conversation = conversation,
      workspaceFiles = workspaceFiles,
      mode = mode,
      effort = effort,
      onTokenDelta = onTokenDelta,
    )

  suspend fun planNextTurnStream(
    project: ProjectContext,
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    thinkingEnabled: Boolean = true,
    routingPreference: RoutingPreference = RoutingPreference.BALANCED,
    pinnedCandidateKey: String? = null,
    excludedCandidateKeys: Set<String> = emptySet(),
    allowCrossProviderEscalation: Boolean = false,
    onEvent: (LlmStreamEvent) -> Unit,
  ): Result<LlmTurnResponse> =
    planNextTurn(
      project = project,
      conversation = conversation,
      workspaceFiles = workspaceFiles,
      mode = mode,
      effort = effort,
      onTokenDelta = { onEvent(LlmStreamEvent.TextDelta(it)) },
    )

  suspend fun continueAfterStreamFailure(
    project: ProjectContext,
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    partialAssistantText: String,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    thinkingEnabled: Boolean = true,
    routingPreference: RoutingPreference = RoutingPreference.BALANCED,
    pinnedCandidateKey: String? = null,
    excludedCandidateKeys: Set<String> = emptySet(),
    allowCrossProviderEscalation: Boolean = false,
    onEvent: (LlmStreamEvent) -> Unit,
  ): Result<LlmTurnResponse> {
    val continuationConversation =
      conversation +
        AgentMessage(
          id = "stream-resume-assistant",
          isAgent = true,
          timestamp = "CONTINUATION",
          body = partialAssistantText,
        ) +
        AgentMessage(
          id = "stream-resume-instruction",
          isAgent = false,
          timestamp = "CONTINUATION",
          body =
            "The previous response was interrupted. Continue from the exact end of the assistant " +
              "text above. Do not repeat any of that text; provide only the continuation.",
        )
    return planNextTurnStream(
      project = project,
      conversation = continuationConversation,
      workspaceFiles = workspaceFiles,
      mode = mode,
      effort = effort,
      thinkingEnabled = thinkingEnabled,
      routingPreference = routingPreference,
      pinnedCandidateKey = pinnedCandidateKey,
      excludedCandidateKeys = excludedCandidateKeys,
      allowCrossProviderEscalation = allowCrossProviderEscalation,
      onEvent = onEvent,
    )
  }
}

/** Local Ubuntu/PRoot execution port with optional remote sandbox transports. */
interface SandboxTransport {
  fun observeConnectionState(): StateFlow<SandboxConnectionState>
  fun observeTerminalStream(): StateFlow<List<TerminalLine>>
  fun observeLastExitCode(): StateFlow<Int?>
  fun observeCommandHistory(): StateFlow<List<String>>
  fun observeIsCommandRunning(): StateFlow<Boolean>

  suspend fun connectRemote(
    endpointWss: String,
    sessionToken: String,
    projectId: String,
  ): Result<Unit>

  suspend fun disconnect(): Result<Unit>

  suspend fun executeCommand(
    projectId: String,
    command: String,
    workingDir: String,
  ): Result<CommandExecutionResult>

  suspend fun sendInterrupt()
  fun clearTerminal()
  fun setActiveProject(projectId: String) {}
  fun clearWorkspaceState(projectId: String) {}
  fun currentEndpointUrl(): String? = null
  fun setActiveSandboxProvider(provider: SavedSandboxProviderConfig?) {}
  fun currentSessionStats(): Pair<Int, Long> = 0 to 0L
  fun observeProotEnvironment(): StateFlow<ProotEnvironmentSnapshot> =
    MutableStateFlow(ProotEnvironmentSnapshot())
  fun observeProotSetupProgress(): StateFlow<ProotSetupProgress> =
    MutableStateFlow(ProotSetupProgress())
  fun refreshProotEnvironment(): ProotEnvironmentSnapshot = ProotEnvironmentSnapshot()
  suspend fun setupUbuntuBase(forceReinstall: Boolean = false): Result<Unit> =
    setupProotEnvironment(forceReinstall)
  suspend fun setupDeveloperPackages(forceReinstall: Boolean = false): Result<Unit> =
    setupProotEnvironment(forceReinstall)
  suspend fun setupProotEnvironment(forceReinstall: Boolean = false): Result<Unit> =
    Result.failure(UnsupportedOperationException("On-device PRoot runtime requires Android Context."))
  suspend fun checkProotPackageUpdates(): Result<ProotPackageUpdateCheck> =
    Result.failure(UnsupportedOperationException("On-device PRoot runtime requires Android Context."))
  suspend fun updateProotPackages(): Result<Unit> =
    Result.failure(UnsupportedOperationException("On-device PRoot runtime requires Android Context."))
  fun pauseProotSetup() {}
  fun resumeProotSetup() {}
  suspend fun runProotDiagnostic(
    command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
  ): Result<CommandExecutionResult> =
    Result.failure(UnsupportedOperationException("On-device PRoot runtime requires Android Context."))
  suspend fun installToolchain(tool: String): Result<String> =
    Result.failure(UnsupportedOperationException("Toolchain installation unavailable."))
  fun resetRuntimeKeepingProjects(): Result<Unit> =
    Result.failure(UnsupportedOperationException("Reset runtime unavailable."))

  fun observePtyActive(): StateFlow<Boolean> = MutableStateFlow(false)
  fun isLocalProotReady(): Boolean = false

  suspend fun startPtySession(
    projectId: String,
    workingDir: String,
  ): Result<Unit> =
    Result.failure(UnsupportedOperationException("Interactive PTY requires PRoot runtime."))

  suspend fun sendPtyInput(rawInput: String): Result<Unit> =
    Result.failure(UnsupportedOperationException("No active interactive PTY session."))

  fun resizePty(cols: Int, rows: Int) {}

  suspend fun stopPtySession(): Result<Unit> = Result.success(Unit)

  fun startLocalDevServer(
    projectId: String,
    command: String,
    workingDir: String,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<() -> Unit> =
    Result.failure(UnsupportedOperationException("Local PRoot dev server unavailable."))
}

/**
 * Non-blocking, backpressure-aware financial tick ingestion service.
 */
interface MarketStreamSource {
  val telemetry: StateFlow<MarketTelemetrySnapshot>
  fun startReplayStream()
  fun connectWebSocket(wssUrl: String)
  fun pauseStream()
  fun injectBurst(tickCount: Int = 500)
}

/**
 * Sandboxed project file operations scoped strictly inside the active project root.
 */
interface WorkspaceFileRepository {
  fun observeFileTree(projectId: String): Flow<List<FileNode>>
  suspend fun ensureProjectInitialized(projectId: String)
  suspend fun listDir(projectId: String, relativePath: String, depth: Int = 3): Result<List<FileNode>>
  suspend fun readFile(projectId: String, relativePath: String): Result<String>
  suspend fun readFilePrefix(
    projectId: String,
    relativePath: String,
    maxChars: Int,
  ): Result<String> = readFile(projectId, relativePath).map { it.take(maxChars.coerceAtLeast(0)) }
  suspend fun writeFile(projectId: String, relativePath: String, content: String): Result<Unit>
  suspend fun deleteFile(projectId: String, relativePath: String): Result<Unit>
  suspend fun renameFile(
    projectId: String,
    oldRelativePath: String,
    newRelativePath: String,
  ): Result<Unit> = Result.failure(UnsupportedOperationException("Rename not implemented"))
  suspend fun createDir(projectId: String, relativePath: String): Result<Unit>
  suspend fun refreshFileTree(projectId: String) {}
  fun projectRootDir(projectId: String): File? = null
}

/**
 * Enforces Human-in-the-Loop (HITL) approval before executing mutating or destructive tool schemas.
 */
interface ToolExecutor {
  suspend fun dispatchToolCall(projectId: String, toolCall: AgentToolCall): ToolExecutionResult
}

interface WebSearchPort {
  suspend fun search(query: String, maxResults: Int = 5): Result<List<WebSearchResult>>
}

/**
 * Project catalog and initial context provider.
 */
interface WorkspaceShellRepository {
  fun getAvailableProjects(): List<ProjectContext>
  fun getInitialMessages(): List<AgentMessage>
}
