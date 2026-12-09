package com.shellpilot.app.domain.model

enum class WorkspaceTab(val label: String) {
  AGENT("Agent"),
  FILES("Files"),
  TERMINAL("Terminal"),
  IDE("IDE"),
  BROWSER("Browser"),
  NOTES("Notes"),
}

enum class SettingsSection(
  val title: String,
  val subtitle: String,
) {
  ACCOUNT("Account", "Operator username, avatar & bio"),
  APPEARANCE("Appearance", "Theme mode, accent color, font size & chat style"),
  PROVIDERS("AI Providers & Keys", "Connect providers, securely manage API keys & select models"),
  SANDBOX("Sandbox", "Execution sandboxes, disconnect & usage limits"),
  ENVIRONMENT_VARIABLES("Environmental Variables", "Workspace .env & secret injection"),
  CONNECTORS("Connectors", "GitHub, GitLab & Vercel developer integrations"),
  SECURITY("Security", "Biometric lock, key vault gate & approval policy"),
  UPDATES("Updates", "Check, download & install new ShellPilot versions"),
}

enum class UiAccentPreset(val label: String) {
  MONOCHROME("Monochrome"),
  EMERALD("Emerald"),
  AZURE("Azure"),
  AMBER("Amber"),
  CORAL("Coral"),
}

enum class UiFontScale(val label: String, val multiplier: Float) {
  COMPACT("Compact", 0.92f),
  STANDARD("Default", 1.0f),
  LARGE("Large", 1.12f),
}

enum class ChatBubbleStyle(val label: String) {
  CARD("Bordered Card"),
  COMPACT("Compact"),
  BUBBLE("Chat Bubble"),
}

data class AccountProfile(
  val username: String = "Operator",
  val bio: String = "Autonomous coding & terminal workspace",
  val avatarPreset: Int = 0,
)

data class RecentChatSummary(
  val projectId: String,
  val title: String,
  val preview: String,
  val timestampLabel: String,
  val messageCount: Int,
  val updatedAtMs: Long,
)

data class WorkspaceChatSummary(
  val id: String,
  val workspaceId: String,
  val title: String,
  val preview: String,
  val messageCount: Int,
  val updatedAtMs: Long,
)

enum class ExternalConnectorType(
  val displayName: String,
  val subtitle: String,
  val keystoreAlias: String,
  val defaultBaseUrl: String,
) {
  GITLAB(
    displayName = "GitLab",
    subtitle = "GitLab Personal Access Token (api / read_repository)",
    keystoreAlias = "byok_gitlab_pat",
    defaultBaseUrl = "https://gitlab.com/api/v4",
  ),
  VERCEL(
    displayName = "Vercel",
    subtitle = "Vercel Deployment & Project Access Token",
    keystoreAlias = "byok_vercel_token",
    defaultBaseUrl = "https://api.vercel.com",
  ),
  BRAVE_SEARCH(
    displayName = "Brave Search",
    subtitle = "Search API key; search queries are sent to Brave",
    keystoreAlias = "byok_brave_search_api_key",
    defaultBaseUrl = "https://api.search.brave.com/res/v1",
  ),
}

data class ExternalConnectorState(
  val type: ExternalConnectorType,
  val isConfigured: Boolean = false,
  val maskedTokenPreview: String? = null,
  val connectedHandle: String? = null,
  val projectsSummary: String? = null,
  val isVerifying: Boolean = false,
  val statusMessage: String? = null,
  val verificationSuccess: Boolean? = null,
)

enum class ThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
}

sealed interface AgentLoopState {
  data object Idle : AgentLoopState
  data class Thinking(val step: Int, val detail: String) : AgentLoopState
  data class AwaitingApproval(
    val toolCall: AgentToolCall,
    val detail: String,
    val request: ApprovalRequest =
      ApprovalRequest(
        id = toolCall.id,
        toolCallId = toolCall.id,
        toolName = toolCall.toolName,
        riskLevel = toolCall.riskLevel,
        target = toolCall.schemaPayloadJson,
        summary = detail,
      ),
  ) : AgentLoopState
  data class ExecutingTool(
    val toolName: String,
    val target: String,
    val startedAtMs: Long = System.currentTimeMillis(),
  ) : AgentLoopState
  data class Observing(val toolName: String, val summary: String) : AgentLoopState
  data class Completed(val summary: String, val stepsExecuted: Int) : AgentLoopState
  data class Error(val message: String) : AgentLoopState
  data class Aborted(val reason: String) : AgentLoopState
}

enum class ExecutionPlanStatus {
  ACTIVE,
  COMPLETED,
  BLOCKED,
  FAILED,
  ABORTED,
}

enum class ExecutionPlanStepStatus {
  PENDING,
  RUNNING,
  WAITING_FOR_APPROVAL,
  COMPLETED,
  FAILED,
  BLOCKED,
}

data class ExecutionPlanStep(
  val toolCallId: String,
  val title: String,
  val detail: String,
  val status: ExecutionPlanStepStatus = ExecutionPlanStepStatus.PENDING,
)

data class ExecutionPlan(
  val id: String,
  val goal: String,
  val steps: List<ExecutionPlanStep>,
  val status: ExecutionPlanStatus = ExecutionPlanStatus.ACTIVE,
  val updatedAtMs: Long = System.currentTimeMillis(),
)

data class ProjectContext(
  val id: String,
  val name: String,
  val branch: String,
  val sandboxImage: String,
  val remotePath: String,
  val boundRepoFullName: String? = null,
)

enum class AgentMode(val label: String) {
  BUILD("Build"),
  PLAN("Plan"),
}

enum class AgentEffort(val label: String) {
  LOW("Low"),
  MEDIUM("Medium"),
  HIGH("High"),
  EXTRA_HIGH("Extra High"),
}

enum class AgentPermissionPolicy(val label: String) {
  ALWAYS_ASK("Always ask"),
  ALLOW_SESSION("Allow this session"),
  ALWAYS_ALLOW("Always allow"),
}

data class AgentMessage(
  val id: String,
  val isAgent: Boolean,
  val timestamp: String,
  val body: String,
  val toolCalls: List<AgentToolCall> = emptyList(),
  val toolResults: List<ToolExecutionResult> = emptyList(),
  val reasoning: String? = null,
  val totalTokens: Int? = null,
  val contextPercent: Int? = null,
  val latencyMs: Long? = null,
  val executionPlan: ExecutionPlan? = null,
  val webSources: List<WebSearchResult> = emptyList(),
)

data class FileNode(
  val path: String,
  val name: String,
  val isDirectory: Boolean,
  val depth: Int,
  val statusBadge: String? = null,
  val isExpanded: Boolean = true,
)

data class WorkspaceFilePreview(
  val path: String,
  val content: String,
  val byteCount: Int,
)

data class WebSearchResult(
  val title: String,
  val url: String,
  val description: String,
)

enum class TerminalStreamKind {
  SYSTEM,
  COMMAND,
  STDOUT,
  STDERR,
}

data class TerminalLine(
  val id: String,
  val kind: TerminalStreamKind,
  val text: String,
  val exitCode: Int? = null,
)

enum class SandboxConnectionState {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
  LOCAL_PROOT,
}

data class CommandExecutionResult(
  val command: String,
  val exitCode: Int,
  val stdout: String,
  val stderr: String,
  val durationMs: Long,
  val sandboxMode: SandboxConnectionState,
)

enum class MarketStreamMode {
  DISCONNECTED,
  REPLAY_STREAM,
  LIVE_WSS,
  PAUSED,
}

data class MarketTick(
  val symbol: String,
  val price: Double,
  val bid: Double,
  val ask: Double,
  val volume: Double,
  val sequence: Long,
  val timestampMs: Long,
) {
  val spreadBps: Double
    get() = if (price > 0.0) ((ask - bid) / price) * 10_000.0 else 0.0
}

data class MarketTelemetrySnapshot(
  val mode: MarketStreamMode = MarketStreamMode.REPLAY_STREAM,
  val latestBySymbol: Map<String, MarketTick> = emptyMap(),
  val totalIngested: Long = 0L,
  val droppedOrConflated: Long = 0L,
  val ticksPerSecond: Int = 0,
)

enum class KeyCategory {
  LLM_PROVIDER,
  GIT_PROVIDER,
  SANDBOX_AUTH,
}

enum class LlmProviderType(
  val displayName: String,
  val slotAlias: String,
  val defaultModel: String,
  val defaultBaseUrl: String,
) {
  GEMINI(
    displayName = "Google Gemini",
    slotAlias = "byok_gemini_api_key",
    defaultModel = "gemini-2.5-flash",
    defaultBaseUrl = "https://generativelanguage.googleapis.com",
  ),
  ANTHROPIC(
    displayName = "Anthropic Claude",
    slotAlias = "byok_anthropic_api_key",
    defaultModel = "claude-sonnet-4-20250514",
    defaultBaseUrl = "https://api.anthropic.com",
  ),
  OPENAI_COMPATIBLE(
    displayName = "OpenAI / Custom",
    slotAlias = "byok_openai_api_key",
    defaultModel = "gpt-4o-mini",
    defaultBaseUrl = "https://api.openai.com/v1",
  ),
}

data class LlmConfig(
  val activeProvider: LlmProviderType = LlmProviderType.GEMINI,
  val modelId: String = LlmProviderType.GEMINI.defaultModel,
  val customBaseUrl: String = "",
)

data class GitHubProfile(
  val username: String,
  val displayName: String? = null,
  val avatarUrl: String? = null,
  val scopes: List<String> = listOf("repo", "read:user"),
  val isConnected: Boolean = false,
)

sealed interface GitHubAuthState {
  data object SignedOut : GitHubAuthState
  data object Authenticating : GitHubAuthState
  data class AwaitingDeviceAuthorization(
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Long,
  ) : GitHubAuthState
  data class Connected(val profile: GitHubProfile) : GitHubAuthState
  data class Unavailable(val reason: String) : GitHubAuthState
  data class Error(val message: String) : GitHubAuthState
}

data class GitHubRepoSummary(
  val id: Long,
  val fullName: String,
  val name: String,
  val defaultBranch: String,
  val isPrivate: Boolean,
  val description: String = "",
  val htmlUrl: String = "",
)

data class GitHubBranch(
  val name: String,
  val sha: String,
  val isProtected: Boolean = false,
  val isDefault: Boolean = false,
)

data class GitHubPullRequest(
  val number: Int,
  val title: String,
  val body: String,
  val headBranch: String,
  val baseBranch: String,
  val htmlUrl: String,
  val state: String = "open",
  val authorUsername: String = "",
  val createdAt: String = "",
  val isDraft: Boolean = false,
)

data class GitWorkspaceSyncState(
  val boundRepoFullName: String? = null,
  val branch: String = "main",
  val modifiedFiles: List<String> = emptyList(),
  val addedFiles: List<String> = emptyList(),
  val isSyncing: Boolean = false,
  val lastSyncMessage: String? = null,
  val branches: List<GitHubBranch> = emptyList(),
  val pullRequests: List<GitHubPullRequest> = emptyList(),
  val isLoadingBranches: Boolean = false,
  val isLoadingPulls: Boolean = false,
)

/**
 * Metadata-only BYOK slot representation.
 * Raw secret material stays inside Android Keystore / EncryptedSharedPreferences and never enters UI state.
 */
data class ProviderKeySlot(
  val id: String,
  val providerName: String,
  val alias: String,
  val category: KeyCategory,
  val storageBackend: String,
  val isConfigured: Boolean,
  val maskedPreview: String? = null,
)

data class RecentEditorFile(
  val projectId: String,
  val path: String,
  val openedAtMs: Long,
) {
  val fileName: String
    get() = path.substringAfterLast('/')
}

enum class NoteStylePreset(val label: String) {
  STANDARD("Standard"),
  MONOSPACE("Monospace"),
  EDITORIAL("Editorial"),
  COMPACT("Compact"),
}

data class WorkspaceNote(
  val id: String,
  val projectId: String,
  val title: String,
  val topic: String = "General",
  val content: String = "",
  val isReadOnly: Boolean = false,
  val isPinned: Boolean = false,
  val stylePreset: NoteStylePreset = NoteStylePreset.STANDARD,
  val createdAtMs: Long,
  val updatedAtMs: Long,
)

data class BrowserBookmark(
  val id: String,
  val title: String,
  val url: String,
  val subtitle: String,
)

data class BrowserState(
  val currentUrl: String = DEFAULT_BROWSER_URL,
  val pendingUrlInput: String = DEFAULT_BROWSER_URL,
  val pageTitle: String = "Google AI Studio",
  val isLoading: Boolean = false,
  val progress: Int = 0,
  val canGoBack: Boolean = false,
  val canGoForward: Boolean = false,
  val isDesktopMode: Boolean = false,
  val reloadToken: Long = 0L,
  val navigationError: String? = null,
  val securityWarning: String? = null,
  val showBookmarksHome: Boolean = false,
  val bookmarks: List<BrowserBookmark> = DEFAULT_BROWSER_BOOKMARKS,
) {
  companion object {
    const val DEFAULT_BROWSER_URL = "https://aistudio.google.com"
    val DEFAULT_BROWSER_BOOKMARKS = listOf(
      BrowserBookmark(
        id = "aistudio",
        title = "Google AI Studio",
        url = "https://aistudio.google.com",
        subtitle = "Gemini & AI Studio Workspace",
      ),
      BrowserBookmark(
        id = "github",
        title = "GitHub",
        url = "https://github.com",
        subtitle = "Repositories, PRs & Sign-in",
      ),
      BrowserBookmark(
        id = "fastapi",
        title = "FastAPI",
        url = "https://fastapi.tiangolo.com",
        subtitle = "Python web API documentation",
      ),
      BrowserBookmark(
        id = "localhost_3000",
        title = "Localhost :3000",
        url = "http://localhost:3000",
        subtitle = "Local web frontend server",
      ),
      BrowserBookmark(
        id = "localhost_8000",
        title = "Localhost :8000",
        url = "http://localhost:8000",
        subtitle = "Local FastAPI / Python server",
      ),
      BrowserBookmark(
        id = "google",
        title = "Google",
        url = "https://www.google.com",
        subtitle = "Web search",
      ),
    )
  }
}
