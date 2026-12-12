package com.shellpilot.app.presentation.shell

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shellpilot.app.BuildConfig
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.auth.OpenRouterOAuthPkce
import com.shellpilot.app.data.auth.VercelOAuthPkce
import com.shellpilot.app.data.backend.ManagedAiProxyClient
import com.shellpilot.app.data.backend.ShellPilotBackendClient
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.data.browser.BrowserTabUiCallbacks
import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.data.background.isActiveExecution
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.CliProviderRegistry
import com.shellpilot.app.data.cli.ProotCliProcessExecutor
import com.shellpilot.app.data.cli.UnavailableCliProcessExecutor
import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.git.VercelDeploymentOutcome
import com.shellpilot.app.data.jarvis.JarvisEngine
import com.shellpilot.app.data.jarvis.JarvisRuntimeBridge
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.llm.ModelAutoProbeCoordinator
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferences
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.ProotClaudeBridgeTransport
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.data.update.AppUpdateClient
import com.shellpilot.app.data.web.BraveWebSearchClient
import com.shellpilot.app.data.web.KeylessWebSearchClient
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.BrowserToolPlugins
import com.shellpilot.app.domain.agent.ClaudeAgentEngine
import com.shellpilot.app.domain.agent.ClaudeProviderResolver
import com.shellpilot.app.domain.agent.ClaudeSessionStore
import com.shellpilot.app.domain.agent.ConnectorToolPlugins
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.agent.PermissionGateManager
import com.shellpilot.app.domain.agent.VercelToolPlugins
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.MarketStreamMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.domain.preview.LivePreviewManager
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.GitHubAuthPort
import com.shellpilot.app.domain.repository.GitSyncPort
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.MarketStreamSource
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
  application: Application,
  internal val keyVaultRepository: KeyVaultRepository,
  internal val sandboxTransport: SandboxTransport,
  internal val marketStreamSource: MarketStreamSource,
  internal val fileRepository: WorkspaceFileRepository,
  internal val orchestrator: AgentOrchestrator,
  internal val gitHubAuthPort: GitHubAuthPort,
  internal val gitSyncPort: GitSyncPort,
  internal val workspaceRepository: PersistentWorkspaceRepository,
  internal val userPreferencesRepository: UserPreferencesRepository,
  internal val llmClient: AgentLlmClient,
  internal val sandboxProviderClient: SandboxProviderClient = SandboxProviderClient(keyVaultRepository),
  internal val externalConnectorClient: ExternalConnectorClient = ExternalConnectorClient(keyVaultRepository),
  internal val livePreviewManager: LivePreviewManager =
    LivePreviewManager(
      fileRepository = fileRepository,
      sandboxTransport = sandboxTransport,
      sandboxProviderClient = sandboxProviderClient,
    ),
  private val appUpdateClient: AppUpdateClient = AppUpdateClient(application),
  val browserControllerService: BrowserControllerService = BrowserControllerService(application),
  internal val connectorRepository: ConnectorRepository =
    ConnectorRepository(application, keyVaultRepository),
  internal val permissionGateManager: PermissionGateManager =
    PermissionGateManager(connectorRepository),
  private val healthTracker: ProviderHealthTracker = ProviderHealthTracker(),
  internal val backendClient: ShellPilotBackendClient = ShellPilotBackendClient(),
  internal val managedAiProxyClient: ManagedAiProxyClient =
    ManagedAiProxyClient(
      backendClient = backendClient,
      keyVault = keyVaultRepository,
      healthTracker = healthTracker,
      backendUrlProvider = { BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/') },
    ),
  internal val cliProviderRegistry: CliProviderRegistry? = null,
  internal val enableStartupAutoProbe: Boolean = false,
) : AndroidViewModel(application) {

  internal val openRouterOAuthPkce = OpenRouterOAuthPkce()
  internal val vercelOAuthPkce = VercelOAuthPkce()
  internal var jarvisEngineInstance: JarvisEngine? = null

  constructor(application: Application) : this(
    application = application,
    deps = DefaultDependencies(application),
  )

  private class DefaultDependencies(application: Application) {
    val database = ShellPilotDatabase.getInstance(application)
    val workspaceDao = database.workspaceDao()
    val keyVault: KeyVaultRepository = SecureKeyVault(application)
    val prootProjectsDir = File(application.filesDir, "ubuntu-rootfs/root/projects")
    val legacyWorkspacesDir = File(application.filesDir, "workspaces")
    val fileRepository: WorkspaceFileRepository =
      LocalWorkspaceFileRepository(
        workspacesBaseDir = prootProjectsDir,
        legacyMigrationSourceDir = legacyWorkspacesDir,
      )
    val sandboxProviderClient = SandboxProviderClient(keyVault)
    val externalConnectorClient = ExternalConnectorClient(keyVault)
    val connectorRepository = ConnectorRepository(application, keyVault)
    val permissionGateManager = PermissionGateManager(connectorRepository)
    val sandboxTerminalClient =
      SandboxTerminalClient(
        fileRepository = fileRepository,
        sandboxProviderClient = sandboxProviderClient,
        context = application,
      )
    val gitClient =
      GitHubRepositoryClient(
        keyVault = keyVault,
        fileRepository = fileRepository,
        workspaceDao = workspaceDao,
        prootProcessRunnerProvider = { sandboxTerminalClient.prootProcessRunnerOrNull() },
      )
    val gitAuthManager = GitHubAuthManager(keyVault, gitClient)
    val sandboxTransport: SandboxTransport = sandboxTerminalClient
    val marketStreamSource: MarketStreamSource = MarketStreamEngine()
    val browserControllerService = BrowserControllerService(application)
    val healthTracker = ProviderHealthTracker()
    val backendClient = ShellPilotBackendClient()
    val backendUrlRef = AtomicReference<(() -> String)?>(null)
    val managedAiProxyClient =
      ManagedAiProxyClient(
        backendClient = backendClient,
        keyVault = keyVault,
        healthTracker = healthTracker,
        backendUrlProvider = {
          backendUrlRef.get()?.invoke() ?: BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/')
        },
      )
    val vercelConnectorStateRef = AtomicReference<(() -> ExternalConnectorState?)?>(null)
    val vercelDeployOutcomeRef = AtomicReference<((VercelDeploymentOutcome) -> Unit)?>(null)
    val agentToolRegistry =
      AgentToolRegistry(
        plugins =
          BrowserToolPlugins.createAll(browserControllerService) +
            ConnectorToolPlugins.createAll(connectorRepository) +
            VercelToolPlugins.createAll(
              externalConnectorClient = externalConnectorClient,
              fileRepository = fileRepository,
              connectorStateProvider = { vercelConnectorStateRef.get()?.invoke() },
              onDeployCompleted = { outcome -> vercelDeployOutcomeRef.get()?.invoke(outcome) },
            ),
        connectorRepository = connectorRepository,
      )
    val userPreferencesRepository = UserPreferencesRepository.create(application)
    val cliExecutor: CliProcessExecutor =
      (sandboxTransport as? SandboxTerminalClient)?.prootProcessRunnerOrNull()?.let { runner ->
        ProotCliProcessExecutor(runner)
      } ?: UnavailableCliProcessExecutor("Ubuntu PRoot runtime is unavailable.")
    val cliProviderRegistry =
      CliProviderRegistry(
        executor = cliExecutor,
        keyVault = keyVault,
        onPersistConfigs = { json -> userPreferencesRepository.setCliProviderConfigsJson(json) },
      )
    val llmClient: AgentLlmClient =
      LiveAgentLlmClient(
        keyVault = keyVault,
        fileRepository = fileRepository,
        toolRegistry = agentToolRegistry,
        healthTracker = healthTracker,
        sandboxTransport = sandboxTransport,
        connectorRepository = connectorRepository,
        managedAiProxyClient = managedAiProxyClient,
        cliProviderRegistry = cliProviderRegistry,
      )
    val keylessWebSearchClient = KeylessWebSearchClient()
    val workspaceRepository = PersistentWorkspaceRepository(workspaceDao, fileRepository)
    val livePreviewManager =
      LivePreviewManager(
        fileRepository = fileRepository,
        sandboxTransport = sandboxTransport,
        sandboxProviderClient = sandboxProviderClient,
      )
    private val orchestratorRef = AtomicReference<AgentOrchestrator?>(null)
    val activeChatIdRef = AtomicReference<(() -> String?)?>(null)
    val fileToolExecutor =
      FileToolExecutor(
        fileRepository = fileRepository,
        sandboxTransport = sandboxTransport,
        marketStreamSource = marketStreamSource,
        gitSyncPort = gitClient,
        webSearchPort = BraveWebSearchClient(keyVault),
        toolRegistry = agentToolRegistry,
        onBeforeFileMutate = { projectId, relPath ->
          orchestratorRef.get()?.capturePreEditCheckpoint(projectId, relPath)
        },
        onAfterFileMutated = { projectId, relPath ->
          val proj =
            workspaceRepository.getAvailableProjects().firstOrNull { it.id == projectId }
              ?: ProjectContext(
                id = projectId,
                name = projectId,
                branch = "main",
                sandboxImage = "ubuntu:24.04",
                remotePath = "/root/projects/$projectId",
              )
          livePreviewManager.awaitPostEditDiagnostics(proj, listOf(relPath))
        },
      )
    val claudeBridgeTransport =
      ProotClaudeBridgeTransport(
        context = application,
        sandboxTerminalClient = sandboxTerminalClient,
      )
    val claudeProviderResolver = ClaudeProviderResolver(keyVault = keyVault)
    val claudeSessionStore =
      object : ClaudeSessionStore {
        override suspend fun getSessionId(chatId: String): String? =
          userPreferencesRepository.getClaudeSessionId(chatId)

        override suspend fun saveSessionId(chatId: String, sessionId: String) {
          userPreferencesRepository.setClaudeSessionId(chatId, sessionId)
        }

        override suspend fun clearSessionId(chatId: String) {
          userPreferencesRepository.clearClaudeSessionId(chatId)
        }
      }
    val claudeAgentEngine =
      ClaudeAgentEngine(
        bridgeTransport = claudeBridgeTransport,
        providerResolver = claudeProviderResolver,
        fileRepository = fileRepository,
        toolExecutor = fileToolExecutor,
        toolRegistry = agentToolRegistry,
        webSearchPort = keylessWebSearchClient,
        browserPort = browserControllerService,
        sessionStore = claudeSessionStore,
      )
    val orchestrator =
      AgentOrchestrator(
        fileRepository = fileRepository,
        toolExecutor = fileToolExecutor,
        initialMessages = workspaceRepository.getInitialMessages(),
        llmClient = llmClient,
        webSearchPort = keylessWebSearchClient,
        sandboxTransport = sandboxTransport,
        onWorkspaceFilesMutated = { project, paths ->
          livePreviewManager.onWorkspaceFilesChangedAsync(project, paths)
        },
        browserPort = browserControllerService,
        permissionGateManager = permissionGateManager,
        connectorRepository = connectorRepository,
        claudeAgentEngine = claudeAgentEngine,
        activeChatIdProvider = { activeChatIdRef.get()?.invoke() },
      ).also { orchestratorRef.set(it) }
  }

  private constructor(application: Application, deps: DefaultDependencies) : this(
    application = application,
    keyVaultRepository = deps.keyVault,
    sandboxTransport = deps.sandboxTransport,
    marketStreamSource = deps.marketStreamSource,
    fileRepository = deps.fileRepository,
    orchestrator = deps.orchestrator,
    gitHubAuthPort = deps.gitAuthManager,
    gitSyncPort = deps.gitClient,
    workspaceRepository = deps.workspaceRepository,
    userPreferencesRepository = deps.userPreferencesRepository,
    llmClient = deps.llmClient,
    sandboxProviderClient = deps.sandboxProviderClient,
    externalConnectorClient = deps.externalConnectorClient,
    livePreviewManager = deps.livePreviewManager,
    browserControllerService = deps.browserControllerService,
    connectorRepository = deps.connectorRepository,
    permissionGateManager = deps.permissionGateManager,
    healthTracker = deps.healthTracker,
    backendClient = deps.backendClient,
    managedAiProxyClient = deps.managedAiProxyClient,
    cliProviderRegistry = deps.cliProviderRegistry,
    enableStartupAutoProbe = true,
  ) {
    deps.backendUrlRef.set { effectiveBackendUrl() }
    deps.activeChatIdRef.set { activeChatIdFlow.value }
    deps.vercelConnectorStateRef.set {
      _uiState.value.externalConnectors.firstOrNull { it.type == ExternalConnectorType.VERCEL }
    }
    deps.vercelDeployOutcomeRef.set { outcome ->
      updateConnectorState(ExternalConnectorType.VERCEL) { existing ->
        existing.copy(
          lastDeployUrl = outcome.url,
          statusMessage = "Deployed ${outcome.projectName} (${outcome.readyState}): ${outcome.url}",
          verificationSuccess = true,
        )
      }
      _uiState.update {
        it.copy(
          pendingExternalPreviewUrl = outcome.url,
          activeNotification =
            nextNotification(
              "Vercel deploy ready: ${outcome.url}",
              NotificationTone.SUCCESS,
            ),
        )
      }
    }
  }

  private val initialProjects = workspaceRepository.getAvailableProjects()
  internal val activeProjectIdFlow = MutableStateFlow(initialProjects.first().id)
  internal val activeChatIdFlow = MutableStateFlow<String?>(null)

  @Volatile internal var loadedMessagesChatId: String? = null
  @Volatile private var hasUserModifiedTheme: Boolean = false
  @Volatile private var hasUserModifiedAppearance: Boolean = false
  @Volatile internal var hasUserModifiedRoutingPreference: Boolean = false
  @Volatile private var hasUserModifiedAccount: Boolean = false
  @Volatile private var hasUserModifiedTelemetry: Boolean = false
  @Volatile private var hasUserModifiedAlwaysAllow: Boolean = false
  @Volatile internal var hasUserSelectedProject: Boolean = false
  @Volatile private var hasUserMovedFloatingSwitcher: Boolean = false
  @Volatile internal var hasUserModifiedJarvis: Boolean = false
  internal val startupReady = CompletableDeferred<Unit>()
  internal val persistMessagesMutex = Mutex()
  internal var persistedMessagesChatId: String? = null
  internal var persistedMessagesSnapshot: List<AgentMessage> = emptyList()
  internal var batchModelTestJob: Job? = null
  internal var autoProbeJob: Job? = null
  internal var activeSelectionJob: Job? = null
  internal var gitStatusRefreshJob: Job? = null
  internal val noteSaveJobs = mutableMapOf<String, Job>()
  internal val pendingNoteUpdates = ConcurrentHashMap<String, WorkspaceNote>()
  @Volatile private var lastObservedFileTreeSignature: String? = null
  internal val autoProbeCoordinator =
    ModelAutoProbeCoordinator(keyVault = keyVaultRepository, llmClient = llmClient)
  private val notificationCounter = AtomicLong(0L)

  internal fun nextNotification(
    message: String?,
    tone: NotificationTone = NotificationTone.INFO,
  ): FloatingNotification? =
    message?.trim()?.takeIf { it.isNotEmpty() }?.let { clean ->
      FloatingNotification(
        id = notificationCounter.incrementAndGet(),
        message = clean,
        tone = tone,
      )
    }

  internal val _uiState =
    MutableStateFlow(
      MainUiState(
        activeProject = initialProjects.first(),
        projects = initialProjects,
        messages = workspaceRepository.getInitialMessages(),
        appUpdateState =
          AppUpdateState(
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
          ),
      )
    )
  val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

  private val backgroundExceptionHandler =
    CoroutineExceptionHandler { _, throwable ->
      Log.e("MainViewModel", "Unhandled background coroutine error", throwable)
      val errMsg = (throwable.message?.takeIf { it.isNotBlank() } ?: "Operation failed unexpectedly.").take(240)
      _uiState.update { state ->
        state.copy(
          isRefreshingCliProviders = false,
          activeNotification = nextNotification(errMsg, NotificationTone.ERROR),
        )
      }
    }

  internal fun viewModelScopeLaunch(
    context: CoroutineContext = EmptyCoroutineContext,
    block: suspend CoroutineScope.() -> Unit,
  ): Job {
    val safeContext =
      if (context[CoroutineExceptionHandler] != null) context
      else backgroundExceptionHandler + context
    return viewModelScope.launch(context = safeContext, block = block)
  }

  internal fun <T> Flow<T>.launchInScope(vm: MainViewModel): Job =
    this.launchIn(vm.viewModelScope)

  init {
    browserControllerService.ensureWebContentsDebuggingEnabled()
    browserControllerService.setUiCallbacks(
      object : BrowserTabUiCallbacks {
        override fun onNavigationMetaChanged(
          tabId: String,
          currentUrl: String,
          pageTitle: String,
          isLoading: Boolean,
          progress: Int,
          canGoBack: Boolean,
          canGoForward: Boolean,
          navigationError: String?,
        ) {
          onEvent(
            MainUiEvent.BrowserUpdateNavigationMeta(
              tabId = tabId,
              currentUrl = currentUrl,
              pageTitle = pageTitle,
              isLoading = isLoading,
              progress = progress,
              canGoBack = canGoBack,
              canGoForward = canGoForward,
              navigationError = navigationError,
            )
          )
        }

        override fun onSecurityWarning(tabId: String, message: String?) {
          onEvent(MainUiEvent.BrowserSecurityWarning(message = message, tabId = tabId))
        }

        override fun onOpenUrlInNewTab(url: String) {
          onEvent(MainUiEvent.BrowserNewTab(initialUrl = url, switchToTab = true))
        }
      }
    )
    browserControllerService.setAgentNavigationListener { tabId, url, title ->
      val isBlankTab = url.isBlank() || url == BrowserState.NEW_TAB_URL
      updateBrowserTab(tabId) { tab ->
        tab.copy(
          currentUrl = url.ifBlank { BrowserState.NEW_TAB_URL },
          pendingUrlInput = if (isBlankTab) "" else url,
          title = title.ifBlank { if (isBlankTab) "New Tab" else url },
          isNewTabPage = isBlankTab,
          navigationError = null,
          securityWarning = null,
        )
      }
    }
    checkForAppUpdates(automatic = true)
    viewModelScopeLaunch {
      try {
        val prefs =
          try {
            userPreferencesRepository.preferencesFlow.first()
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            Log.e("MainViewModel", "Could not read saved preferences; using defaults.", error)
            _uiState.update { it.copy(isThemeLoaded = true) }
            UserPreferences()
          }
        _uiState.update { current ->
          current.copy(
            themeMode = if (hasUserModifiedTheme) current.themeMode else prefs.themeMode,
            themeId = if (hasUserModifiedTheme) current.themeId else prefs.themeId,
            accentPreset =
              if (hasUserModifiedAppearance) current.accentPreset else prefs.accentPreset,
            fontScale = if (hasUserModifiedAppearance) current.fontScale else prefs.fontScale,
            chatBubbleStyle =
              if (hasUserModifiedAppearance) current.chatBubbleStyle else prefs.chatBubbleStyle,
            routingPreference =
              if (hasUserModifiedRoutingPreference) current.routingPreference else prefs.routingPreference,
            jarvisConfig =
              if (hasUserModifiedJarvis) current.jarvisConfig else prefs.jarvisConfig,
            isThemeLoaded = true,
          )
        }
        val seededProjects =
          try {
            workspaceRepository.ensureSeeded().ifEmpty { workspaceRepository.getAvailableProjects() }
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            Log.e("MainViewModel", "Failed to seed workspaces; using fallback projects.", error)
            workspaceRepository.getAvailableProjects()
          }
        val targetProject =
          seededProjects.firstOrNull { it.id == prefs.activeProjectId } ?: seededProjects.first()

        if (!hasUserSelectedProject) {
          sandboxTransport.setActiveProject(targetProject.id)
          fileRepository.ensureProjectInitialized(targetProject.id)
          val chats =
            try {
              workspaceRepository.loadWorkspaceChats(targetProject.id, targetProject.name)
            } catch (error: CancellationException) {
              throw error
            } catch (error: Exception) {
              Log.e("MainViewModel", "Failed to load chats on startup.", error)
              emptyList()
            }
          val activeChat =
            chats.firstOrNull { it.id == prefs.activeChatId } ?: chats.firstOrNull()
          val savedMessages =
            if (activeChat != null) {
              try {
                workspaceRepository.loadMessagesForChat(
                  workspaceId = targetProject.id,
                  chatId = activeChat.id,
                  workspaceName = targetProject.name,
                )
              } catch (error: CancellationException) {
                throw error
              } catch (error: Exception) {
                Log.e("MainViewModel", "Failed to load saved messages on startup.", error)
                workspaceRepository.getInitialMessages()
              }
            } else {
              workspaceRepository.getInitialMessages()
            }

          loadedMessagesChatId = null
          if (activeChat != null) {
            persistedMessagesChatId = activeChat.id
            persistedMessagesSnapshot = savedMessages
            activeChatIdFlow.value = activeChat.id
            runCatching { userPreferencesRepository.setActiveChatId(activeChat.id) }
          }
          activeProjectIdFlow.value = targetProject.id
          orchestrator.replaceMessages(savedMessages)
          loadedMessagesChatId = activeChat?.id

          _uiState.update { current ->
            current.copy(
              themeMode = if (hasUserModifiedTheme) current.themeMode else prefs.themeMode,
              themeId = if (hasUserModifiedTheme) current.themeId else prefs.themeId,
              accentPreset =
                if (hasUserModifiedAppearance) current.accentPreset else prefs.accentPreset,
              fontScale = if (hasUserModifiedAppearance) current.fontScale else prefs.fontScale,
              chatBubbleStyle =
                if (hasUserModifiedAppearance) current.chatBubbleStyle else prefs.chatBubbleStyle,
              routingPreference =
                if (hasUserModifiedRoutingPreference) current.routingPreference else prefs.routingPreference,
              accountProfile =
                if (hasUserModifiedAccount) current.accountProfile else prefs.accountProfile,
              sandboxEndpointUrl =
                current.sandboxEndpointUrl.ifBlank { prefs.sandboxWssUrl },
              isMarketTelemetryEnabled =
                if (hasUserModifiedTelemetry) current.isMarketTelemetryEnabled
                else prefs.isMarketTelemetryEnabled,
              floatingSwitcherXFraction =
                if (hasUserMovedFloatingSwitcher) current.floatingSwitcherXFraction
                else prefs.floatingSwitcherXFraction,
              floatingSwitcherYFraction =
                if (hasUserMovedFloatingSwitcher) current.floatingSwitcherYFraction
                else prefs.floatingSwitcherYFraction,
              jarvisConfig =
                if (hasUserModifiedJarvis) current.jarvisConfig else prefs.jarvisConfig,
              projects = seededProjects,
              activeProject = targetProject,
              chats = chats,
              activeChatId = activeChat?.id ?: current.activeChatId,
            )
          }
          refreshGitStatusInternal(targetProject.id)
          refreshRecentChatsInternal(seededProjects)
        } else {
          _uiState.update { current ->
            current.copy(
              themeMode = if (hasUserModifiedTheme) current.themeMode else prefs.themeMode,
              themeId = if (hasUserModifiedTheme) current.themeId else prefs.themeId,
              accentPreset =
                if (hasUserModifiedAppearance) current.accentPreset else prefs.accentPreset,
              fontScale = if (hasUserModifiedAppearance) current.fontScale else prefs.fontScale,
              chatBubbleStyle =
                if (hasUserModifiedAppearance) current.chatBubbleStyle else prefs.chatBubbleStyle,
              routingPreference =
                if (hasUserModifiedRoutingPreference) current.routingPreference else prefs.routingPreference,
              accountProfile =
                if (hasUserModifiedAccount) current.accountProfile else prefs.accountProfile,
              sandboxEndpointUrl =
                current.sandboxEndpointUrl.ifBlank { prefs.sandboxWssUrl },
              isMarketTelemetryEnabled =
                if (hasUserModifiedTelemetry) current.isMarketTelemetryEnabled
                else prefs.isMarketTelemetryEnabled,
              floatingSwitcherXFraction =
                if (hasUserMovedFloatingSwitcher) current.floatingSwitcherXFraction
                else prefs.floatingSwitcherXFraction,
              floatingSwitcherYFraction =
                if (hasUserMovedFloatingSwitcher) current.floatingSwitcherYFraction
                else prefs.floatingSwitcherYFraction,
              jarvisConfig =
                if (hasUserModifiedJarvis) current.jarvisConfig else prefs.jarvisConfig,
            )
          }
          refreshRecentChatsInternal(_uiState.value.projects)
        }

        if (!hasUserModifiedAlwaysAllow) {
          orchestrator.setAlwaysAllowGlobal(prefs.alwaysAllowAgentChanges)
        }

        if (_uiState.value.isMarketTelemetryEnabled) {
          marketStreamSource.startReplayStream()
        } else {
          marketStreamSource.pauseStream()
        }
        val effectiveJarvisConfig = _uiState.value.jarvisConfig
        AgentBackgroundBridge.updateJarvisConfig(effectiveJarvisConfig, getApplication())
        if (effectiveJarvisConfig.isEnabled && effectiveJarvisConfig.wakeWordEnabled && effectiveJarvisConfig.backgroundListeningEnabled) {
          syncJarvisBackgroundService(effectiveJarvisConfig)
        }
        _uiState.update { it.copy(sharedBackendUrl = prefs.sharedBackendUrl) }
        val configuredBackend = effectiveBackendUrl(prefs.sharedBackendUrl)
        if (configuredBackend.isNotBlank()) {
          viewModelScopeLaunch {
            syncSharedBackendInternal(configuredBackend, silent = true)
          }
        }
        if (prefs.cliProviderConfigsJson.isNotBlank()) {
          cliProviderRegistry?.loadSerializedConfigs(prefs.cliProviderConfigsJson)
        }
        refreshSandboxUsageInternal(fetchRemote = false)
      } finally {
        startupReady.complete(Unit)
        if (enableStartupAutoProbe) {
          triggerAutoModelProbeSweep(notify = false)
          if (cliProviderRegistry != null) {
            viewModelScopeLaunch { refreshCliProvidersInternal() }
          }
        }
      }
    }

    workspaceRepository
      .observeProjects()
      .onEach { persistedProjects ->
        if (persistedProjects.isEmpty()) return@onEach
        _uiState.update { state ->
          val updatedActive =
            persistedProjects.firstOrNull { it.id == state.activeProject.id }
              ?: persistedProjects.first()
          state.copy(
            projects = persistedProjects,
            activeProject = updatedActive,
          )
        }
        refreshRecentChatsInternal(persistedProjects)
      }
      .launchIn(viewModelScope)

    activeProjectIdFlow
      .flatMapLatest { projectId ->
        fileRepository.observeFileTree(projectId).map { nodes -> projectId to nodes }
      }
      .onEach { (projId, nodes) ->
        _uiState.update { state ->
          if (state.activeProject.id != projId) return@update state
          val currentExpanded = state.expandedDirectories
          val autoExpanded =
            if (currentExpanded.isEmpty()) {
              nodes.filter { it.isDirectory && it.isExpanded }.map { it.path }.toSet()
            } else {
              currentExpanded
            }
          state.copy(
            fileNodes = nodes,
            expandedDirectories = autoExpanded,
          )
        }
        if (_uiState.value.activeProject.id == projId) {
          val signature = "$projId:${nodes.size}:${nodes.hashCode()}"
          if (lastObservedFileTreeSignature != signature) {
            lastObservedFileTreeSignature = signature
            gitStatusRefreshJob?.cancel()
            gitStatusRefreshJob =
              viewModelScopeLaunch {
                delay(450L)
                refreshGitStatusInternal(projId)
              }
          }
        }
      }
      .launchIn(viewModelScope)

    activeProjectIdFlow
      .flatMapLatest { projectId -> workspaceRepository.observeRecentEditorFiles(projectId) }
      .onEach { recent ->
        _uiState.update { state -> state.copy(recentIdeFiles = recent.take(5)) }
      }
      .launchIn(viewModelScope)

    workspaceRepository
      .observeNotes()
      .onEach { persistedNotes ->
        val effectiveNotes =
          if (pendingNoteUpdates.isEmpty()) {
            persistedNotes
          } else {
            val persistedIds = persistedNotes.mapTo(HashSet()) { it.id }
            val merged =
              persistedNotes.map { note -> pendingNoteUpdates[note.id] ?: note } +
                pendingNoteUpdates.values.filter { it.id !in persistedIds }
            merged.sortedWith(
              compareByDescending<WorkspaceNote> { it.isPinned }.thenByDescending { it.updatedAtMs }
            )
          }
        _uiState.update { state ->
          val currentSelected = state.selectedNoteId
          val keepSelection =
            if (currentSelected != null && effectiveNotes.any { it.id == currentSelected }) {
              currentSelected
            } else {
              null
            }
          state.copy(notes = effectiveNotes, selectedNoteId = keepSelection)
        }
      }
      .launchIn(viewModelScope)

    orchestrator.loopState
      .onEach { loopState ->
        _uiState.update { state ->
          val autoOpenSheet =
            if (loopState is AgentLoopState.AwaitingApproval) loopState.toolCall
            else state.selectedToolForApproval
          state.copy(
            loopState = loopState,
            selectedToolForApproval = autoOpenSheet,
          )
        }
        AgentBackgroundBridge.updateLoopState(loopState, getApplication())
        if (loopState is AgentLoopState.Completed ||
          (loopState is AgentLoopState.Observing && loopState.toolName == "git_sync")
        ) {
          refreshGitStatusInternal(activeProjectIdFlow.value)
        }
        if (loopState is AgentLoopState.Observing &&
          (loopState.toolName == "write_file" ||
            loopState.toolName == "patch_file" ||
            loopState.toolName == "delete_file" ||
            loopState.toolName == "create_dir")
        ) {
          val activeProj = _uiState.value.activeProject
          livePreviewManager.onWorkspaceFilesChangedAsync(activeProj, listOf(loopState.toolName))
        }
      }
      .launchIn(viewModelScope)

    orchestrator.latestCheckpoint
      .onEach { checkpoint ->
        val activeProjId = _uiState.value.activeProject.id
        val scopedCheckpoint =
          checkpoint?.takeIf { it.projectId == activeProjId }
        _uiState.update { it.copy(latestCheckpoint = scopedCheckpoint) }
      }
      .launchIn(viewModelScope)

    livePreviewManager.previewState
      .onEach { preview ->
        _uiState.update { state ->
          state.copy(
            livePreviewState = preview,
            isPreviewViewerOpen = false,
          )
        }
      }
      .launchIn(viewModelScope)

    orchestrator.messages
      .onEach { msgs ->
        _uiState.update { it.copy(messages = msgs) }
        val targetChatId = loadedMessagesChatId
        if (targetChatId != null && targetChatId == activeChatIdFlow.value) {
          persistMessagesSnapshot(targetChatId, msgs)
        }
      }
      .launchIn(viewModelScope)

    orchestrator.autoAllowSession
      .onEach { enabled ->
        _uiState.update { it.copy(isSessionAutoAllowEnabled = enabled) }
      }
      .launchIn(viewModelScope)

    orchestrator.alwaysAllowGlobal
      .onEach { enabled ->
        _uiState.update { it.copy(isAlwaysAllowEnabled = enabled) }
      }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeKeySlots()
      .onEach { slots ->
        _uiState.update { state ->
          val updatedConnectors =
            state.externalConnectors.map { connector ->
              val matchingSlot = slots.firstOrNull { it.alias == connector.type.keystoreAlias }
              if (matchingSlot != null) {
                connector.copy(
                  isConfigured = matchingSlot.isConfigured,
                  maskedTokenPreview = matchingSlot.maskedPreview,
                )
              } else {
                connector
              }
            }
          state.copy(
            keySlots = slots,
            externalConnectors = updatedConnectors,
          )
        }
      }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeLlmConfig()
      .onEach { config -> _uiState.update { it.copy(llmConfig = config) } }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeBiometricLockEnabled()
      .onEach { enabled -> _uiState.update { it.copy(isBiometricLockEnabled = enabled) } }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeIsVaultUnlocked()
      .onEach { unlocked -> _uiState.update { it.copy(isVaultUnlocked = unlocked) } }
      .drop(1)
      .onEach { connectorRepository.hydrateInitialState() }
      .launchIn(viewModelScope)

    connectorRepository.connectors
      .onEach { items -> _uiState.update { it.copy(connectors = items) } }
      .launchIn(viewModelScope)

    combine(activeProjectIdFlow, connectorRepository.workspaceAlwaysAllow) { projectId, trustMap ->
      trustMap[projectId].orEmpty()
    }.onEach { trustedIds ->
      _uiState.update { it.copy(workspaceAlwaysAllowConnectors = trustedIds) }
    }.launchIn(viewModelScope)

    viewModelScopeLaunch { connectorRepository.hydrateInitialState() }

    keyVaultRepository
      .observeProviderConfigs()
      .onEach { configs ->
        _uiState.update { it.copy(providerConfigs = configs) }
        jarvisEngineInstance?.updateProviderConfigs(configs)
      }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeChatModelSelection()
      .onEach { selection -> _uiState.update { it.copy(chatModelSelection = selection) } }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeSandboxProviders()
      .onEach { providers ->
        _uiState.update { it.copy(sandboxProviders = providers) }
        val active =
          providers.firstOrNull { it.providerId == _uiState.value.activeSandboxProviderId }
        sandboxTransport.setActiveSandboxProvider(active)
        livePreviewManager.setActiveSandboxProvider(active)
      }
      .launchIn(viewModelScope)

    keyVaultRepository
      .observeActiveSandboxProviderId()
      .onEach { activeId ->
        _uiState.update { it.copy(activeSandboxProviderId = activeId) }
        val active = _uiState.value.sandboxProviders.firstOrNull { it.providerId == activeId }
        sandboxTransport.setActiveSandboxProvider(active)
        livePreviewManager.setActiveSandboxProvider(active)
        viewModelScopeLaunch { refreshSandboxUsageInternal(fetchRemote = false) }
      }
      .launchIn(viewModelScope)

    gitHubAuthPort.authState
      .onEach { authState ->
        _uiState.update { it.copy(gitHubAuthState = authState) }
        if (authState is GitHubAuthState.Connected && _uiState.value.gitHubRepos.isEmpty()) {
          refreshGitHubReposInternal()
        }
      }
      .drop(1)
      .onEach {
        viewModelScopeLaunch { connectorRepository.hydrateInitialState() }
      }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeConnectionState()
      .onEach { connState -> _uiState.update { it.copy(sandboxConnectionState = connState) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeTerminalStream()
      .onEach { lines -> _uiState.update { it.copy(terminalLines = lines) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeLastExitCode()
      .onEach { code -> _uiState.update { it.copy(lastExitCode = code) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeCommandHistory()
      .onEach { hist -> _uiState.update { it.copy(commandHistory = hist) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeIsCommandRunning()
      .onEach { running ->
        _uiState.update { it.copy(isTerminalCommandRunning = running) }
        if (!running) {
          viewModelScopeLaunch { refreshSandboxUsageInternal(fetchRemote = false) }
        }
      }
      .launchIn(viewModelScope)

    sandboxTransport
      .observePtyActive()
      .onEach { active -> _uiState.update { it.copy(isPtyActive = active) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeProotEnvironment()
      .onEach { env -> _uiState.update { it.copy(prootEnvironment = env) } }
      .launchIn(viewModelScope)

    sandboxTransport
      .observeProotSetupProgress()
      .onEach { progress -> _uiState.update { it.copy(prootSetupProgress = progress) } }
      .launchIn(viewModelScope)

    marketStreamSource.telemetry
      .onEach { snapshot -> _uiState.update { it.copy(marketTelemetry = snapshot) } }
      .launchIn(viewModelScope)

    healthTracker.usageSnapshots
      .onEach { snapshots -> _uiState.update { it.copy(providerUsageSnapshots = snapshots) } }
      .launchIn(viewModelScope)

    healthTracker.modelHealthSnapshots
      .onEach { snapshots -> _uiState.update { it.copy(modelHealthSnapshots = snapshots) } }
      .launchIn(viewModelScope)

    managedAiProxyClient.state
      .onEach { backendState ->
        _uiState.update { state ->
          state.copy(
            backendCapabilities = backendState.capabilities,
            isSyncingBackend = backendState.isSyncing,
            backendSyncStatus = backendState.lastSyncStatus ?: state.backendSyncStatus,
          )
        }
      }
      .launchIn(viewModelScope)

    cliProviderRegistry?.let { registry ->
      registry.runtimeStates
        .onEach { states -> _uiState.update { it.copy(cliProviderStates = states) } }
        .launchIn(viewModelScope)
      registry.authSession
        .onEach { session -> _uiState.update { it.copy(cliAuthSession = session) } }
        .launchIn(viewModelScope)
    }

    attachBackgroundBridgeSession()
  }

  fun onEvent(event: MainUiEvent) {
    if (handleProviderAndKeyEvent(event)) return
    if (handleWorkspaceAndGitEvent(event)) return
    if (handleSandboxAndRuntimeEvent(event)) return
    if (handleConnectorsBrowserJarvisEvent(event)) return

    when (event) {
      is MainUiEvent.ToggleTheme -> {
        hasUserModifiedTheme = true
        val nextMode = if (event.currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK
        val nextThemeId =
          if (event.currentlyDark) {
            com.shellpilot.app.ui.theme.DEFAULT_LIGHT_THEME_ID
          } else {
            com.shellpilot.app.ui.theme.DEFAULT_THEME_ID
          }
        _uiState.update { it.copy(themeMode = nextMode, themeId = nextThemeId) }
        viewModelScopeLaunch {
          userPreferencesRepository.setThemeMode(nextMode)
          userPreferencesRepository.setThemeId(nextThemeId)
        }
      }

      is MainUiEvent.SelectTab -> {
        _uiState.update { it.copy(activeTab = event.tab) }
        val projId = _uiState.value.activeProject.id
        if (event.tab == WorkspaceTab.FILES) {
          viewModelScopeLaunch { fileRepository.refreshFileTree(projId) }
        } else if (event.tab == WorkspaceTab.IDE) {
          viewModelScopeLaunch { openMostRecentIdeFileIfNeeded() }
        } else if (event.tab == WorkspaceTab.GIT) {
          viewModelScopeLaunch { refreshGitStatusInternal(projId) }
        }
      }

      is MainUiEvent.SetProjectSwitcherOpen -> {
        _uiState.update { it.copy(isProjectSwitcherOpen = event.open) }
      }

      is MainUiEvent.SetAgentMetricsDashboardOpen -> {
        _uiState.update { it.copy(isAgentMetricsDashboardOpen = event.open) }
      }

      is MainUiEvent.SubmitAgentPrompt -> {
        val currentProj = _uiState.value.activeProject
        if (currentProj.name.startsWith("Untitled", ignoreCase = true)) {
          val derivedName = deriveProjectNameFromPrompt(event.prompt)
          viewModelScopeLaunch {
            workspaceRepository.renameProject(currentProj.id, derivedName)
          }
        }
        val pendingSelection = activeSelectionJob
        if (startupReady.isCompleted && (pendingSelection == null || !pendingSelection.isActive)) {
          val state = _uiState.value
          orchestrator.startTask(
            project = state.activeProject,
            userPrompt = event.prompt,
            mode = state.agentMode,
            effort = state.agentEffort,
            thinkingEnabled = state.isThinkingEnabled,
            routingPreference = state.routingPreference,
            webSearchEnabled = event.webSearchEnabled,
          )
        } else {
          val promptText = event.prompt
          val webSearchEnabled = event.webSearchEnabled
          viewModelScopeLaunch {
            startupReady.await()
            pendingSelection?.join()
            val state = _uiState.value
            orchestrator.startTask(
              project = state.activeProject,
              userPrompt = promptText,
              mode = state.agentMode,
              effort = state.agentEffort,
              thinkingEnabled = state.isThinkingEnabled,
              routingPreference = state.routingPreference,
              webSearchEnabled = webSearchEnabled,
            )
          }
        }
      }

      is MainUiEvent.AbortAgent -> {
        cliProviderRegistry?.cancelActiveExecutions()
        orchestrator.abort()
        _uiState.update { it.copy(selectedToolForApproval = null) }
      }

      is MainUiEvent.RollbackAgentCheckpoint -> {
        viewModelScopeLaunch {
          orchestrator.rollbackLatestCheckpoint()
          val activeProj = _uiState.value.activeProject
          fileRepository.refreshFileTree(activeProj.id)
          refreshGitStatusInternal(activeProj.id)
          livePreviewManager.onWorkspaceFilesChangedAsync(activeProj, listOf("rollback"))
        }
      }

      is MainUiEvent.OpenToolApproval -> {
        _uiState.update { it.copy(selectedToolForApproval = event.toolCall) }
      }

      is MainUiEvent.SubmitHitlDecision -> {
        _uiState.update { it.copy(selectedToolForApproval = null) }
        when (event.decision) {
          is HitlDecision.AlwaysAllow -> {
            hasUserModifiedAlwaysAllow = true
            orchestrator.setAlwaysAllowGlobal(true)
            viewModelScopeLaunch { userPreferencesRepository.setAlwaysAllowAgentChanges(true) }
          }
          is HitlDecision.AutoAllowSession -> orchestrator.setAutoAllowSession(true)
          else -> Unit
        }
        orchestrator.submitApprovalDecision(event.toolCallId, event.decision)
      }

      is MainUiEvent.SetSessionAutoAllow -> orchestrator.setAutoAllowSession(event.enabled)

      is MainUiEvent.SetAlwaysAllow -> {
        hasUserModifiedAlwaysAllow = true
        orchestrator.setAlwaysAllowGlobal(event.enabled)
        viewModelScopeLaunch { userPreferencesRepository.setAlwaysAllowAgentChanges(event.enabled) }
      }

      is MainUiEvent.SetMarketTelemetryEnabled -> {
        hasUserModifiedTelemetry = true
        _uiState.update {
          it.copy(
            isMarketTelemetryEnabled = event.enabled,
            isMarketSheetOpen = if (!event.enabled) false else it.isMarketSheetOpen,
          )
        }
        if (event.enabled) {
          if (marketStreamSource.telemetry.value.mode == MarketStreamMode.PAUSED) {
            marketStreamSource.startReplayStream()
          }
        } else {
          marketStreamSource.pauseStream()
        }
        viewModelScopeLaunch {
          userPreferencesRepository.setMarketTelemetryEnabled(event.enabled)
        }
      }

      is MainUiEvent.SetMarketSheetOpen -> _uiState.update { it.copy(isMarketSheetOpen = event.open) }

      is MainUiEvent.StartMarketReplay -> marketStreamSource.startReplayStream()

      is MainUiEvent.PauseMarketStream -> marketStreamSource.pauseStream()

      is MainUiEvent.InjectMarketBurst -> marketStreamSource.injectBurst(event.count)

      is MainUiEvent.ShowNotification -> {
        _uiState.update {
          it.copy(activeNotification = nextNotification(event.message, event.tone))
        }
      }

      is MainUiEvent.DismissNotification -> {
        _uiState.update { current ->
          if (current.activeNotification?.id == event.id) {
            current.copy(activeNotification = null)
          } else {
            current
          }
        }
      }

      is MainUiEvent.OpenSettings -> {
        _uiState.update {
          it.copy(
            isSettingsOpen = true,
            activeSettingsSection = event.section,
            isProviderDetailOpen = false,
            revealedKeySecretsByAlias = emptyMap(),
          )
        }
        if (event.section == SettingsSection.SANDBOX || event.section == null) {
          viewModelScopeLaunch { refreshSandboxUsageInternal(fetchRemote = false) }
        }
        if (event.section == SettingsSection.CLI_PROVIDERS) {
          viewModelScopeLaunch { refreshCliProvidersInternal() }
        }
      }

      is MainUiEvent.CloseSettings -> {
        batchModelTestJob?.cancel()
        _uiState.update {
          it.copy(
            isSettingsOpen = false,
            activeSettingsSection = null,
            isProviderDetailOpen = false,
            revealedKeySecretsByAlias = emptyMap(),
            isBatchTestingModels = false,
            testingModelIds = emptySet(),
          )
        }
      }

      is MainUiEvent.SelectSettingsSection -> {
        _uiState.update {
          it.copy(
            activeSettingsSection = event.section,
            isProviderDetailOpen = false,
            revealedKeySecretsByAlias = emptyMap(),
          )
        }
        if (event.section == SettingsSection.SANDBOX) {
          viewModelScopeLaunch { refreshSandboxUsageInternal(fetchRemote = false) }
        }
        if (event.section == SettingsSection.CLI_PROVIDERS) {
          viewModelScopeLaunch { refreshCliProvidersInternal() }
        }
      }

      is MainUiEvent.SetThemeMode -> {
        hasUserModifiedTheme = true
        _uiState.update { current ->
          val currentSpec = com.shellpilot.app.ui.theme.findThemeById(current.themeId)
          val syncedThemeId =
            when {
              event.mode == ThemeMode.LIGHT && currentSpec.mode == "dark" ->
                com.shellpilot.app.ui.theme.DEFAULT_LIGHT_THEME_ID
              event.mode == ThemeMode.DARK && currentSpec.mode == "light" ->
                com.shellpilot.app.ui.theme.DEFAULT_THEME_ID
              else -> current.themeId
            }
          current.copy(themeMode = event.mode, themeId = syncedThemeId)
        }
        val persistedThemeId = _uiState.value.themeId
        viewModelScopeLaunch {
          userPreferencesRepository.setThemeMode(event.mode)
          userPreferencesRepository.setThemeId(persistedThemeId)
        }
      }

      is MainUiEvent.SetAccentPreset -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(accentPreset = event.preset) }
        viewModelScopeLaunch { userPreferencesRepository.setAccentPreset(event.preset) }
      }

      is MainUiEvent.SetFontScale -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(fontScale = event.scale) }
        viewModelScopeLaunch { userPreferencesRepository.setFontScale(event.scale) }
      }

      is MainUiEvent.SetChatBubbleStyle -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(chatBubbleStyle = event.style) }
        viewModelScopeLaunch { userPreferencesRepository.setChatBubbleStyle(event.style) }
      }

      is MainUiEvent.UpdateAccountProfile -> {
        hasUserModifiedAccount = true
        _uiState.update {
          it.copy(
            accountProfile = event.profile,
            vaultStatusMessage = "Saved operator profile.",
          )
        }
        viewModelScopeLaunch { userPreferencesRepository.setAccountProfile(event.profile) }
      }

      is MainUiEvent.CheckForAppUpdates -> checkForAppUpdates(automatic = false)

      is MainUiEvent.DownloadAppUpdate -> downloadAppUpdate()

      is MainUiEvent.UpdateFloatingButtonPosition -> {
        hasUserMovedFloatingSwitcher = true
        val clampedX = event.xFraction.coerceIn(0f, 1f)
        val clampedY = event.yFraction.coerceIn(0f, 1f)
        _uiState.update {
          it.copy(
            floatingSwitcherXFraction = clampedX,
            floatingSwitcherYFraction = clampedY,
          )
        }
        viewModelScopeLaunch {
          userPreferencesRepository.setFloatingSwitcherPosition(clampedX, clampedY)
        }
      }

      is MainUiEvent.OpenThemesPicker -> {
        _uiState.update { state ->
          state.copy(
            isThemesPickerOpen = true,
            previousThemeIdBeforePicker = state.themeId,
            isSettingsOpen = false,
          )
        }
      }

      is MainUiEvent.PreviewTheme -> {
        hasUserModifiedTheme = true
        val spec = com.shellpilot.app.ui.theme.findThemeById(event.themeId)
        val syncedMode = if (spec.mode == "light") ThemeMode.LIGHT else ThemeMode.DARK
        _uiState.update { it.copy(themeId = spec.id, themeMode = syncedMode) }
      }

      is MainUiEvent.CommitThemeSelection -> {
        hasUserModifiedTheme = true
        val spec = com.shellpilot.app.ui.theme.findThemeById(_uiState.value.themeId)
        val syncedMode = if (spec.mode == "light") ThemeMode.LIGHT else ThemeMode.DARK
        _uiState.update {
          it.copy(
            themeId = spec.id,
            themeMode = syncedMode,
            isThemesPickerOpen = false,
            previousThemeIdBeforePicker = null,
          )
        }
        viewModelScopeLaunch {
          userPreferencesRepository.setThemeId(spec.id)
          userPreferencesRepository.setThemeMode(syncedMode)
        }
      }

      is MainUiEvent.CancelThemesPicker -> {
        _uiState.update { state ->
          val restoredId = state.previousThemeIdBeforePicker ?: state.themeId
          val restoredSpec = com.shellpilot.app.ui.theme.findThemeById(restoredId)
          val restoredMode = if (restoredSpec.mode == "light") ThemeMode.LIGHT else ThemeMode.DARK
          state.copy(
            themeId = restoredSpec.id,
            themeMode = restoredMode,
            isThemesPickerOpen = false,
            previousThemeIdBeforePicker = null,
          )
        }
      }

      is MainUiEvent.SetAgentMode -> _uiState.update { it.copy(agentMode = event.mode) }

      is MainUiEvent.SetAgentEffort -> _uiState.update { it.copy(agentEffort = event.effort) }

      is MainUiEvent.SetRoutingPreference -> {
        hasUserModifiedRoutingPreference = true
        _uiState.update { it.copy(routingPreference = event.preference) }
        viewModelScopeLaunch { userPreferencesRepository.setRoutingPreference(event.preference) }
      }

      is MainUiEvent.SetThinkingEnabled -> _uiState.update { it.copy(isThinkingEnabled = event.enabled) }

      is MainUiEvent.RegenerateAgentReply -> {
        val state = _uiState.value
        val targetIndex = state.messages.indexOfFirst { it.id == event.messageId }
        val precedingUserMessage =
          if (targetIndex > 0) {
            state.messages.subList(0, targetIndex).lastOrNull { !it.isAgent }
          } else {
            state.messages.lastOrNull { !it.isAgent }
          }
        if (precedingUserMessage != null && precedingUserMessage.body.isNotBlank()) {
          orchestrator.startTask(
            project = state.activeProject,
            userPrompt = precedingUserMessage.body,
            mode = state.agentMode,
            effort = state.agentEffort,
            thinkingEnabled = state.isThinkingEnabled,
            routingPreference = state.routingPreference,
          )
        }
      }

      is MainUiEvent.ClearPendingExternalPreview -> {
        _uiState.update { it.copy(pendingExternalPreviewUrl = null) }
      }

      else -> Unit
    }
  }

  private fun checkForAppUpdates(automatic: Boolean) {
    val app = getApplication<Application>()
    val preferences =
      app.getSharedPreferences(
        AppUpdateClient.AUTO_CHECK_PREFERENCES,
        Application.MODE_PRIVATE,
      )
    val now = System.currentTimeMillis()
    val lastCheck = preferences.getLong(AppUpdateClient.AUTO_CHECK_LAST_TIME_KEY, 0L)
    if (automatic && now - lastCheck < AppUpdateClient.AUTO_CHECK_INTERVAL_MS) return
    if (_uiState.value.appUpdateState.isChecking) return

    _uiState.update {
      it.copy(
        appUpdateState =
          it.appUpdateState.copy(isChecking = true, message = null),
      )
    }
    viewModelScope.launch {
      try {
        val release = appUpdateClient.fetchLatestRelease()
        val isAvailable = release.versionCode > _uiState.value.appUpdateState.currentVersionCode
        preferences.edit().putLong(AppUpdateClient.AUTO_CHECK_LAST_TIME_KEY, now).apply()
        _uiState.update {
          it.copy(
            appUpdateState =
              it.appUpdateState.copy(
                latestRelease = release,
                isUpdateAvailable = isAvailable,
                isChecking = false,
                downloadedApkPath = null,
                downloadProgress = 0f,
                message =
                  if (isAvailable && release.versionName == it.appUpdateState.currentVersionName) {
                    "A newer build of version ${release.versionName} is ready to download."
                  } else if (isAvailable) {
                    "Version ${release.versionName} is ready to download."
                  }
                  else "You’re using the latest version.",
              ),
          )
        }
        AgentBackgroundBridge.updateAppUpdateState(_uiState.value.appUpdateState, getApplication())
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _uiState.update {
          it.copy(
            appUpdateState =
              it.appUpdateState.copy(
                isChecking = false,
                message = error.message ?: "Could not check for updates.",
              ),
          )
        }
      }
    }
  }

  private fun downloadAppUpdate() {
    val release = _uiState.value.appUpdateState.latestRelease ?: return
    if (!_uiState.value.appUpdateState.isUpdateAvailable ||
      _uiState.value.appUpdateState.isDownloading
    ) return

    _uiState.update {
      it.copy(
        appUpdateState =
          it.appUpdateState.copy(
            isDownloading = true,
            downloadProgress = 0f,
            downloadedApkPath = null,
            message = "Downloading version ${release.versionName}…",
          ),
      )
    }
    viewModelScope.launch {
      try {
        val apk =
          appUpdateClient.downloadReleaseApk(release) { progress ->
            _uiState.update {
              it.copy(appUpdateState = it.appUpdateState.copy(downloadProgress = progress))
            }
          }
        _uiState.update {
          it.copy(
            appUpdateState =
              it.appUpdateState.copy(
                isDownloading = false,
                downloadProgress = 1f,
                downloadedApkPath = apk.absolutePath,
                message = "Download complete. Tap Install update to continue.",
              ),
          )
        }
        AgentBackgroundBridge.updateAppUpdateState(_uiState.value.appUpdateState, getApplication())
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _uiState.update {
          it.copy(
            appUpdateState =
              it.appUpdateState.copy(
                isDownloading = false,
                message = error.message ?: "Could not download the update.",
              ),
          )
        }
      }
    }
  }

  internal fun isVaultLockedForKeyAction(): Boolean {
    val state = _uiState.value
    return state.isBiometricLockEnabled && !state.isVaultUnlocked
  }

  internal fun rejectLockedKeyAction(): Boolean {
    if (!isVaultLockedForKeyAction()) return false
    val msg = "Unlock Key Vault with biometrics / device PIN first."
    _uiState.update {
      it.copy(
        vaultStatusMessage = msg,
        activeNotification = nextNotification(msg, NotificationTone.ERROR),
      )
    }
    return true
  }

  override fun onCleared() {
    super.onCleared()
    gitStatusRefreshJob?.cancel()
    noteSaveJobs.values.forEach { it.cancel() }
    noteSaveJobs.clear()
    pendingNoteUpdates.clear()
    AgentBackgroundBridge.detachSessionIfSame(orchestrator)
    orchestrator.abort()
    browserControllerService.setUiCallbacks(null)
    browserControllerService.setAgentNavigationListener(null)
    _uiState.value.browserState.tabs.forEach { tab ->
      browserControllerService.destroyTab(tab.id)
    }
    livePreviewManager.close()
    jarvisEngineInstance?.let { engine ->
      val keepBackground =
        _uiState.value.jarvisConfig.isEnabled &&
          _uiState.value.jarvisConfig.wakeWordEnabled &&
          _uiState.value.jarvisConfig.backgroundListeningEnabled &&
          JarvisRuntimeBridge.hasRecordAudioPermission(getApplication())
      JarvisRuntimeBridge.detachIfSame(engine)
      engine.release()
      if (keepBackground) {
        JarvisRuntimeBridge.syncServiceState(getApplication(), _uiState.value.jarvisConfig)
      }
    }
    cliProviderRegistry?.cancelActiveExecutions()
    managedAiProxyClient.close()
    (marketStreamSource as? MarketStreamEngine)?.close()
    (sandboxTransport as? SandboxTerminalClient)?.close()
  }
}

internal fun deriveProjectNameFromPrompt(prompt: String): String {
  val firstLine = prompt.trim().lines().firstOrNull { it.isNotBlank() } ?: prompt.trim()
  val words =
    firstLine
      .split(Regex("[^A-Za-z0-9_-]+"))
      .filter { it.isNotBlank() && it.length > 2 }
      .filterNot {
        it.lowercase() in setOf(
          "please", "could", "would", "build", "create", "make", "want",
          "help", "with", "this", "that", "from", "into", "need", "like", "using",
        )
      }
      .take(3)
  return if (words.isNotEmpty()) {
    words.joinToString("-") { it.lowercase() }
  } else {
    "project-${System.currentTimeMillis().toString().takeLast(4)}"
  }
}
