package com.shellpilot.app.presentation.shell

import com.shellpilot.app.data.backend.BackendCapabilities
import com.shellpilot.app.data.llm.ModelHealthSnapshot
import com.shellpilot.app.data.llm.ProviderUsageSnapshot
import com.shellpilot.app.domain.agent.AgentCheckpointSummary
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthSessionState
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderRuntimeState
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitHubRepoSummary
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisMessage
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.PreviewViewportMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.RecentChatSummary
import com.shellpilot.app.domain.model.WorkspaceChatSummary
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SandboxUsageSnapshot
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.domain.model.WorkspaceTab

enum class ProviderViewMode {
  LIST,
  GRID,
}

enum class NotificationTone {
  INFO,
  SUCCESS,
  ERROR,
}

data class FloatingNotification(
  val id: Long,
  val message: String,
  val tone: NotificationTone = NotificationTone.INFO,
)

data class MainUiState(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val isThemeLoaded: Boolean = false,
  val activeTab: WorkspaceTab = WorkspaceTab.AGENT,
  val activeProject: ProjectContext,
  val projects: List<ProjectContext>,
  val loopState: AgentLoopState = AgentLoopState.Idle,
  val messages: List<AgentMessage> = emptyList(),
  val chats: List<WorkspaceChatSummary> = emptyList(),
  val activeChatId: String? = null,
  val fileNodes: List<FileNode> = emptyList(),
  val expandedDirectories: Set<String> = emptySet(),
  val currentDirectory: String = "",
  val explicitFolders: Set<String> = emptySet(),
  val selectedFilePreview: WorkspaceFilePreview? = null,
  val fileActionError: String? = null,
  val terminalLines: List<TerminalLine> = emptyList(),
  val sandboxConnectionState: SandboxConnectionState = SandboxConnectionState.DISCONNECTED,
  val lastExitCode: Int? = null,
  val commandHistory: List<String> = emptyList(),
  val isTerminalCommandRunning: Boolean = false,
  val isPtyActive: Boolean = false,
  val marketTelemetry: MarketTelemetrySnapshot = MarketTelemetrySnapshot(),
  val isMarketTelemetryEnabled: Boolean = false,
  val sandboxEndpointUrl: String = "",
  val keySlots: List<ProviderKeySlot> = emptyList(),
  val llmConfig: LlmConfig = LlmConfig(),
  val providerConfigs: List<SavedProviderConfig> = emptyList(),
  val chatModelSelection: ChatModelSelection = ChatModelSelection.GlobalAuto,
  val routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  val selectedProviderIdForConfig: String = "openai",
  val isProviderDetailOpen: Boolean = false,
  val providerViewMode: ProviderViewMode = ProviderViewMode.LIST,
  val revealedKeySecretsByAlias: Map<String, String> = emptyMap(),
  val testingKeyAliases: Set<String> = emptySet(),
  val isTestingProviderKey: Boolean = false,
  val keyValidationMessage: String? = null,
  val keyValidationSuccess: Boolean? = null,
  val openRouterAuthorizationUrl: String? = null,
  val isOpenRouterConnecting: Boolean = false,
  val isFetchingModels: Boolean = false,
  val isBatchTestingModels: Boolean = false,
  val testingModelIds: Set<String> = emptySet(),
  val isAutoPingingModels: Boolean = false,
  val lastAutoPingSummary: String? = null,
  val lastAutoPingAtMs: Long = 0L,
  val isTestingLlmConnection: Boolean = false,
  val sandboxProviders: List<SavedSandboxProviderConfig> = emptyList(),
  val activeSandboxProviderId: String = "docker_local",
  val selectedSandboxProviderIdForConfig: String = "e2b",
  val isTestingSandboxConnection: Boolean = false,
  val sandboxValidationMessage: String? = null,
  val sandboxValidationSuccess: Boolean? = null,
  val isBiometricLockEnabled: Boolean = false,
  val isVaultUnlocked: Boolean = true,
  val vaultStatusMessage: String? = null,
  val activeNotification: FloatingNotification? = null,
  val gitHubAuthState: GitHubAuthState = GitHubAuthState.SignedOut,
  val gitHubRepos: List<GitHubRepoSummary> = emptyList(),
  val isLoadingRepos: Boolean = false,
  val gitSyncState: GitWorkspaceSyncState = GitWorkspaceSyncState(),
  val isGitRepoSheetOpen: Boolean = false,
  val isGitHubWorkspaceHubOpen: Boolean = false,
  val gitHubWorkspaceHubInitialTab: Int = 0,
  val isCreatingGitHubRepo: Boolean = false,
  val isCloningRepo: Boolean = false,
  val isBranchPrSheetOpen: Boolean = false,
  val isDraftingPrWithAi: Boolean = false,
  val lastAiPrDraft: Pair<String, String>? = null,
  val isProjectSwitcherOpen: Boolean = false,
  val isSandboxConfigOpen: Boolean = false,
  val isMarketSheetOpen: Boolean = false,
  val isAgentMetricsDashboardOpen: Boolean = false,
  val selectedToolForApproval: AgentToolCall? = null,
  val selectedKeySlot: ProviderKeySlot? = null,
  val isSessionAutoAllowEnabled: Boolean = false,
  val isAlwaysAllowEnabled: Boolean = false,
  val isSettingsOpen: Boolean = false,
  val activeSettingsSection: SettingsSection? = null,
  val accentPreset: UiAccentPreset = UiAccentPreset.MONOCHROME,
  val fontScale: UiFontScale = UiFontScale.STANDARD,
  val chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.CARD,
  val accountProfile: AccountProfile = AccountProfile(),
  val recentChats: List<RecentChatSummary> = emptyList(),
  val sandboxUsage: SandboxUsageSnapshot? = null,
  val externalConnectors: List<ExternalConnectorState> =
    ExternalConnectorType.entries.map { ExternalConnectorState(type = it) },
  val livePreviewState: LivePreviewState = LivePreviewState(),
  val isPreviewViewerOpen: Boolean = false,
  val prootEnvironment: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(),
  val prootSetupProgress: ProotSetupProgress = ProotSetupProgress(),
  val prootPackageUpdateState: ProotPackageUpdateState = ProotPackageUpdateState(),
  val jarvisConfig: JarvisConfig = JarvisConfig(),
  val jarvisState: JarvisState = JarvisState.IDLE,
  val jarvisMessages: List<JarvisMessage> = emptyList(),
  val isJarvisChatOpen: Boolean = false,
  val jarvisLiveTranscript: String = "",
  val jarvisVoiceError: String? = null,
  val prootDiagnosticReport: ProotDiagnosticReport = ProotDiagnosticReport(),
  val isRuntimeDiagnosticOpen: Boolean = false,
  val appUpdateState: AppUpdateState = AppUpdateState(),
  val floatingSwitcherXFraction: Float = 1.0f,
  val floatingSwitcherYFraction: Float = 0.5f,
  val themeId: String = com.shellpilot.app.ui.theme.DEFAULT_THEME_ID,
  val isThemesPickerOpen: Boolean = false,
  val previousThemeIdBeforePicker: String? = null,
  val agentMode: com.shellpilot.app.domain.model.AgentMode = com.shellpilot.app.domain.model.AgentMode.BUILD,
  val agentEffort: com.shellpilot.app.domain.model.AgentEffort = com.shellpilot.app.domain.model.AgentEffort.MEDIUM,
  val isThinkingEnabled: Boolean = true,
  val pendingExternalPreviewUrl: String? = null,
  val recentIdeFiles: List<RecentEditorFile> = emptyList(),
  val browserState: BrowserState = BrowserState(),
  val notes: List<WorkspaceNote> = emptyList(),
  val selectedNoteId: String? = null,
  val latestCheckpoint: AgentCheckpointSummary? = null,
  val connectors: List<ConnectorItem> = emptyList(),
  val selectedConnectorDetailId: String? = null,
  val isAddCustomConnectorOpen: Boolean = false,
  val connectorTestingIds: Set<String> = emptySet(),
  val connectorStatusMessage: String? = null,
  val connectorStatusSuccess: Boolean? = null,
  val discoveredMcpPreviewTools: List<ConnectorToolSchema> = emptyList(),
  val isDiscoveringMcpTools: Boolean = false,
  val mcpDiscoveryStatus: String? = null,
  val workspaceAlwaysAllowConnectors: Set<String> = emptySet(),
  val sharedBackendUrl: String = "",
  val backendCapabilities: BackendCapabilities = BackendCapabilities(),
  val backendSyncStatus: String? = null,
  val isSyncingBackend: Boolean = false,
  val isTestingBackend: Boolean = false,
  val backendHealthPing: com.shellpilot.app.data.backend.BackendHealthPingResult? = null,
  val providerUsageSnapshots: Map<String, ProviderUsageSnapshot> = emptyMap(),
  val modelHealthSnapshots: Map<String, ModelHealthSnapshot> = emptyMap(),
  val pendingVercelOAuthUrl: String? = null,
  val cliProviderStates: Map<String, CliProviderRuntimeState> = emptyMap(),
  val cliAuthSession: CliAuthSessionState? = null,
  val isRefreshingCliProviders: Boolean = false,
  val isAgentBackgroundServiceActive: Boolean = false,
) {
  val isAgentRunning: Boolean
    get() =
      loopState is AgentLoopState.Thinking ||
        loopState is AgentLoopState.AwaitingApproval ||
        loopState is AgentLoopState.AwaitingConnectorApproval ||
        loopState is AgentLoopState.ExecutingTool ||
        loopState is AgentLoopState.Observing

  val pendingApprovalCount: Int
    get() =
      messages
        .flatMap { it.toolCalls }
        .count {
          it.requiresHitlApproval &&
            it.approvalStatus == ApprovalStatus.PENDING_APPROVAL &&
            (it !is AgentToolCall.Extension || it.connectorId == null)
        }

  val isActiveLlmConfigured: Boolean
    get() =
      when (val sel = chatModelSelection) {
        is ChatModelSelection.GlobalAuto -> true
        is ChatModelSelection.ProviderAuto ->
          providerConfigs.firstOrNull { it.providerId == sel.providerId }
            ?.isReadyForSelection == true
        is ChatModelSelection.SpecificModel -> {
          val matched = providerConfigs.firstOrNull { it.providerId == sel.providerId }
          if (matched != null) {
            matched.isReadyForSelection
          } else {
            keySlots.firstOrNull { it.alias == llmConfig.activeProvider.slotAlias }?.isConfigured == true
          }
        }
      }

  val hasBoundSandboxToken: Boolean
    get() = keySlots.firstOrNull { it.id == "sandbox" }?.isConfigured == true
}

sealed interface MainUiEvent {
  data class ToggleTheme(val currentlyDark: Boolean) : MainUiEvent
  data class SelectTab(val tab: WorkspaceTab) : MainUiEvent
  data class SetProjectSwitcherOpen(val open: Boolean) : MainUiEvent
  data class SelectProject(val project: ProjectContext) : MainUiEvent
  data class SelectChat(val chatId: String) : MainUiEvent
  data class CreateProject(
    val name: String = "",
    val branch: String = "main",
    val sandboxImage: String = "node:22-alpine",
  ) : MainUiEvent
  data object CreateUntitledWorkspace : MainUiEvent
  data class RenameProject(val projectId: String, val newName: String) : MainUiEvent
  data class DeleteProject(val projectId: String) : MainUiEvent
  data object ClearConversation : MainUiEvent
  data class SubmitAgentPrompt(
    val prompt: String,
    val webSearchEnabled: Boolean = false,
  ) : MainUiEvent
  data object AbortAgent : MainUiEvent
  data object RollbackAgentCheckpoint : MainUiEvent
  data class OpenToolApproval(val toolCall: AgentToolCall?) : MainUiEvent
  data class SubmitHitlDecision(val toolCallId: String, val decision: HitlDecision) : MainUiEvent
  data class SetSessionAutoAllow(val enabled: Boolean) : MainUiEvent
  data class SetAlwaysAllow(val enabled: Boolean) : MainUiEvent
  data class ToggleDirectory(val path: String) : MainUiEvent
  data class SetCurrentDirectory(val path: String) : MainUiEvent
  data object NavigateDirectoryUp : MainUiEvent
  data class OpenFilePreview(val node: FileNode) : MainUiEvent
  data object CloseFilePreview : MainUiEvent
  data class CreateWorkspaceFile(val relativePath: String, val content: String) : MainUiEvent
  data class SaveWorkspaceFile(val relativePath: String, val content: String) : MainUiEvent
  data class CreateWorkspaceDir(val relativePath: String) : MainUiEvent
  data class RenameWorkspaceFile(val oldRelativePath: String, val newRelativePath: String) : MainUiEvent
  data class DeleteWorkspaceFile(val relativePath: String) : MainUiEvent
  data object ClearFileActionError : MainUiEvent
  data class RunTerminalCommand(val command: String) : MainUiEvent
  data class SendTerminalRawInput(val rawInput: String) : MainUiEvent
  data class ResizeTerminalPty(val cols: Int, val rows: Int) : MainUiEvent
  data object TogglePtySession : MainUiEvent
  data object SendTerminalInterrupt : MainUiEvent
  data object ClearTerminal : MainUiEvent
  data class SetSandboxConfigOpen(val open: Boolean) : MainUiEvent
  data class ConnectRemoteSandbox(val endpointWss: String, val sessionToken: String) : MainUiEvent
  data object DisconnectSandbox : MainUiEvent
  data class SetMarketTelemetryEnabled(val enabled: Boolean) : MainUiEvent
  data class SetMarketSheetOpen(val open: Boolean) : MainUiEvent
  data object StartMarketReplay : MainUiEvent
  data object PauseMarketStream : MainUiEvent
  data class InjectMarketBurst(val count: Int = 500) : MainUiEvent
  data class SelectKeySlot(val slot: ProviderKeySlot?) : MainUiEvent
  data class StoreByokKey(val alias: String, val secret: String) : MainUiEvent
  data class RevokeByokKey(val alias: String) : MainUiEvent
  data class UpdateLlmConfig(val config: LlmConfig) : MainUiEvent
  data object TestLlmConnection : MainUiEvent
  data class SelectConfigProvider(val providerId: String) : MainUiEvent
  data class OpenProviderDetail(val providerId: String) : MainUiEvent
  data object CloseProviderDetail : MainUiEvent
  data class SetProviderViewMode(val mode: ProviderViewMode) : MainUiEvent
  data class AddProviderApiKey(
    val providerId: String,
    val label: String,
    val apiKey: String,
  ) : MainUiEvent
  data class RevokeProviderApiKey(val providerId: String, val alias: String) : MainUiEvent
  data class TestSavedProviderKey(val providerId: String, val alias: String) : MainUiEvent
  data class TestAllProviderKeys(val providerId: String) : MainUiEvent
  data class SetProviderKeyRoutingMode(
    val providerId: String,
    val mode: ProviderKeyRoutingMode,
  ) : MainUiEvent
  data class RevealProviderKey(val alias: String) : MainUiEvent
  data class HideProviderKey(val alias: String) : MainUiEvent
  data class TestProviderKey(
    val protocol: LlmProviderType,
    val baseUrl: String,
    val apiKeyInput: String,
    val existingAlias: String?,
    val fallbackModel: String,
  ) : MainUiEvent
  data class SaveProviderKey(val providerId: String, val apiKey: String) : MainUiEvent
  data class SaveCustomProvider(
    val providerId: String?,
    val displayName: String,
    val baseUrl: String,
    val protocol: LlmProviderType,
    val apiKey: String,
  ) : MainUiEvent
  data class DeleteCustomProvider(val providerId: String) : MainUiEvent
  data class UpdateProviderEndpointUrl(
    val providerId: String,
    val baseUrl: String,
  ) : MainUiEvent
  data class FetchProviderModels(val providerId: String) : MainUiEvent
  data class TestSingleModel(val providerId: String, val modelId: String) : MainUiEvent
  data class TestAllProviderModels(
    val providerId: String,
    val modelIds: List<String>,
  ) : MainUiEvent
  data object StopBatchModelTesting : MainUiEvent
  data class SaveProviderEnabledModels(
    val providerId: String,
    val enabledModelIds: List<String>,
  ) : MainUiEvent
  data class AddManualProviderModel(
    val providerId: String,
    val modelId: String,
    val displayName: String? = null,
  ) : MainUiEvent
  data class RemoveManualProviderModel(
    val providerId: String,
    val modelId: String,
  ) : MainUiEvent
  data class ShowNotification(
    val message: String,
    val tone: NotificationTone = NotificationTone.INFO,
  ) : MainUiEvent
  data class DismissNotification(val id: Long) : MainUiEvent
  data class SelectChatModel(val selection: ChatModelSelection) : MainUiEvent
  data class PingAllReadyModels(
    val alwaysFreeOnly: Boolean = false,
    val forceAll: Boolean = true,
  ) : MainUiEvent
  data class SwitchToFastestFreeModel(val alwaysFreeOnly: Boolean = true) : MainUiEvent
  data class SelectSandboxConfigProvider(val providerId: String) : MainUiEvent
  data class TestSandboxProviderConnection(
    val providerId: String,
    val primaryKeyInput: String,
    val secondaryKeyInput: String,
    val customName: String,
    val customBaseUrl: String,
  ) : MainUiEvent
  data class SaveAndActivatePreconfiguredSandbox(
    val providerId: String,
    val primaryKey: String,
    val secondaryKey: String,
  ) : MainUiEvent
  data class SaveAndActivateCustomSandbox(
    val providerId: String?,
    val displayName: String,
    val baseUrl: String,
    val apiKey: String,
  ) : MainUiEvent
  data class ActivateSandboxProvider(val providerId: String) : MainUiEvent
  data class RevokeSandboxProviderKey(val provider: SavedSandboxProviderConfig) : MainUiEvent
  data class DeleteCustomSandboxProvider(val providerId: String) : MainUiEvent
  data class SetBiometricLockEnabled(val enabled: Boolean) : MainUiEvent
  data class SetVaultUnlocked(val unlocked: Boolean) : MainUiEvent
  data class SetVaultStatusMessage(val message: String?) : MainUiEvent
  data object StartOpenRouterSignIn : MainUiEvent
  data class OpenRouterOAuthCallback(val callbackUri: String) : MainUiEvent
  data object ClearOpenRouterAuthorizationUrl : MainUiEvent
  data object DisconnectOpenRouter : MainUiEvent
  data object SignInWithGitHub : MainUiEvent
  data object CancelGitHubSignIn : MainUiEvent
  data object SignOutGitHub : MainUiEvent
  data object RefreshGitHubRepos : MainUiEvent
  data class SetGitRepoSheetOpen(val open: Boolean) : MainUiEvent
  data class SetGitHubWorkspaceHubOpen(val open: Boolean, val initialTab: Int = 0) : MainUiEvent
  data class CreateGitHubRepository(
    val name: String,
    val description: String = "",
    val isPrivate: Boolean = false,
    val autoInit: Boolean = true,
    val cloneIntoWorkspace: Boolean = true,
    val createNewWorkspace: Boolean = false,
  ) : MainUiEvent
  data class CloneGitHubRepository(
    val repoUrlOrSlug: String,
    val branch: String? = null,
    val createNewWorkspace: Boolean = false,
  ) : MainUiEvent
  data class PullGitHubRepo(val repoFullName: String, val branch: String) : MainUiEvent
  data object RefreshGitStatus : MainUiEvent
  data class RequestGitPushApproval(val commitMessage: String) : MainUiEvent
  data class SetBranchPrSheetOpen(val open: Boolean) : MainUiEvent
  data object RefreshBranchesAndPulls : MainUiEvent
  data class CreateGitBranch(val newBranchName: String, val sourceBranch: String) : MainUiEvent
  data class SwitchGitBranch(val targetBranch: String) : MainUiEvent
  data class CreateGitPullRequest(
    val title: String,
    val body: String,
    val headBranch: String,
    val baseBranch: String,
    val isDraft: Boolean = false,
  ) : MainUiEvent
  data class DraftPrWithAi(val headBranch: String, val baseBranch: String) : MainUiEvent
  data class GitInitRepository(val defaultBranch: String = "main") : MainUiEvent
  data class GitConfigureRemote(
    val remoteUrl: String,
    val remoteName: String = "origin",
  ) : MainUiEvent
  data class GitSelectDiffFile(val path: String, val staged: Boolean = false) : MainUiEvent
  data object GitClearDiffSelection : MainUiEvent
  data class GitStageFile(val path: String) : MainUiEvent
  data object GitStageAll : MainUiEvent
  data class GitUnstageFile(val path: String) : MainUiEvent
  data class GitDiscardFile(val path: String) : MainUiEvent
  data class GitCommitChanges(
    val message: String,
    val pushAfterCommit: Boolean = false,
  ) : MainUiEvent
  data object GitPullChanges : MainUiEvent
  data class GitPushChanges(val branch: String? = null) : MainUiEvent
  data object GitFetchRemote : MainUiEvent
  data class GitCheckoutBranch(
    val branchName: String,
    val createIfMissing: Boolean = false,
  ) : MainUiEvent
  data class OpenSettings(val section: SettingsSection? = null) : MainUiEvent
  data object CloseSettings : MainUiEvent
  data class SelectSettingsSection(val section: SettingsSection?) : MainUiEvent
  data class SetThemeMode(val mode: ThemeMode) : MainUiEvent
  data class SetAccentPreset(val preset: UiAccentPreset) : MainUiEvent
  data class SetFontScale(val scale: UiFontScale) : MainUiEvent
  data class SetChatBubbleStyle(val style: ChatBubbleStyle) : MainUiEvent
  data class UpdateAccountProfile(val profile: AccountProfile) : MainUiEvent
  data object StartNewChat : MainUiEvent
  data object DisconnectActiveSandbox : MainUiEvent
  data object RefreshSandboxUsage : MainUiEvent
  data class ConnectExternalTool(
    val type: ExternalConnectorType,
    val tokenInput: String,
  ) : MainUiEvent
  data class DisconnectExternalTool(val type: ExternalConnectorType) : MainUiEvent
  data object StartVercelOAuthSignIn : MainUiEvent
  data class VercelOAuthCallback(val callbackUri: String) : MainUiEvent
  data object ClearVercelOAuthUrl : MainUiEvent
  data class SelectVercelTeam(val teamId: String?) : MainUiEvent
  data class SetSharedBackendUrl(val url: String) : MainUiEvent
  data object SyncSharedBackend : MainUiEvent
  data class TestSharedBackendConnection(val urlOverride: String = "") : MainUiEvent
  data class VerifyBackendDeepLink(val url: String = "") : MainUiEvent
  data object OpenLivePreview : MainUiEvent
  data object CloseLivePreview : MainUiEvent
  data object StartOrResumeLivePreview : MainUiEvent
  data object RefreshLivePreview : MainUiEvent
  data class NavigatePreviewRoute(val routeOrUrl: String) : MainUiEvent
  data class SwitchPreviewViewport(val mode: PreviewViewportMode) : MainUiEvent
  data object StopLivePreview : MainUiEvent
  data object ClearPreviewConsoleLogs : MainUiEvent
  data class RecordPreviewConsoleMessage(val isError: Boolean, val message: String) : MainUiEvent
  data class AskAgentToFixPreviewError(val errorSummary: String) : MainUiEvent
  data class SetRuntimeDiagnosticOpen(val open: Boolean) : MainUiEvent
  data object RefreshProotEnvironment : MainUiEvent
  data object CheckProotPackageUpdates : MainUiEvent
  data object UpdateProotPackages : MainUiEvent
  data class InstallUbuntuBase(val forceReinstall: Boolean = false) : MainUiEvent
  data class InstallDeveloperPackages(val forceReinstall: Boolean = false) : MainUiEvent
  data class StartProotProvisioning(val forceReinstall: Boolean = false) : MainUiEvent
  data object PauseProotProvisioning : MainUiEvent
  data object ResumeProotProvisioning : MainUiEvent
  data class RunProotDiagnostic(
    val command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
  ) : MainUiEvent
  data class InstallToolchainPackage(val toolName: String) : MainUiEvent
  data object ResetRuntimePreservingProjects : MainUiEvent
  data object CheckForAppUpdates : MainUiEvent
  data object DownloadAppUpdate : MainUiEvent
  data class UpdateFloatingButtonPosition(val xFraction: Float, val yFraction: Float) : MainUiEvent
  data object OpenThemesPicker : MainUiEvent
  data class PreviewTheme(val themeId: String) : MainUiEvent
  data object CommitThemeSelection : MainUiEvent
  data object CancelThemesPicker : MainUiEvent
  data class SetAgentMode(val mode: com.shellpilot.app.domain.model.AgentMode) : MainUiEvent
  data class SetAgentEffort(val effort: com.shellpilot.app.domain.model.AgentEffort) : MainUiEvent
  data class SetRoutingPreference(val preference: RoutingPreference) : MainUiEvent
  data class SetThinkingEnabled(val enabled: Boolean) : MainUiEvent
  data class RegenerateAgentReply(val messageId: String) : MainUiEvent
  data object ClearPendingExternalPreview : MainUiEvent
  data class OpenIdeFile(val relativePath: String) : MainUiEvent
  data class BrowserNavigate(val rawUrlOrQuery: String, val tabId: String? = null) : MainUiEvent
  data class BrowserReload(val tabId: String? = null) : MainUiEvent
  data class BrowserSetDesktopMode(val enabled: Boolean, val tabId: String? = null) : MainUiEvent
  data class BrowserNewTab(
    val initialUrl: String? = null,
    val switchToTab: Boolean = true,
  ) : MainUiEvent
  data class BrowserSelectTab(val tabId: String) : MainUiEvent
  data class BrowserCloseTab(val tabId: String) : MainUiEvent
  data object BrowserCloseAllTabs : MainUiEvent
  data class BrowserSetTabSwitcherOpen(val open: Boolean) : MainUiEvent
  data class BrowserUpdateNavigationMeta(
    val tabId: String,
    val currentUrl: String,
    val pageTitle: String,
    val isLoading: Boolean,
    val progress: Int,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    val navigationError: String? = null,
  ) : MainUiEvent
  data class BrowserSecurityWarning(val message: String?, val tabId: String? = null) : MainUiEvent
  data class SelectNote(val noteId: String?) : MainUiEvent
  data class CreateWorkspaceNote(
    val title: String = "Untitled Note",
    val topic: String = "General",
  ) : MainUiEvent
  data class SaveWorkspaceNote(val note: WorkspaceNote) : MainUiEvent
  data class ToggleNoteReadOnly(val noteId: String) : MainUiEvent
  data class ToggleNotePinned(val noteId: String) : MainUiEvent
  data class DeleteWorkspaceNote(val noteId: String) : MainUiEvent
  data class InstallConnector(val connectorId: String) : MainUiEvent
  data class UninstallConnector(val connectorId: String) : MainUiEvent
  data class ToggleConnectorEnabled(val connectorId: String, val enabled: Boolean) : MainUiEvent
  data class TestConnectorConnection(val connectorId: String) : MainUiEvent
  data class SetConnectorPermission(
    val connectorId: String,
    val permissionId: String,
    val granted: Boolean,
  ) : MainUiEvent
  data class SaveConnectorEnvVars(
    val connectorId: String,
    val envVars: Map<String, String>,
  ) : MainUiEvent
  data class SetConnectorWorkspaceAlwaysAllow(
    val connectorId: String,
    val allowed: Boolean,
  ) : MainUiEvent
  data class OpenConnectorDetail(val connectorId: String?) : MainUiEvent
  data class SetAddCustomConnectorOpen(val open: Boolean) : MainUiEvent
  data class InstallCustomSkill(
    val name: String,
    val description: String,
    val category: String,
    val markdownContent: String,
    val sourceUrl: String?,
  ) : MainUiEvent
  data class DiscoverCustomMcpTools(
    val transport: McpTransport,
    val url: String?,
    val command: String?,
    val args: List<String>,
    val envVars: Map<String, String>,
  ) : MainUiEvent
  data object ClearMcpDiscoveryPreview : MainUiEvent
  data class InstallCustomMcpServer(
    val name: String,
    val description: String,
    val transport: McpTransport,
    val url: String?,
    val command: String?,
    val args: List<String>,
    val envVars: Map<String, String>,
    val discoveredTools: List<ConnectorToolSchema>,
  ) : MainUiEvent
  data class InstallCustomPlugin(
    val manifestJson: String,
    val skillMarkdownOverride: String?,
  ) : MainUiEvent
  data class SubmitConnectorApproval(
    val requestId: String,
    val toolCallId: String,
    val scope: ConnectorApprovalScope,
  ) : MainUiEvent
  data class QuickSetupInstallConnector(val connectorId: String) : MainUiEvent
  data class QuickSetupSaveConnectorEnv(
    val connectorId: String,
    val envVars: Map<String, String>,
  ) : MainUiEvent
  data class UpdateJarvisConfig(val config: JarvisConfig) : MainUiEvent
  data class SendJarvisQuery(val query: String) : MainUiEvent
  data class SetJarvisChatOpen(val isOpen: Boolean) : MainUiEvent
  data object ToggleJarvisVoiceInput : MainUiEvent
  data object StopJarvisVoiceInput : MainUiEvent
  data class ReplayJarvisMessageAudio(val messageId: String) : MainUiEvent
  data class ResolveJarvisApproval(val messageId: String, val approve: Boolean) : MainUiEvent
  data class SetJarvisVoiceError(val message: String?) : MainUiEvent
  data class UpdateJarvisHudPosition(val xFraction: Float, val yFraction: Float) : MainUiEvent
  data class HandleBackgroundLaunchAction(
    val action: com.shellpilot.app.data.background.PendingAppLaunchAction,
    val triggerUpdateDownload: Boolean = false,
  ) : MainUiEvent
  data object RefreshCliProviders : MainUiEvent
  data class RefreshCliProvider(val cliId: String) : MainUiEvent
  data class InstallCliProvider(val cliId: String) : MainUiEvent
  data class RefreshCliProviderModels(val cliId: String) : MainUiEvent
  data class StartCliSignIn(val cliId: String) : MainUiEvent
  data class SendCliSignInInput(val text: String) : MainUiEvent
  data class SendCliRawSignInInput(val raw: String) : MainUiEvent
  data object SendCliSignInInterrupt : MainUiEvent
  data object CancelCliSignIn : MainUiEvent
  data object DismissCliAuthSession : MainUiEvent
  data class SignOutCliProvider(val cliId: String) : MainUiEvent
  data class TestCliProviderPrompt(val cliId: String) : MainUiEvent
  data class SaveCliProviderConfig(val config: CliProviderConfig) : MainUiEvent
  data class SetAgentMetricsDashboardOpen(val open: Boolean) : MainUiEvent
  data object RetestUnresponsiveModels : MainUiEvent
}
