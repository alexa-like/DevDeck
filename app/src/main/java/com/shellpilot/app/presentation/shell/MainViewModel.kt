package com.shellpilot.app.presentation.shell

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shellpilot.app.BuildConfig
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.auth.OpenRouterOAuthPkce
import com.shellpilot.app.data.auth.VercelOAuthPkce
import com.shellpilot.app.data.backend.BackendCapabilities
import com.shellpilot.app.data.backend.ManagedAiProxyClient
import com.shellpilot.app.data.backend.ShellPilotBackendClient
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.CliProviderRegistry
import com.shellpilot.app.data.cli.ProotCliProcessExecutor
import com.shellpilot.app.data.cli.UnavailableCliProcessExecutor
import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.VercelDeploymentOutcome
import com.shellpilot.app.data.web.BraveWebSearchClient
import com.shellpilot.app.data.web.KeylessWebSearchClient
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.ConnectorToolPlugins
import com.shellpilot.app.domain.agent.PermissionGateManager
import com.shellpilot.app.domain.agent.VercelToolPlugins
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.jarvis.JarvisBackgroundService
import com.shellpilot.app.data.jarvis.JarvisEngine
import com.shellpilot.app.data.jarvis.JarvisRuntimeBridge
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.llm.ModelAutoProbeCoordinator
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.local.prefs.UserPreferences
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.ProotClaudeBridgeTransport
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.data.update.AppUpdateClient
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.ClaudeAgentEngine
import com.shellpilot.app.domain.agent.ClaudeProviderResolver
import com.shellpilot.app.domain.agent.ClaudeSessionStore
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.MarketStreamMode
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SandboxUsageSnapshot
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.data.browser.BrowserTabUiCallbacks
import com.shellpilot.app.domain.agent.BrowserToolPlugins
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.BrowserTabState
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.NoteStylePreset
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.domain.preview.LivePreviewManager
import com.shellpilot.app.presentation.shell.components.CUSTOM_SANDBOX_SELECTION_ID
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.GitHubAuthPort
import com.shellpilot.app.domain.repository.GitSyncPort
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.MarketStreamSource
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

private const val OPENROUTER_OAUTH_KEY_LABEL = "OpenRouter sign-in"

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
  application: Application,
  private val keyVaultRepository: KeyVaultRepository,
  private val sandboxTransport: SandboxTransport,
  private val marketStreamSource: MarketStreamSource,
  private val fileRepository: WorkspaceFileRepository,
  private val orchestrator: AgentOrchestrator,
  private val gitHubAuthPort: GitHubAuthPort,
  private val gitSyncPort: GitSyncPort,
  private val workspaceRepository: PersistentWorkspaceRepository,
  private val userPreferencesRepository: UserPreferencesRepository,
  private val llmClient: AgentLlmClient,
  private val sandboxProviderClient: SandboxProviderClient = SandboxProviderClient(keyVaultRepository),
  private val externalConnectorClient: ExternalConnectorClient = ExternalConnectorClient(keyVaultRepository),
  private val livePreviewManager: LivePreviewManager =
    LivePreviewManager(
      fileRepository = fileRepository,
      sandboxTransport = sandboxTransport,
      sandboxProviderClient = sandboxProviderClient,
    ),
  private val appUpdateClient: AppUpdateClient = AppUpdateClient(application),
  val browserControllerService: BrowserControllerService = BrowserControllerService(application),
  private val connectorRepository: ConnectorRepository =
    ConnectorRepository(application, keyVaultRepository),
  private val permissionGateManager: PermissionGateManager =
    PermissionGateManager(connectorRepository),
  private val healthTracker: ProviderHealthTracker = ProviderHealthTracker(),
  private val backendClient: ShellPilotBackendClient = ShellPilotBackendClient(),
  private val managedAiProxyClient: ManagedAiProxyClient =
    ManagedAiProxyClient(
      backendClient = backendClient,
      keyVault = keyVaultRepository,
      healthTracker = healthTracker,
      backendUrlProvider = { BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/') },
    ),
  private val cliProviderRegistry: CliProviderRegistry? = null,
  private val enableStartupAutoProbe: Boolean = false,
) : AndroidViewModel(application) {

  private val openRouterOAuthPkce = OpenRouterOAuthPkce()
  private val vercelOAuthPkce = VercelOAuthPkce()
  private var jarvisEngineInstance: JarvisEngine? = null

  private fun getOrCreateJarvisEngine(): JarvisEngine {
    jarvisEngineInstance?.let { return it }
    val executor =
      FileToolExecutor(
        fileRepository = fileRepository,
        sandboxTransport = sandboxTransport,
        marketStreamSource = marketStreamSource,
        gitSyncPort = gitSyncPort,
        webSearchPort = BraveWebSearchClient(keyVaultRepository),
      )
    return JarvisEngine(
      context = getApplication(),
      llmClient = llmClient,
      toolExecutor = executor,
    ).also { engine ->
      jarvisEngineInstance = engine
      engine.updateConfig(_uiState.value.jarvisConfig)
      engine.updateProviderConfigs(_uiState.value.providerConfigs)
      JarvisRuntimeBridge.attach(
        engine = engine,
        configProvider = { _uiState.value.jarvisConfig },
        onWakeQuery = { spokenQuery, inputSource ->
          val currentState = _uiState.value
          val workspaceFiles = currentState.fileNodes.filter { !it.isDirectory }.map { it.path }
          viewModelScope.launch {
            runCatching {
              engine.processQuery(
                query = spokenQuery,
                projectContext = currentState.activeProject,
                workspaceFiles = workspaceFiles,
                config = currentState.jarvisConfig,
                source = inputSource,
              )
            }
          }
        },
      )
      JarvisRuntimeBridge.onServiceStoppedByUser = {
        val disabled = _uiState.value.jarvisConfig.copy(backgroundListeningEnabled = false)
        _uiState.update { it.copy(jarvisConfig = disabled) }
        jarvisEngineInstance?.updateConfig(disabled)
        viewModelScope.launch {
          userPreferencesRepository.setJarvisConfig(disabled)
        }
      }
      engine.state
        .onEach { state -> _uiState.update { it.copy(jarvisState = state) } }
        .launchIn(viewModelScope)
      engine.messages
        .onEach { msgs -> _uiState.update { it.copy(jarvisMessages = msgs) } }
        .launchIn(viewModelScope)
      engine.liveTranscript
        .onEach { transcript -> _uiState.update { it.copy(jarvisLiveTranscript = transcript) } }
        .launchIn(viewModelScope)
      engine.voiceError
        .onEach { error -> _uiState.update { it.copy(jarvisVoiceError = error) } }
        .launchIn(viewModelScope)
    }
  }

  private fun syncJarvisBackgroundService(config: com.shellpilot.app.domain.model.JarvisConfig) {
    if (config.isEnabled && config.wakeWordEnabled && config.backgroundListeningEnabled) {
      getOrCreateJarvisEngine()
    }
    JarvisRuntimeBridge.syncServiceState(getApplication(), config)
  }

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
    val gitClient =
      GitHubRepositoryClient(
        keyVault = keyVault,
        fileRepository = fileRepository,
        workspaceDao = workspaceDao,
      )
    val gitAuthManager = GitHubAuthManager(keyVault, gitClient)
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
    val userPreferencesRepository = UserPreferencesRepository.create(application)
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
  private val activeProjectIdFlow = MutableStateFlow(initialProjects.first().id)
  private val activeChatIdFlow = MutableStateFlow<String?>(null)

  @Volatile private var loadedMessagesChatId: String? = null
  @Volatile private var hasUserModifiedTheme: Boolean = false
  @Volatile private var hasUserModifiedAppearance: Boolean = false
  @Volatile private var hasUserModifiedRoutingPreference: Boolean = false
  @Volatile private var hasUserModifiedAccount: Boolean = false
  @Volatile private var hasUserModifiedTelemetry: Boolean = false
  @Volatile private var hasUserModifiedAlwaysAllow: Boolean = false
  @Volatile private var hasUserSelectedProject: Boolean = false
  @Volatile private var hasUserMovedFloatingSwitcher: Boolean = false
  @Volatile private var hasUserModifiedJarvis: Boolean = false
  private val startupReady = CompletableDeferred<Unit>()
  private val persistMessagesMutex = Mutex()
  private var persistedMessagesChatId: String? = null
  private var persistedMessagesSnapshot: List<AgentMessage> = emptyList()
  private var batchModelTestJob: Job? = null
  private var autoProbeJob: Job? = null
  private var activeSelectionJob: Job? = null
  private val autoProbeCoordinator =
    ModelAutoProbeCoordinator(keyVault = keyVaultRepository, llmClient = llmClient)
  private val notificationCounter = AtomicLong(0L)

  private fun nextNotification(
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

  private val _uiState =
    MutableStateFlow(
      MainUiState(
        activeProject = initialProjects.first(),
        projects = initialProjects,
        messages = workspaceRepository.getInitialMessages(),
        appUpdateState =
          AppUpdateState(
            currentVersionName = com.shellpilot.app.BuildConfig.VERSION_NAME,
            currentVersionCode = com.shellpilot.app.BuildConfig.VERSION_CODE.toLong(),
          ),
      )
    )
  val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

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
    viewModelScope.launch {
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
        val seededProjects = workspaceRepository.ensureSeeded()
        val targetProject =
          seededProjects.firstOrNull { it.id == prefs.activeProjectId } ?: seededProjects.first()

        if (!hasUserSelectedProject) {
          fileRepository.ensureProjectInitialized(targetProject.id)
          val chats =
            workspaceRepository.loadWorkspaceChats(targetProject.id, targetProject.name)
          val activeChat =
            chats.firstOrNull { it.id == prefs.activeChatId } ?: chats.first()
          val savedMessages =
            workspaceRepository.loadMessagesForChat(
              workspaceId = targetProject.id,
              chatId = activeChat.id,
              workspaceName = targetProject.name,
            )

          loadedMessagesChatId = null
          persistedMessagesChatId = activeChat.id
          persistedMessagesSnapshot = savedMessages
          activeProjectIdFlow.value = targetProject.id
          activeChatIdFlow.value = activeChat.id
          userPreferencesRepository.setActiveChatId(activeChat.id)
          orchestrator.replaceMessages(savedMessages)
          loadedMessagesChatId = activeChat.id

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
              activeChatId = activeChat.id,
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
        if (effectiveJarvisConfig.isEnabled && effectiveJarvisConfig.wakeWordEnabled && effectiveJarvisConfig.backgroundListeningEnabled) {
          syncJarvisBackgroundService(effectiveJarvisConfig)
        }
        _uiState.update { it.copy(sharedBackendUrl = prefs.sharedBackendUrl) }
        val configuredBackend = effectiveBackendUrl(prefs.sharedBackendUrl)
        if (configuredBackend.isNotBlank()) {
          viewModelScope.launch {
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
            viewModelScope.launch { refreshCliProvidersInternal() }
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
      .flatMapLatest { projectId -> fileRepository.observeFileTree(projectId) }
      .onEach { nodes ->
        _uiState.update { state ->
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
        refreshGitStatusInternal(activeProjectIdFlow.value)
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
        _uiState.update { state ->
          val currentSelected = state.selectedNoteId
          val keepSelection =
            if (currentSelected != null && persistedNotes.any { it.id == currentSelected }) {
              currentSelected
            } else {
              null
            }
          state.copy(notes = persistedNotes, selectedNoteId = keepSelection)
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
        _uiState.update { it.copy(latestCheckpoint = checkpoint) }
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
      .onEach { unlocked ->
        _uiState.update { it.copy(isVaultUnlocked = unlocked) }
        connectorRepository.hydrateInitialState()
      }
      .launchIn(viewModelScope)

    connectorRepository.connectors
      .onEach { items -> _uiState.update { it.copy(connectors = items) } }
      .launchIn(viewModelScope)

    combine(activeProjectIdFlow, connectorRepository.workspaceAlwaysAllow) { projectId, trustMap ->
      trustMap[projectId].orEmpty()
    }.onEach { trustedIds ->
      _uiState.update { it.copy(workspaceAlwaysAllowConnectors = trustedIds) }
    }.launchIn(viewModelScope)

    viewModelScope.launch { connectorRepository.hydrateInitialState() }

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
        viewModelScope.launch { refreshSandboxUsageInternal(fetchRemote = false) }
      }
      .launchIn(viewModelScope)

    gitHubAuthPort.authState
      .onEach { authState ->
        _uiState.update { it.copy(gitHubAuthState = authState) }
        if (authState is GitHubAuthState.Connected && _uiState.value.gitHubRepos.isEmpty()) {
          refreshGitHubReposInternal()
        }
        viewModelScope.launch { connectorRepository.hydrateInitialState() }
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
          viewModelScope.launch { refreshSandboxUsageInternal(fetchRemote = false) }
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
  }

  fun onEvent(event: MainUiEvent) {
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
        viewModelScope.launch {
          userPreferencesRepository.setThemeMode(nextMode)
          userPreferencesRepository.setThemeId(nextThemeId)
        }
      }

      is MainUiEvent.SelectTab -> {
        _uiState.update { it.copy(activeTab = event.tab) }
        if (event.tab == WorkspaceTab.FILES) {
          val projId = _uiState.value.activeProject.id
          viewModelScope.launch { fileRepository.refreshFileTree(projId) }
        } else if (event.tab == WorkspaceTab.IDE) {
          viewModelScope.launch { openMostRecentIdeFileIfNeeded() }
        }
      }

      is MainUiEvent.SetProjectSwitcherOpen -> {
        _uiState.update { it.copy(isProjectSwitcherOpen = event.open) }
      }

      is MainUiEvent.SetAgentMetricsDashboardOpen -> {
        _uiState.update { it.copy(isAgentMetricsDashboardOpen = event.open) }
      }

      is MainUiEvent.SelectProject -> {
        hasUserSelectedProject = true
        switchToProject(event.project)
      }

      is MainUiEvent.SelectChat -> {
        switchToChat(event.chatId)
      }

      is MainUiEvent.CreateProject -> {
        hasUserSelectedProject = true
        viewModelScope.launch {
          startupReady.await()
          workspaceRepository
            .createProject(event.name, event.branch, event.sandboxImage)
            .onSuccess { created ->
              _uiState.update { it.copy(activeTab = WorkspaceTab.AGENT) }
              switchToProject(created)
            }
            .onFailure { err ->
              _uiState.update { it.copy(fileActionError = err.message) }
            }
        }
      }

      is MainUiEvent.RenameProject -> {
        viewModelScope.launch {
          startupReady.await()
          workspaceRepository
            .renameProject(event.projectId, event.newName)
            .onFailure { err ->
              _uiState.update { it.copy(fileActionError = err.message) }
            }
        }
      }

      is MainUiEvent.DeleteProject -> {
        val currentActiveId = _uiState.value.activeProject.id
        viewModelScope.launch {
          startupReady.await()
          workspaceRepository
            .deleteProject(event.projectId)
            .onSuccess {
              if (event.projectId == currentActiveId) {
                val fallback = workspaceRepository.observeProjects().first().firstOrNull()
                if (fallback != null) {
                  switchToProject(fallback)
                }
              }
            }
            .onFailure { err ->
              _uiState.update { it.copy(fileActionError = err.message) }
            }
        }
      }

      is MainUiEvent.ClearConversation -> {
        orchestrator.resetSessionAutoAllow()
        livePreviewManager.stopPreviewAsync("Cleared chat conversation")
        val projectId = _uiState.value.activeProject.id
        loadedMessagesChatId = null
        _uiState.update {
          it.copy(selectedToolForApproval = null, isPreviewViewerOpen = false)
        }
        viewModelScope.launch {
          startupReady.await()
          val selectedState =
            _uiState.first {
              it.activeChatId != null || it.activeProject.id != projectId
            }
          if (selectedState.activeProject.id != projectId) return@launch
          val project = selectedState.activeProject
          val activeChatId = selectedState.activeChatId ?: return@launch
          userPreferencesRepository.clearClaudeSessionId(activeChatId)
          val fresh =
            persistMessagesMutex.withLock {
              workspaceRepository.clearChatMessages(
                workspaceId = project.id,
                chatId = activeChatId,
                workspaceName = project.name,
              ).also {
                persistedMessagesChatId = activeChatId
                persistedMessagesSnapshot = it
              }
            }
          activeProjectIdFlow.value = project.id
          activeChatIdFlow.value = activeChatId
          orchestrator.replaceMessages(fresh)
          loadedMessagesChatId = activeChatId
          refreshChatsInternal(project.id)
          refreshRecentChatsInternal(_uiState.value.projects)
        }
      }

      is MainUiEvent.SubmitAgentPrompt -> {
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
          viewModelScope.launch {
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
        viewModelScope.launch {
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
            viewModelScope.launch { userPreferencesRepository.setAlwaysAllowAgentChanges(true) }
          }
          is HitlDecision.AutoAllowSession -> {
            orchestrator.setAutoAllowSession(true)
          }
          else -> Unit
        }
        orchestrator.submitApprovalDecision(event.toolCallId, event.decision)
      }

      is MainUiEvent.SetSessionAutoAllow -> {
        orchestrator.setAutoAllowSession(event.enabled)
      }

      is MainUiEvent.SetAlwaysAllow -> {
        hasUserModifiedAlwaysAllow = true
        orchestrator.setAlwaysAllowGlobal(event.enabled)
        viewModelScope.launch { userPreferencesRepository.setAlwaysAllowAgentChanges(event.enabled) }
      }

      is MainUiEvent.ToggleDirectory -> {
        _uiState.update { state ->
          val next =
            if (event.path in state.expandedDirectories) {
              state.expandedDirectories - event.path
            } else {
              state.expandedDirectories + event.path
            }
          state.copy(expandedDirectories = next)
        }
      }

      is MainUiEvent.SetCurrentDirectory -> {
        val normalized = normalizeRelativeDir(event.path)
        _uiState.update { it.copy(currentDirectory = normalized, fileActionError = null) }
      }

      is MainUiEvent.NavigateDirectoryUp -> {
        _uiState.update { state ->
          val parent =
            if ('/' in state.currentDirectory) state.currentDirectory.substringBeforeLast('/')
            else ""
          state.copy(currentDirectory = parent, fileActionError = null)
        }
      }

      is MainUiEvent.OpenFilePreview -> {
        val projectId = _uiState.value.activeProject.id
        viewModelScope.launch {
          openFileIntoEditorInternal(projectId = projectId, relativePath = event.node.path)
        }
      }

      is MainUiEvent.CloseFilePreview -> {
        _uiState.update { it.copy(selectedFilePreview = null) }
      }

      is MainUiEvent.CreateWorkspaceFile -> {
        saveFileInternal(event.relativePath, event.content)
      }

      is MainUiEvent.SaveWorkspaceFile -> {
        saveFileInternal(event.relativePath, event.content)
      }

      is MainUiEvent.CreateWorkspaceDir -> {
        val projectId = _uiState.value.activeProject.id
        val normalizedDir = normalizeRelativeDir(event.relativePath)
        viewModelScope.launch {
          fileRepository
            .createDir(projectId, normalizedDir)
            .onSuccess {
              val ancestorDirs = collectAncestorDirs(normalizedDir)
              _uiState.update { state ->
                state.copy(
                  fileActionError = null,
                  expandedDirectories = state.expandedDirectories + ancestorDirs,
                  explicitFolders = state.explicitFolders + ancestorDirs,
                )
              }
            }
            .onFailure { error ->
              _uiState.update {
                it.copy(
                  fileActionError = error.message,
                  activeNotification = nextNotification(error.message, NotificationTone.ERROR) ?: it.activeNotification,
                )
              }
            }
        }
      }

      is MainUiEvent.RenameWorkspaceFile -> {
        val projectId = _uiState.value.activeProject.id
        val oldPath = normalizeRelativeDir(event.oldRelativePath)
        val newPath = normalizeRelativeDir(event.newRelativePath)
        viewModelScope.launch {
          fileRepository
            .renameFile(projectId, oldPath, newPath)
            .onSuccess {
              _uiState.update { state ->
                val updatedPreview =
                  if (state.selectedFilePreview?.path == oldPath) {
                    state.selectedFilePreview.copy(path = newPath)
                  } else {
                    state.selectedFilePreview
                  }
                val updatedExplicit =
                  state.explicitFolders
                    .map { folder ->
                      when {
                        folder == oldPath -> newPath
                        folder.startsWith("$oldPath/") ->
                          "$newPath/${folder.removePrefix("$oldPath/")}"
                        else -> folder
                      }
                    }
                    .toSet()
                val updatedCwd =
                  when {
                    state.currentDirectory == oldPath -> newPath
                    state.currentDirectory.startsWith("$oldPath/") ->
                      "$newPath/${state.currentDirectory.removePrefix("$oldPath/")}"
                    else -> state.currentDirectory
                  }
                state.copy(
                  selectedFilePreview = updatedPreview,
                  explicitFolders = updatedExplicit,
                  currentDirectory = updatedCwd,
                  fileActionError = null,
                )
              }
              workspaceRepository.renameRecentEditorFile(projectId, oldPath, newPath)
              refreshGitStatusInternal(projectId)
              livePreviewManager.onWorkspaceFilesChangedAsync(
                _uiState.value.activeProject,
                listOf(oldPath, newPath),
              )
            }
            .onFailure { error ->
              _uiState.update { it.copy(fileActionError = error.message) }
            }
        }
      }

      is MainUiEvent.DeleteWorkspaceFile -> {
        val projectId = _uiState.value.activeProject.id
        val deletedPath = normalizeRelativeDir(event.relativePath)
        viewModelScope.launch {
          fileRepository
            .deleteFile(projectId, deletedPath)
            .onSuccess {
              _uiState.update { state ->
                val clearedPreview =
                  if (state.selectedFilePreview?.path == deletedPath) null
                  else state.selectedFilePreview
                val updatedExplicit =
                  state.explicitFolders
                    .filterNot { it == deletedPath || it.startsWith("$deletedPath/") }
                    .toSet()
                val updatedCwd =
                  if (
                    state.currentDirectory == deletedPath ||
                      state.currentDirectory.startsWith("$deletedPath/")
                  ) {
                    if ('/' in deletedPath) deletedPath.substringBeforeLast('/') else ""
                  } else {
                    state.currentDirectory
                  }
                state.copy(
                  selectedFilePreview = clearedPreview,
                  explicitFolders = updatedExplicit,
                  currentDirectory = updatedCwd,
                  fileActionError = null,
                )
              }
              workspaceRepository.removeRecentEditorFile(projectId, deletedPath)
              refreshGitStatusInternal(projectId)
              livePreviewManager.onWorkspaceFilesChangedAsync(
                _uiState.value.activeProject,
                listOf(deletedPath),
              )
            }
            .onFailure { error ->
              _uiState.update {
                it.copy(
                  fileActionError = error.message,
                  activeNotification = nextNotification(error.message, NotificationTone.ERROR) ?: it.activeNotification,
                )
              }
            }
        }
      }

      is MainUiEvent.ClearFileActionError -> {
        _uiState.update { it.copy(fileActionError = null) }
      }

      is MainUiEvent.RunTerminalCommand -> {
        val project = _uiState.value.activeProject
        val cleanCmd = event.command.trim()
        if (cleanCmd.isBlank()) return
        viewModelScope.launch {
          if (_uiState.value.isPtyActive) {
            sandboxTransport.sendPtyInput("$cleanCmd\n")
          } else if (cleanCmd == "clear") {
            sandboxTransport.clearTerminal()
          } else {
            val activeProvider = currentActiveSandboxProvider()
            val canUseLocalProot =
              sandboxTransport.isLocalProotReady() &&
                (activeProvider == null || activeProvider.isLocalFallback) &&
                _uiState.value.sandboxConnectionState != SandboxConnectionState.CONNECTED
            if (canUseLocalProot && isInteractiveShellOrCliCommand(cleanCmd)) {
              val started = sandboxTransport.startPtySession(project.id, project.remotePath)
              if (started.isSuccess) {
                val baseBin = cleanCmd.split(Regex("\\s+")).firstOrNull().orEmpty()
                if (baseBin != "bash" && baseBin != "sh") {
                  sandboxTransport.sendPtyInput("$cleanCmd\n")
                }
              }
            } else {
              sandboxTransport.executeCommand(project.id, cleanCmd, project.remotePath)
            }
          }
        }
      }

      is MainUiEvent.SendTerminalRawInput -> {
        viewModelScope.launch { sandboxTransport.sendPtyInput(event.rawInput) }
      }

      is MainUiEvent.TogglePtySession -> {
        val project = _uiState.value.activeProject
        viewModelScope.launch {
          if (_uiState.value.isPtyActive) {
            sandboxTransport.stopPtySession()
          } else {
            sandboxTransport.startPtySession(project.id, project.remotePath)
          }
        }
      }

      is MainUiEvent.SendTerminalInterrupt -> {
        viewModelScope.launch { sandboxTransport.sendInterrupt() }
      }

      is MainUiEvent.ClearTerminal -> {
        sandboxTransport.clearTerminal()
      }

      is MainUiEvent.SetSandboxConfigOpen -> {
        _uiState.update { it.copy(isSandboxConfigOpen = event.open) }
      }

      is MainUiEvent.ConnectRemoteSandbox -> {
        val project = _uiState.value.activeProject
        val cleanUrl = event.endpointWss.trim()
        _uiState.update {
          it.copy(isSandboxConfigOpen = false, sandboxEndpointUrl = cleanUrl)
        }
        viewModelScope.launch {
          sandboxTransport.disconnect()
          userPreferencesRepository.setSandboxWssUrl(cleanUrl)
          val providedToken = event.sessionToken.trim()
          val resolvedToken =
            if (providedToken.isNotEmpty()) {
              keyVaultRepository.storeKey(SecureKeyVault.ALIAS_SANDBOX_WSS, providedToken.toCharArray())
              providedToken
            } else {
              keyVaultRepository.readSecret(SecureKeyVault.ALIAS_SANDBOX_WSS).orEmpty()
            }
          sandboxTransport
            .connectRemote(cleanUrl, resolvedToken, project.id)
            .onFailure { err ->
              _uiState.update { it.copy(vaultStatusMessage = err.message) }
            }
        }
      }

      is MainUiEvent.DisconnectSandbox -> {
        livePreviewManager.stopPreviewAsync("Disconnected sandbox")
        _uiState.update { it.copy(isSandboxConfigOpen = false, isPreviewViewerOpen = false) }
        viewModelScope.launch {
          sandboxTransport.disconnect()
          keyVaultRepository.setActiveSandboxProvider("docker_local")
        }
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
        viewModelScope.launch {
          userPreferencesRepository.setMarketTelemetryEnabled(event.enabled)
        }
      }

      is MainUiEvent.SetMarketSheetOpen -> {
        _uiState.update { it.copy(isMarketSheetOpen = event.open) }
      }

      is MainUiEvent.StartMarketReplay -> {
        marketStreamSource.startReplayStream()
      }

      is MainUiEvent.PauseMarketStream -> {
        marketStreamSource.pauseStream()
      }

      is MainUiEvent.InjectMarketBurst -> {
        marketStreamSource.injectBurst(event.count)
      }

      is MainUiEvent.SelectKeySlot -> {
        if (event.slot != null && rejectLockedKeyAction()) return
        _uiState.update { it.copy(selectedKeySlot = event.slot) }
      }

      is MainUiEvent.StoreByokKey -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          val chars = event.secret.toCharArray()
          keyVaultRepository
            .storeKey(event.alias, chars)
            .onSuccess {
              _uiState.update {
                it.copy(
                  selectedKeySlot = null,
                  vaultStatusMessage = "Encrypted and bound '${event.alias}' in Android Keystore.",
                )
              }
              if (event.alias == SecureKeyVault.ALIAS_GITHUB_PAT) {
                gitHubAuthPort.refreshSession()
              }
            }
            .onFailure { err ->
              _uiState.update { it.copy(vaultStatusMessage = err.message ?: "Failed to store key.") }
            }
        }
      }

      is MainUiEvent.RevokeByokKey -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository
            .revokeKey(event.alias)
            .onSuccess {
              _uiState.update {
                it.copy(
                  selectedKeySlot = null,
                  vaultStatusMessage = "Revoked secret '${event.alias}' from Keystore vault.",
                )
              }
              if (event.alias == SecureKeyVault.ALIAS_GITHUB_PAT) {
                gitHubAuthPort.signOut()
                _uiState.update { it.copy(gitHubRepos = emptyList()) }
              }
            }
            .onFailure { err ->
              _uiState.update { it.copy(vaultStatusMessage = err.message ?: "Failed to revoke key.") }
            }
        }
      }

      is MainUiEvent.UpdateLlmConfig -> {
        viewModelScope.launch {
          keyVaultRepository
            .updateLlmConfig(event.config)
            .onSuccess {
              _uiState.update {
                it.copy(
                  vaultStatusMessage =
                    "Active LLM set to ${event.config.activeProvider.displayName} (${event.config.modelId.ifBlank { event.config.activeProvider.defaultModel }}).",
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(vaultStatusMessage = err.message ?: "Invalid LLM endpoint configuration.")
              }
            }
        }
      }

      is MainUiEvent.TestLlmConnection -> {
        if (_uiState.value.isTestingLlmConnection) return
        _uiState.update {
          it.copy(
            isTestingLlmConnection = true,
            vaultStatusMessage = "Testing LLM endpoint...",
            activeNotification = nextNotification("Testing LLM endpoint...", NotificationTone.INFO),
          )
        }
        viewModelScope.launch {
          llmClient
            .testConnection()
            .onSuccess { summary ->
              _uiState.update {
                it.copy(
                  isTestingLlmConnection = false,
                  vaultStatusMessage = summary,
                  activeNotification = nextNotification(summary, NotificationTone.SUCCESS),
                )
              }
            }
            .onFailure { err ->
              val msg = "LLM connection check failed: ${err.message ?: "Network error"}"
              _uiState.update {
                it.copy(
                  isTestingLlmConnection = false,
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.SelectConfigProvider -> {
        _uiState.update {
          it.copy(
            selectedProviderIdForConfig = event.providerId,
            revealedKeySecretsByAlias = emptyMap(),
            keyValidationMessage = null,
            keyValidationSuccess = null,
          )
        }
      }

      is MainUiEvent.OpenProviderDetail -> {
        if (_uiState.value.selectedProviderIdForConfig != event.providerId) {
          batchModelTestJob?.cancel()
        }
        _uiState.update {
          it.copy(
            selectedProviderIdForConfig = event.providerId,
            isProviderDetailOpen = true,
            revealedKeySecretsByAlias = emptyMap(),
            keyValidationMessage = null,
            keyValidationSuccess = null,
            isBatchTestingModels = false,
            testingModelIds = emptySet(),
          )
        }
      }

      is MainUiEvent.CloseProviderDetail -> {
        batchModelTestJob?.cancel()
        _uiState.update {
          it.copy(
            isProviderDetailOpen = false,
            revealedKeySecretsByAlias = emptyMap(),
            keyValidationMessage = null,
            keyValidationSuccess = null,
            isBatchTestingModels = false,
            testingModelIds = emptySet(),
          )
        }
      }

      is MainUiEvent.SetProviderViewMode -> {
        _uiState.update { it.copy(providerViewMode = event.mode) }
      }

      is MainUiEvent.AddProviderApiKey -> {
        if (rejectLockedKeyAction()) return
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
        viewModelScope.launch {
          val chars = event.apiKey.toCharArray()
          keyVaultRepository
            .addProviderApiKey(
              providerId = event.providerId,
              label = event.label,
              secretChars = chars,
            )
              .onSuccess { added ->
                val msg = "Added ${added.label} for ${provider.displayName} in Android Keystore."
                _uiState.update {
                  it.copy(
                    vaultStatusMessage = msg,
                    activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                    keyValidationMessage =
                      "Added ${added.label} (${added.maskedPreview ?: "BOUND"}) to ${provider.displayName}.",
                    keyValidationSuccess = true,
                  )
                }
                if (enableStartupAutoProbe) {
                  triggerAutoModelProbeSweep(providerFilterId = event.providerId, notify = false)
                }
              }
              .onFailure { err ->
                val msg = err.message ?: "Failed to add API key."
                _uiState.update {
                  it.copy(
                    keyValidationMessage = msg,
                    keyValidationSuccess = false,
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              }
          }
        }

        is MainUiEvent.RevokeProviderApiKey -> {
          if (rejectLockedKeyAction()) return
          viewModelScope.launch {
            keyVaultRepository
              .revokeProviderApiKey(event.providerId, event.alias)
              .onSuccess {
                val msg = "Revoked API key from Keystore vault."
                _uiState.update {
                  it.copy(
                    revealedKeySecretsByAlias = it.revealedKeySecretsByAlias - event.alias,
                    vaultStatusMessage = msg,
                    activeNotification = nextNotification(msg, NotificationTone.INFO),
                  )
                }
              }
              .onFailure { err ->
                val msg = err.message ?: "Failed to revoke API key."
                _uiState.update {
                  it.copy(
                    vaultStatusMessage = msg,
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              }
          }
        }

        is MainUiEvent.TestSavedProviderKey -> {
          val provider =
            _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
          _uiState.update { it.copy(testingKeyAliases = it.testingKeyAliases + event.alias) }
          viewModelScope.launch {
            val secret = keyVaultRepository.readSecret(event.alias).orEmpty()
            val res =
              if (secret.isBlank()) {
                Result.failure(IllegalStateException("Saved key could not be read from vault."))
              } else {
                llmClient.testProviderKey(
                  protocol = provider.protocol,
                  baseUrl = provider.baseUrl,
                  apiKey = secret,
                  fallbackModel = provider.defaultModel,
                )
              }
            val success = res.isSuccess
            val msg = res.getOrElse { it.message ?: "Validation failed." }
            keyVaultRepository.updateKeyTestStatus(event.providerId, event.alias, success, msg)
            _uiState.update {
              it.copy(
                testingKeyAliases = it.testingKeyAliases - event.alias,
                keyValidationMessage = msg,
                keyValidationSuccess = success,
                activeNotification =
                  nextNotification(
                    "${provider.displayName}: $msg",
                    if (success) NotificationTone.SUCCESS else NotificationTone.ERROR,
                  ),
              )
            }
          }
        }

        is MainUiEvent.TestAllProviderKeys -> {
          val provider =
            _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
          val keys = provider.apiKeys
          if (keys.isEmpty()) return
          _uiState.update {
            it.copy(
              testingKeyAliases = it.testingKeyAliases + keys.map { k -> k.alias },
              keyValidationMessage = "Testing ${keys.size} key(s) for ${provider.displayName}...",
              keyValidationSuccess = null,
            )
          }
          viewModelScope.launch {
            val gate = Semaphore(3)
            val results =
              coroutineScope {
                keys.map { entry ->
                  async {
                    gate.withPermit {
                      val secret = keyVaultRepository.readSecret(entry.alias).orEmpty()
                      val res =
                        if (secret.isBlank()) {
                          Result.failure(IllegalStateException("Empty key in vault."))
                        } else {
                          llmClient.testProviderKey(
                            protocol = provider.protocol,
                            baseUrl = provider.baseUrl,
                            apiKey = secret,
                            fallbackModel = provider.defaultModel,
                          )
                        }
                      val ok = res.isSuccess
                      val msg = res.getOrElse { it.message ?: "Failed" }
                      keyVaultRepository.updateKeyTestStatus(provider.providerId, entry.alias, ok, msg)
                      _uiState.update { it.copy(testingKeyAliases = it.testingKeyAliases - entry.alias) }
                      ok
                    }
                  }
                }.awaitAll()
              }
            val passedCount = results.count { it }
            val failedCount = results.size - passedCount
            val summaryMsg = "Tested ${results.size} key(s): $passedCount healthy, $failedCount failed."
            _uiState.update {
              it.copy(
                keyValidationMessage = summaryMsg,
                keyValidationSuccess = passedCount > 0 && failedCount == 0,
                activeNotification =
                  nextNotification(
                    summaryMsg,
                    if (passedCount > 0 && failedCount == 0) NotificationTone.SUCCESS else NotificationTone.ERROR,
                  ),
              )
            }
          }
        }

        is MainUiEvent.SetProviderKeyRoutingMode -> {
          viewModelScope.launch {
            keyVaultRepository.setProviderKeyRoutingMode(event.providerId, event.mode)
          }
        }

        is MainUiEvent.RevealProviderKey -> {
          if (rejectLockedKeyAction()) return
          viewModelScope.launch {
            val secret = keyVaultRepository.readSecret(event.alias)
            if (!secret.isNullOrBlank()) {
              _uiState.update {
                it.copy(revealedKeySecretsByAlias = it.revealedKeySecretsByAlias + (event.alias to secret))
              }
            } else {
              val msg = "Saved secret could not be located in Keystore vault."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
          }
        }

        is MainUiEvent.HideProviderKey -> {
          _uiState.update {
            it.copy(revealedKeySecretsByAlias = it.revealedKeySecretsByAlias - event.alias)
          }
        }

        is MainUiEvent.TestProviderKey -> {
          if (_uiState.value.isTestingProviderKey) return
          _uiState.update {
            it.copy(
              isTestingProviderKey = true,
              keyValidationMessage = "Validating API key...",
              keyValidationSuccess = null,
            )
          }
          viewModelScope.launch {
            val resolvedKey =
              event.apiKeyInput.trim().ifEmpty {
                event.existingAlias?.let { alias -> keyVaultRepository.readSecret(alias) }.orEmpty()
              }
            val matchedProvider =
              _uiState.value.providerConfigs.firstOrNull {
                (!event.existingAlias.isNullOrBlank() && it.keystoreAlias == event.existingAlias) ||
                  it.baseUrl.trimEnd('/').equals(event.baseUrl.trimEnd('/'), ignoreCase = true)
              }
            llmClient
              .testProviderKey(
                protocol = event.protocol,
                baseUrl = event.baseUrl,
                apiKey = resolvedKey,
                fallbackModel = event.fallbackModel,
                requiresApiKey = matchedProvider?.requiresApiKey ?: true,
              )
              .onSuccess { msg ->
                _uiState.update {
                  it.copy(
                    isTestingProviderKey = false,
                    keyValidationMessage = msg,
                    keyValidationSuccess = true,
                    activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                  )
                }
              }
              .onFailure { err ->
                val msg = err.message ?: "API key validation failed."
                _uiState.update {
                  it.copy(
                    isTestingProviderKey = false,
                    keyValidationMessage = msg,
                    keyValidationSuccess = false,
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              }
          }
        }

        is MainUiEvent.SaveProviderKey -> {
          if (rejectLockedKeyAction()) return
          val provider =
            _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
          viewModelScope.launch {
            val chars = event.apiKey.toCharArray()
            keyVaultRepository
              .storeKey(provider.keystoreAlias, chars)
              .onSuccess {
                val msg = "Saved ${provider.displayName} API key in Android Keystore. Ready models are auto-verifying."
                _uiState.update {
                  it.copy(
                    vaultStatusMessage = msg,
                    activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                    keyValidationMessage = "Key saved for ${provider.displayName}.",
                    keyValidationSuccess = true,
                  )
                }
                if (enableStartupAutoProbe) {
                  triggerAutoModelProbeSweep(providerFilterId = event.providerId, notify = false)
                }
              }
              .onFailure { err ->
                val msg = err.message ?: "Failed to save API key."
                _uiState.update {
                  it.copy(
                    keyValidationMessage = msg,
                    keyValidationSuccess = false,
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              }
          }
        }

      is MainUiEvent.SaveCustomProvider -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository
            .saveCustomProvider(
              providerId = event.providerId,
              displayName = event.displayName,
              baseUrl = event.baseUrl,
              protocol = event.protocol,
            )
            .onSuccess { saved ->
              val keyTrimmed = event.apiKey.trim()
              if (keyTrimmed.isNotEmpty()) {
                val storeRes =
                  if (saved.apiKeys.isEmpty()) {
                    keyVaultRepository.storeKey(saved.keystoreAlias, keyTrimmed.toCharArray())
                  } else {
                    keyVaultRepository
                      .addProviderApiKey(saved.providerId, "", keyTrimmed.toCharArray())
                      .map {}
                  }
                if (storeRes.isFailure) {
                  _uiState.update {
                    it.copy(
                      keyValidationMessage =
                        storeRes.exceptionOrNull()?.message ?: "Failed to store key.",
                      keyValidationSuccess = false,
                    )
                  }
                  return@onSuccess
                }
              }
              val savedMsg = "Saved custom provider '${saved.displayName}'."
              _uiState.update {
                it.copy(
                  selectedProviderIdForConfig = saved.providerId,
                  isProviderDetailOpen = true,
                  vaultStatusMessage = savedMsg,
                  activeNotification = nextNotification(savedMsg, NotificationTone.SUCCESS),
                  keyValidationMessage = "Saved ${saved.displayName}.",
                  keyValidationSuccess = true,
                )
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Invalid custom provider configuration."
              _uiState.update {
                it.copy(
                  keyValidationMessage = msg,
                  keyValidationSuccess = false,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.DeleteCustomProvider -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository
            .deleteCustomProvider(event.providerId)
            .onSuccess {
              val msg = "Deleted custom provider."
              _uiState.update {
                it.copy(
                  selectedProviderIdForConfig = "openai",
                  isProviderDetailOpen = false,
                  revealedKeySecretsByAlias = emptyMap(),
                  keyValidationMessage = null,
                  keyValidationSuccess = null,
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.INFO),
                )
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to delete custom provider."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.FetchProviderModels -> {
        if (_uiState.value.isFetchingModels) return
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
        _uiState.update { it.copy(isFetchingModels = true) }
        viewModelScope.launch {
          llmClient
            .fetchProviderModels(provider)
            .onSuccess { models ->
              keyVaultRepository.updateProviderFetchedModels(provider.providerId, models)
              val msg = "Fetched ${models.size} model(s) from ${provider.displayName}. Select preferred models and save."
              _uiState.update {
                it.copy(
                  isFetchingModels = false,
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                )
              }
              if (enableStartupAutoProbe) {
                triggerAutoModelProbeSweep(providerFilterId = provider.providerId, notify = false)
              }
            }
            .onFailure { err ->
              val msg = "Fetch models failed (${provider.displayName}): ${err.message ?: "Network error"}"
              _uiState.update {
                it.copy(
                  isFetchingModels = false,
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.TestSingleModel -> {
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
        _uiState.update { it.copy(testingModelIds = it.testingModelIds + event.modelId) }
        viewModelScope.launch {
          keyVaultRepository.updateModelProbeResult(
            providerId = provider.providerId,
            modelId = event.modelId,
            status = ModelTestStatus.TESTING,
            message = "Sending verification message...",
          )
          llmClient
            .testSingleModel(provider, event.modelId)
            .onSuccess { summary ->
              val parsedLatency = parseLatencyMillis(summary)
              keyVaultRepository.updateModelProbeResult(
                providerId = provider.providerId,
                modelId = event.modelId,
                status = ModelTestStatus.PASSED,
                message = summary,
                latencyMs = parsedLatency,
              )
              _uiState.update {
                it.copy(
                  testingModelIds = it.testingModelIds - event.modelId,
                  activeNotification = nextNotification(summary, NotificationTone.SUCCESS),
                )
              }
            }
            .onFailure { err ->
              val errMsg = err.message ?: "Verification message failed"
              keyVaultRepository.updateModelProbeResult(
                providerId = provider.providerId,
                modelId = event.modelId,
                status = ModelTestStatus.FAILED,
                message = errMsg,
              )
              _uiState.update {
                it.copy(
                  testingModelIds = it.testingModelIds - event.modelId,
                  activeNotification = nextNotification("${event.modelId}: $errMsg", NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.TestAllProviderModels -> {
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return
        val targets = event.modelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targets.isEmpty()) return

        batchModelTestJob?.cancel()
        _uiState.update {
          it.copy(
            isBatchTestingModels = true,
            testingModelIds = it.testingModelIds + targets,
          )
        }
        batchModelTestJob =
          viewModelScope.launch {
            try {
              val gate = Semaphore(3)
              val outcomes =
                coroutineScope {
                  targets.map { modelId ->
                    async {
                      gate.withPermit {
                        keyVaultRepository.updateModelProbeResult(
                          providerId = provider.providerId,
                          modelId = modelId,
                          status = ModelTestStatus.TESTING,
                          message = "Sending verification message...",
                        )
                        val res = llmClient.testSingleModel(provider, modelId)
                        res
                          .onSuccess { summary ->
                            keyVaultRepository.updateModelProbeResult(
                              providerId = provider.providerId,
                              modelId = modelId,
                              status = ModelTestStatus.PASSED,
                              message = summary,
                              latencyMs = parseLatencyMillis(summary),
                            )
                          }
                          .onFailure { err ->
                            keyVaultRepository.updateModelProbeResult(
                              providerId = provider.providerId,
                              modelId = modelId,
                              status = ModelTestStatus.FAILED,
                              message = err.message ?: "Verification message failed",
                            )
                          }
                        _uiState.update { it.copy(testingModelIds = it.testingModelIds - modelId) }
                        res.isSuccess
                      }
                    }
                  }.awaitAll()
                }
              val passed = outcomes.count { it }
              val failed = outcomes.size - passed
              val summaryMsg =
                "Tested ${outcomes.size} model(s) on ${provider.displayName}: $passed active, $failed failed."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = summaryMsg,
                  activeNotification =
                    nextNotification(
                      summaryMsg,
                      if (passed > 0 && failed == 0) NotificationTone.SUCCESS else if (passed == 0) NotificationTone.ERROR else NotificationTone.INFO,
                    ),
                )
              }
            } finally {
              _uiState.update {
                it.copy(
                  isBatchTestingModels = false,
                  testingModelIds = it.testingModelIds - targets.toSet(),
                )
              }
            }
          }
      }

      is MainUiEvent.StopBatchModelTesting -> {
        batchModelTestJob?.cancel()
        batchModelTestJob = null
        _uiState.update {
          it.copy(
            isBatchTestingModels = false,
            testingModelIds = emptySet(),
          )
        }
      }

      is MainUiEvent.SaveProviderEnabledModels -> {
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId }
        viewModelScope.launch {
          keyVaultRepository
            .updateProviderEnabledModels(event.providerId, event.enabledModelIds)
            .onSuccess {
              val msg =
                "Enabled ${event.enabledModelIds.size} model(s) for ${provider?.displayName ?: event.providerId} in chat selector."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                )
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to save enabled models."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.AddManualProviderModel -> {
        val provider =
          _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId }
        viewModelScope.launch {
          keyVaultRepository
            .addManualProviderModel(event.providerId, event.modelId, event.displayName)
            .onSuccess { added ->
              val msg =
                "Added '${added.id}' to ${provider?.displayName ?: event.providerId}."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                )
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to add manual model."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

      is MainUiEvent.RemoveManualProviderModel -> {
        viewModelScope.launch {
          keyVaultRepository
            .removeManualProviderModel(event.providerId, event.modelId)
            .onSuccess {
              val msg = "Removed model '${event.modelId}'."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.INFO),
                )
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to remove model."
              _uiState.update {
                it.copy(
                  vaultStatusMessage = msg,
                  activeNotification = nextNotification(msg, NotificationTone.ERROR),
                )
              }
            }
        }
      }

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

      is MainUiEvent.SelectChatModel -> {
        viewModelScope.launch {
          keyVaultRepository.setChatModelSelection(event.selection)
        }
      }

      is MainUiEvent.PingAllReadyModels -> {
        triggerAutoModelProbeSweep(
          alwaysFreeOnly = event.alwaysFreeOnly,
          forceAll = event.forceAll,
          notify = true,
        )
      }

      is MainUiEvent.SwitchToFastestFreeModel -> {
        viewModelScope.launch {
          val providers = _uiState.value.providerConfigs
          val target =
            autoProbeCoordinator.findFastestReadyTarget(
              providers = providers,
              alwaysFreeOnly = event.alwaysFreeOnly,
            )
          if (target == null) {
            val msg = "No ready free model found. Add a key or tap Ping Free Models."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.INFO))
            }
          } else {
            val (provider, modelId) = target
            keyVaultRepository.setChatModelSelection(
              com.shellpilot.app.domain.model.ChatModelSelection.SpecificModel(
                providerId = provider.providerId,
                providerName = provider.displayName,
                modelId = modelId,
              )
            )
            if (event.alwaysFreeOnly) {
              hasUserModifiedRoutingPreference = true
              _uiState.update { it.copy(routingPreference = RoutingPreference.ALWAYS_FREE) }
              userPreferencesRepository.setRoutingPreference(RoutingPreference.ALWAYS_FREE)
            }
            val msg = "Switched to fastest free model: ${provider.displayName} · $modelId"
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
            }
          }
        }
      }

      is MainUiEvent.SelectSandboxConfigProvider -> {
        _uiState.update {
          it.copy(
            selectedSandboxProviderIdForConfig = event.providerId,
            sandboxValidationMessage = null,
            sandboxValidationSuccess = null,
          )
        }
      }

      is MainUiEvent.TestSandboxProviderConnection -> {
        if (_uiState.value.isTestingSandboxConnection) return
        _uiState.update {
          it.copy(
            isTestingSandboxConnection = true,
            sandboxValidationMessage = "Testing sandbox connection...",
            sandboxValidationSuccess = null,
          )
        }
        viewModelScope.launch {
          val isCustom = event.providerId == CUSTOM_SANDBOX_SELECTION_ID
          val config =
            if (isCustom) {
              SavedSandboxProviderConfig(
                providerId = CUSTOM_SANDBOX_SELECTION_ID,
                displayName = event.customName.trim().ifBlank { "Custom Sandbox" },
                slug = "custom",
                subtitle = "Custom Sandbox Endpoint",
                adapterKind = SandboxAdapterKind.CUSTOM_REST,
                authScheme = SandboxAuthScheme.BEARER,
                baseUrl = event.customBaseUrl.trim().trimEnd('/'),
                testEndpointPath = "/health",
                keystoreAlias = "byok_custom_sbx_temp",
                isCustom = true,
              )
            } else {
              _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId }
            }

          if (config == null) {
            _uiState.update {
              it.copy(
                isTestingSandboxConnection = false,
                sandboxValidationMessage = "Unknown sandbox provider selected.",
                sandboxValidationSuccess = false,
              )
            }
            return@launch
          }

          if (config.isLocalFallback) {
            val isReady = sandboxTransport.isLocalProotReady()
            _uiState.update {
              it.copy(
                isTestingSandboxConnection = false,
                sandboxValidationMessage =
                  if (isReady) {
                    "Ubuntu / PRoot is ready for local command execution."
                  } else {
                    "Ubuntu / PRoot is not ready. Open Runtime to install or repair the Linux environment."
                  },
                sandboxValidationSuccess = isReady,
              )
            }
            return@launch
          }

          sandboxProviderClient
            .testSandboxConnection(
              provider = config,
              primaryKeyInput = event.primaryKeyInput,
              secondaryKeyInput = event.secondaryKeyInput,
              customBaseUrlOverride =
                if (config.isCustom && event.customBaseUrl.isNotBlank()) event.customBaseUrl.trim()
                else null,
            )
            .onSuccess { msg ->
              _uiState.update {
                it.copy(
                  isTestingSandboxConnection = false,
                  sandboxValidationMessage = msg,
                  sandboxValidationSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  isTestingSandboxConnection = false,
                  sandboxValidationMessage = err.message ?: "Sandbox connection test failed.",
                  sandboxValidationSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.SaveAndActivatePreconfiguredSandbox -> {
        if ((event.primaryKey.isNotBlank() || event.secondaryKey.isNotBlank()) &&
          rejectLockedKeyAction()
        ) {
          return
        }
        val provider =
          _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId } ?: return
        viewModelScope.launch {
          val primaryRes =
            if (event.primaryKey.isNotBlank()) {
              keyVaultRepository.storeKey(provider.keystoreAlias, event.primaryKey.toCharArray())
            } else {
              Result.success(Unit)
            }
          if (primaryRes.isFailure) {
            _uiState.update {
              it.copy(
                sandboxValidationMessage =
                  primaryRes.exceptionOrNull()?.message ?: "Failed to store sandbox key.",
                sandboxValidationSuccess = false,
              )
            }
            return@launch
          }
          val secAlias = provider.secondaryKeystoreAlias
          if (provider.requiresSecondarySecret && secAlias != null && event.secondaryKey.isNotBlank()) {
            val secRes = keyVaultRepository.storeKey(secAlias, event.secondaryKey.toCharArray())
            if (secRes.isFailure) {
              _uiState.update {
                it.copy(
                  sandboxValidationMessage =
                    secRes.exceptionOrNull()?.message ?: "Failed to store secondary secret.",
                  sandboxValidationSuccess = false,
                )
              }
              return@launch
            }
          }
          keyVaultRepository
            .setActiveSandboxProvider(provider.providerId)
            .onSuccess {
              _uiState.update {
                it.copy(
                  sandboxValidationMessage = "Saved & activated ${provider.displayName}.",
                  sandboxValidationSuccess = true,
                  vaultStatusMessage =
                    "Active sandbox set to ${provider.displayName} (${provider.endpointTargetLabel}).",
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  sandboxValidationMessage = err.message ?: "Failed to activate sandbox.",
                  sandboxValidationSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.SaveAndActivateCustomSandbox -> {
        if (event.apiKey.isNotBlank() && rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository
            .saveCustomSandboxProvider(
              providerId = event.providerId,
              displayName = event.displayName,
              baseUrl = event.baseUrl,
            )
            .onSuccess { saved ->
              val keyTrimmed = event.apiKey.trim()
              if (keyTrimmed.isNotEmpty()) {
                val storeRes =
                  keyVaultRepository.storeKey(saved.keystoreAlias, keyTrimmed.toCharArray())
                if (storeRes.isFailure) {
                  _uiState.update {
                    it.copy(
                      sandboxValidationMessage =
                        storeRes.exceptionOrNull()?.message ?: "Failed to store sandbox key.",
                      sandboxValidationSuccess = false,
                    )
                  }
                  return@onSuccess
                }
              }
              keyVaultRepository
                .setActiveSandboxProvider(saved.providerId)
                .onSuccess {
                  _uiState.update {
                    it.copy(
                      selectedSandboxProviderIdForConfig = saved.providerId,
                      sandboxValidationMessage = "Saved & activated ${saved.displayName}.",
                      sandboxValidationSuccess = true,
                      vaultStatusMessage = "Active sandbox set to ${saved.displayName}.",
                    )
                  }
                }
                .onFailure { err ->
                  _uiState.update {
                    it.copy(
                      selectedSandboxProviderIdForConfig = saved.providerId,
                      sandboxValidationMessage = err.message ?: "Saved custom sandbox; add API key to activate.",
                      sandboxValidationSuccess = false,
                    )
                  }
                }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  sandboxValidationMessage = err.message ?: "Invalid custom sandbox configuration.",
                  sandboxValidationSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.ActivateSandboxProvider -> {
        viewModelScope.launch {
          keyVaultRepository
            .setActiveSandboxProvider(event.providerId)
            .onSuccess {
              val active =
                _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId }
              _uiState.update {
                it.copy(
                  vaultStatusMessage =
                    "Active sandbox switched to ${active?.displayName ?: event.providerId}.",
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(vaultStatusMessage = err.message ?: "Unable to activate sandbox.")
              }
            }
        }
      }

      is MainUiEvent.RevokeSandboxProviderKey -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository.revokeKey(event.provider.keystoreAlias)
          event.provider.secondaryKeystoreAlias?.let { keyVaultRepository.revokeKey(it) }
          _uiState.update {
            it.copy(
              sandboxValidationMessage = "Revoked credentials for ${event.provider.displayName}.",
              sandboxValidationSuccess = null,
              vaultStatusMessage = "Revoked credentials for ${event.provider.displayName}.",
            )
          }
        }
      }

      is MainUiEvent.DeleteCustomSandboxProvider -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository
            .deleteCustomSandboxProvider(event.providerId)
            .onSuccess {
              _uiState.update {
                it.copy(
                  selectedSandboxProviderIdForConfig = "e2b",
                  sandboxValidationMessage = null,
                  sandboxValidationSuccess = null,
                  vaultStatusMessage = "Deleted custom sandbox provider.",
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(vaultStatusMessage = err.message ?: "Failed to delete custom sandbox.")
              }
            }
        }
      }

      is MainUiEvent.SetBiometricLockEnabled -> {
        if (!event.enabled && rejectLockedKeyAction()) return
        viewModelScope.launch {
          keyVaultRepository.setBiometricLockEnabled(event.enabled)
        }
      }

      is MainUiEvent.SetVaultUnlocked -> {
        _uiState.update {
          it.copy(
            isVaultUnlocked = event.unlocked,
            revealedKeySecretsByAlias =
              if (event.unlocked) it.revealedKeySecretsByAlias else emptyMap(),
          )
        }
        keyVaultRepository.setVaultUnlocked(event.unlocked)
      }

      is MainUiEvent.SetVaultStatusMessage -> {
        _uiState.update {
          it.copy(
            vaultStatusMessage = event.message,
            activeNotification = nextNotification(event.message, NotificationTone.INFO),
          )
        }
      }

      is MainUiEvent.StartOpenRouterSignIn -> {
        if (rejectLockedKeyAction()) return
        try {
          val authorizationUrl = openRouterOAuthPkce.beginAuthorization()
          _uiState.update {
            it.copy(
              openRouterAuthorizationUrl = authorizationUrl,
              vaultStatusMessage = null,
            )
          }
        } catch (error: Exception) {
          val msg = "Could not start OpenRouter sign-in: ${error.message ?: "Unexpected error"}"
          _uiState.update {
            it.copy(
              openRouterAuthorizationUrl = null,
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
        }
      }

      is MainUiEvent.ClearOpenRouterAuthorizationUrl -> {
        _uiState.update { it.copy(openRouterAuthorizationUrl = null) }
      }

      is MainUiEvent.OpenRouterOAuthCallback -> {
        if (rejectLockedKeyAction()) return
        _uiState.update { it.copy(isOpenRouterConnecting = true) }
        viewModelScope.launch {
          try {
            val apiKey =
              openRouterOAuthPkce.exchangeCallback(Uri.parse(event.callbackUri))
            keyVaultRepository
              .addProviderApiKey(
                providerId = "openrouter",
                label = OPENROUTER_OAUTH_KEY_LABEL,
                secretChars = apiKey.toCharArray(),
              )
              .getOrThrow()
            val msg = "OpenRouter connected. The account key is stored on this device."
            _uiState.update {
              it.copy(
                isOpenRouterConnecting = false,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            val msg = "OpenRouter sign-in failed: ${error.message ?: "Unexpected error"}"
            _uiState.update {
              it.copy(
                isOpenRouterConnecting = false,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
        }
      }

      is MainUiEvent.DisconnectOpenRouter -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          try {
            val provider =
              keyVaultRepository.observeProviderConfigs().value
                .firstOrNull { it.providerId == "openrouter" }
            provider?.apiKeys
              ?.filter { it.label == OPENROUTER_OAUTH_KEY_LABEL }
              ?.forEach { key ->
                keyVaultRepository.revokeProviderApiKey("openrouter", key.alias).getOrThrow()
              }
            _uiState.update {
              it.copy(vaultStatusMessage = "OpenRouter sign-in key removed from this device.")
            }
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            _uiState.update {
              it.copy(
                vaultStatusMessage =
                  "Could not remove the OpenRouter key: ${error.message ?: "Unexpected error"}",
              )
            }
          }
        }
      }

      is MainUiEvent.SignInWithGitHub -> {
        gitHubAuthPort.signInWithGitHub()
      }

      is MainUiEvent.CancelGitHubSignIn -> {
        gitHubAuthPort.cancelSignIn()
      }

      is MainUiEvent.SignOutGitHub -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          gitHubAuthPort.signOut()
          _uiState.update {
            it.copy(
              gitHubRepos = emptyList(),
              vaultStatusMessage = "Signed out of GitHub and revoked OAuth token.",
            )
          }
        }
      }

      is MainUiEvent.RefreshGitHubRepos -> {
        viewModelScope.launch { refreshGitHubReposInternal() }
      }

      is MainUiEvent.SetGitRepoSheetOpen -> {
        _uiState.update { it.copy(isGitRepoSheetOpen = event.open) }
        if (event.open && _uiState.value.gitHubRepos.isEmpty()) {
          viewModelScope.launch { refreshGitHubReposInternal() }
        }
      }

      is MainUiEvent.PullGitHubRepo -> {
        val projectId = _uiState.value.activeProject.id
        _uiState.update {
          it.copy(
            isGitRepoSheetOpen = false,
            gitSyncState = it.gitSyncState.copy(isSyncing = true),
          )
        }
        viewModelScope.launch {
          gitSyncPort
            .pullRepositoryIntoWorkspace(projectId, event.repoFullName, event.branch)
            .onSuccess { fileCount ->
              refreshGitStatusInternal(projectId)
              livePreviewManager.onWorkspaceFilesChangedAsync(
                _uiState.value.activeProject,
                listOf(event.repoFullName),
              )
              _uiState.update {
                it.copy(
                  gitSyncState = it.gitSyncState.copy(isSyncing = false),
                  vaultStatusMessage = "Pulled $fileCount files from ${event.repoFullName}@${event.branch}.",
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  gitSyncState = it.gitSyncState.copy(isSyncing = false),
                  vaultStatusMessage = "GitHub pull failed: ${err.message}",
                )
              }
            }
        }
      }

      is MainUiEvent.RefreshGitStatus -> {
        viewModelScope.launch { refreshGitStatusInternal(_uiState.value.activeProject.id) }
      }

      is MainUiEvent.RequestGitPushApproval -> {
        val state = _uiState.value
        val boundRepo = state.gitSyncState.boundRepoFullName
        if (boundRepo.isNullOrBlank()) {
          _uiState.update {
            it.copy(vaultStatusMessage = "Pull/bind a GitHub repository before pushing changes.")
          }
          return
        }
        val changed = (state.gitSyncState.modifiedFiles + state.gitSyncState.addedFiles).distinct()
        val gitPushCall =
          AgentToolCall.GitSync(
            id = "git-push-${System.currentTimeMillis()}",
            action = GitSyncAction.PUSH,
            repoFullName = boundRepo,
            branch = state.gitSyncState.branch,
            commitMessage = event.commitMessage.ifBlank { "Update ${state.activeProject.name} via ShellPilot" },
            changedFiles = changed,
            diffSummary = "${changed.size} file(s) staged for commit & push to $boundRepo@${state.gitSyncState.branch}",
          )
        orchestrator.requestHitlToolExecution(state.activeProject, gitPushCall)
      }

      is MainUiEvent.SetBranchPrSheetOpen -> {
        _uiState.update { it.copy(isBranchPrSheetOpen = event.open) }
        if (event.open && _uiState.value.gitSyncState.boundRepoFullName != null) {
          viewModelScope.launch { refreshBranchesAndPullsInternal() }
        }
      }

      is MainUiEvent.RefreshBranchesAndPulls -> {
        viewModelScope.launch { refreshBranchesAndPullsInternal() }
      }

      is MainUiEvent.CreateGitBranch -> {
        viewModelScope.launch {
          val repo = _uiState.value.gitSyncState.boundRepoFullName
          if (repo.isNullOrBlank()) {
            _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
            return@launch
          }
          _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isLoadingBranches = true)) }
          gitSyncPort.createBranch(repo, event.newBranchName, event.sourceBranch)
            .onSuccess { branch ->
              _uiState.update { it.copy(vaultStatusMessage = "Branch '${branch.name}' created.") }
              refreshBranchesAndPullsInternal()
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  gitSyncState = it.gitSyncState.copy(isLoadingBranches = false),
                  vaultStatusMessage = "Create branch failed: ${err.message}",
                )
              }
            }
        }
      }

      is MainUiEvent.SwitchGitBranch -> {
        val projectId = _uiState.value.activeProject.id
        val repo = _uiState.value.gitSyncState.boundRepoFullName
        if (repo.isNullOrBlank()) {
          _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
          return
        }
        _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isSyncing = true)) }
        viewModelScope.launch {
          gitSyncPort.pullRepositoryIntoWorkspace(projectId, repo, event.targetBranch)
            .onSuccess { fileCount ->
              _uiState.update { current ->
                current.copy(
                  activeProject = current.activeProject.copy(branch = event.targetBranch),
                  gitSyncState = current.gitSyncState.copy(
                    isSyncing = false,
                    branch = event.targetBranch,
                  ),
                  vaultStatusMessage = "Switched to branch '${event.targetBranch}' ($fileCount files loaded).",
                )
              }
              refreshGitStatusInternal(projectId)
              refreshBranchesAndPullsInternal()
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  gitSyncState = it.gitSyncState.copy(isSyncing = false),
                  vaultStatusMessage = "Switch branch failed: ${err.message}",
                )
              }
            }
        }
      }

      is MainUiEvent.CreateGitPullRequest -> {
        viewModelScope.launch {
          val repo = _uiState.value.gitSyncState.boundRepoFullName
          if (repo.isNullOrBlank()) {
            _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
            return@launch
          }
          _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isLoadingPulls = true)) }
          gitSyncPort.createPullRequest(
            repoFullName = repo,
            title = event.title,
            body = event.body,
            headBranch = event.headBranch,
            baseBranch = event.baseBranch,
            isDraft = event.isDraft,
          )
            .onSuccess { pr ->
              _uiState.update {
                it.copy(
                  vaultStatusMessage = "Opened Pull Request #${pr.number}: ${pr.title}",
                  lastAiPrDraft = null,
                )
              }
              refreshBranchesAndPullsInternal()
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  gitSyncState = it.gitSyncState.copy(isLoadingPulls = false),
                  vaultStatusMessage = "Create PR failed: ${err.message}",
                )
              }
            }
        }
      }

      is MainUiEvent.DraftPrWithAi -> {
        viewModelScope.launch {
          draftPrWithAiInternal(event.headBranch, event.baseBranch)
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
          viewModelScope.launch { refreshSandboxUsageInternal(fetchRemote = false) }
        }
        if (event.section == SettingsSection.CLI_PROVIDERS) {
          viewModelScope.launch { refreshCliProvidersInternal() }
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
          viewModelScope.launch { refreshSandboxUsageInternal(fetchRemote = false) }
        }
        if (event.section == SettingsSection.CLI_PROVIDERS) {
          viewModelScope.launch { refreshCliProvidersInternal() }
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
        viewModelScope.launch {
          userPreferencesRepository.setThemeMode(event.mode)
          userPreferencesRepository.setThemeId(persistedThemeId)
        }
      }

      is MainUiEvent.SetAccentPreset -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(accentPreset = event.preset) }
        viewModelScope.launch { userPreferencesRepository.setAccentPreset(event.preset) }
      }

      is MainUiEvent.SetFontScale -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(fontScale = event.scale) }
        viewModelScope.launch { userPreferencesRepository.setFontScale(event.scale) }
      }

      is MainUiEvent.SetChatBubbleStyle -> {
        hasUserModifiedAppearance = true
        _uiState.update { it.copy(chatBubbleStyle = event.style) }
        viewModelScope.launch { userPreferencesRepository.setChatBubbleStyle(event.style) }
      }

      is MainUiEvent.UpdateAccountProfile -> {
        hasUserModifiedAccount = true
        _uiState.update {
          it.copy(
            accountProfile = event.profile,
            vaultStatusMessage = "Saved operator profile.",
          )
        }
        viewModelScope.launch { userPreferencesRepository.setAccountProfile(event.profile) }
      }

      is MainUiEvent.StartNewChat -> {
        hasUserSelectedProject = true
        viewModelScope.launch {
          startupReady.await()
          val project = _uiState.value.activeProject
          workspaceRepository
            .createChat(project.id, project.name)
            .onSuccess { chat ->
              _uiState.update {
                it.copy(
                  activeTab = WorkspaceTab.AGENT,
                  isSettingsOpen = false,
                  isPreviewViewerOpen = false,
                  chats = listOf(chat) + it.chats.filterNot { existing -> existing.id == chat.id },
                )
              }
              switchToChat(chat.id)
            }
            .onFailure { err ->
              _uiState.update { it.copy(fileActionError = err.message) }
            }
        }
      }

      is MainUiEvent.DisconnectActiveSandbox -> {
        livePreviewManager.stopPreviewAsync("Disconnected active sandbox")
        viewModelScope.launch {
          sandboxTransport.disconnect()
          keyVaultRepository.setActiveSandboxProvider("docker_local")
          _uiState.update {
            it.copy(
              isPreviewViewerOpen = false,
              sandboxEndpointUrl = "",
              sandboxValidationMessage = "Disconnected active sandbox.",
              sandboxValidationSuccess = null,
              vaultStatusMessage = "Disconnected active sandbox environment.",
            )
          }
          refreshSandboxUsageInternal(fetchRemote = false)
        }
      }

      is MainUiEvent.RefreshSandboxUsage -> {
        viewModelScope.launch { refreshSandboxUsageInternal(fetchRemote = true) }
      }

      is MainUiEvent.ConnectExternalTool -> {
        if (event.tokenInput.isNotBlank() && rejectLockedKeyAction()) return
        val connectorType = event.type
        updateConnectorState(connectorType) {
          it.copy(
            isVerifying = true,
            statusMessage = "Connecting ${connectorType.displayName}...",
            verificationSuccess = null,
          )
        }
        viewModelScope.launch {
          val cleanInput = event.tokenInput.trim()
          if (cleanInput.isNotEmpty()) {
            val storeRes =
              keyVaultRepository.storeKey(connectorType.keystoreAlias, cleanInput.toCharArray())
            if (storeRes.isFailure) {
              val msg = storeRes.exceptionOrNull()?.message ?: "Failed to store token."
              updateConnectorState(connectorType) {
                it.copy(
                  isVerifying = false,
                  statusMessage = msg,
                  verificationSuccess = false,
                )
              }
              return@launch
            }
          }

          externalConnectorClient
            .connectAndVerify(
              type = connectorType,
              tokenInput = cleanInput,
              preferredTeamId =
                if (connectorType == ExternalConnectorType.VERCEL) {
                  _uiState.value.externalConnectors
                    .firstOrNull { it.type == ExternalConnectorType.VERCEL }
                    ?.selectedTeamId
                } else {
                  null
                },
            )
            .onSuccess { verified ->
              val latestMasked =
                _uiState.value.keySlots
                  .firstOrNull { it.alias == connectorType.keystoreAlias }
                  ?.maskedPreview
              updateConnectorState(connectorType) { existing ->
                verified.copy(
                  maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
                  lastDeployUrl = existing.lastDeployUrl,
                )
              }
              _uiState.update { it.copy(vaultStatusMessage = verified.statusMessage) }
            }
            .onFailure { err ->
              updateConnectorState(connectorType) {
                it.copy(
                  isVerifying = false,
                  statusMessage = err.message ?: "Connection failed.",
                  verificationSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.DisconnectExternalTool -> {
        if (rejectLockedKeyAction()) return
        val connectorType = event.type
        viewModelScope.launch {
          keyVaultRepository.revokeKey(connectorType.keystoreAlias)
          updateConnectorState(connectorType) {
            ExternalConnectorState(
              type = connectorType,
              isConfigured = false,
              statusMessage = "Disconnected ${connectorType.displayName} and revoked token.",
              verificationSuccess = null,
            )
          }
          _uiState.update {
            it.copy(vaultStatusMessage = "Disconnected ${connectorType.displayName}.")
          }
        }
      }

      is MainUiEvent.StartVercelOAuthSignIn -> {
        if (rejectLockedKeyAction()) return
        val backendUrl = effectiveBackendUrl()
        if (backendUrl.isBlank() || !_uiState.value.backendCapabilities.oauthEnabled) {
          val msg =
            "Vercel OAuth is not configured on this backend. Create a personal token on vercel.com/account/tokens and connect it directly."
          updateConnectorState(ExternalConnectorType.VERCEL) {
            it.copy(statusMessage = msg, verificationSuccess = false)
          }
          _uiState.update {
            it.copy(
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.INFO),
            )
          }
          return
        }
        try {
          val authUrl = vercelOAuthPkce.beginAuthorization(backendUrl)
          _uiState.update { it.copy(pendingVercelOAuthUrl = authUrl) }
        } catch (error: Exception) {
          val msg = "Could not start Vercel OAuth: ${error.message ?: "Unexpected error"}"
          updateConnectorState(ExternalConnectorType.VERCEL) {
            it.copy(statusMessage = msg, verificationSuccess = false)
          }
        }
      }

      is MainUiEvent.ClearVercelOAuthUrl -> {
        _uiState.update { it.copy(pendingVercelOAuthUrl = null) }
      }

      is MainUiEvent.VercelOAuthCallback -> {
        if (rejectLockedKeyAction()) return
        updateConnectorState(ExternalConnectorType.VERCEL) {
          it.copy(
            isVerifying = true,
            statusMessage = "Completing Vercel OAuth sign-in...",
            verificationSuccess = null,
          )
        }
        viewModelScope.launch {
          try {
            val tokenResp = vercelOAuthPkce.exchangeCallback(Uri.parse(event.callbackUri))
            keyVaultRepository
              .storeKey(
                ExternalConnectorType.VERCEL.keystoreAlias,
                tokenResp.accessToken.toCharArray(),
              )
              .getOrThrow()
            val verified =
              externalConnectorClient
                .connectAndVerify(
                  type = ExternalConnectorType.VERCEL,
                  tokenInput = tokenResp.accessToken,
                  preferredTeamId = tokenResp.teamId,
                  authMode = "oauth",
                )
                .getOrThrow()
            val latestMasked =
              _uiState.value.keySlots
                .firstOrNull { it.alias == ExternalConnectorType.VERCEL.keystoreAlias }
                ?.maskedPreview
            updateConnectorState(ExternalConnectorType.VERCEL) { existing ->
              verified.copy(
                maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
                lastDeployUrl = existing.lastDeployUrl,
              )
            }
            _uiState.update {
              it.copy(
                vaultStatusMessage = verified.statusMessage,
                activeNotification = nextNotification(verified.statusMessage, NotificationTone.SUCCESS),
              )
            }
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            val msg = "Vercel OAuth failed: ${error.message ?: "Unexpected error"}"
            updateConnectorState(ExternalConnectorType.VERCEL) {
              it.copy(isVerifying = false, statusMessage = msg, verificationSuccess = false)
            }
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
        }
      }

      is MainUiEvent.SelectVercelTeam -> {
        val currentVercel =
          _uiState.value.externalConnectors.firstOrNull { it.type == ExternalConnectorType.VERCEL }
        if (currentVercel == null || !currentVercel.isConfigured) return
        updateConnectorState(ExternalConnectorType.VERCEL) {
          it.copy(
            isVerifying = true,
            selectedTeamId = event.teamId,
            statusMessage = "Switching Vercel account scope...",
            verificationSuccess = null,
          )
        }
        viewModelScope.launch {
          externalConnectorClient
            .connectAndVerify(
              type = ExternalConnectorType.VERCEL,
              preferredTeamId = event.teamId,
              authMode = currentVercel.authMode,
            )
            .onSuccess { verified ->
              val latestMasked =
                _uiState.value.keySlots
                  .firstOrNull { it.alias == ExternalConnectorType.VERCEL.keystoreAlias }
                  ?.maskedPreview
              updateConnectorState(ExternalConnectorType.VERCEL) { existing ->
                verified.copy(
                  maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
                  lastDeployUrl = existing.lastDeployUrl,
                )
              }
            }
            .onFailure { err ->
              updateConnectorState(ExternalConnectorType.VERCEL) {
                it.copy(
                  isVerifying = false,
                  statusMessage = err.message ?: "Could not switch Vercel scope.",
                  verificationSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.SetSharedBackendUrl -> {
        val raw = event.url.trim().trimEnd('/')
        if (raw.isNotEmpty() && backendClient.normalizeValidBaseUrl(raw) == null) {
          val msg = "Backend URL must start with https:// (or http://localhost for testing)."
          _uiState.update {
            it.copy(
              backendSyncStatus = msg,
              backendHealthPing = null,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
          return
        }
        _uiState.update { it.copy(sharedBackendUrl = raw, backendHealthPing = null) }
        val normalized = managedAiProxyClient.resetForUrlChange(effectiveBackendUrl(raw))
        viewModelScope.launch {
          userPreferencesRepository.setSharedBackendUrl(raw)
          if (normalized.isNotBlank()) {
            syncSharedBackendInternal(normalized, silent = false)
          } else {
            _uiState.update {
              it.copy(
                backendCapabilities = BackendCapabilities(),
                backendSyncStatus = "Cleared custom backend URL; using on-device defaults.",
              )
            }
          }
        }
      }

      is MainUiEvent.SyncSharedBackend -> {
        val effective = effectiveBackendUrl()
        if (effective.isBlank()) {
          _uiState.update {
            it.copy(
              backendSyncStatus =
                "No Vercel backend URL configured yet. Keyless AI still works directly from this device.",
            )
          }
          return
        }
        viewModelScope.launch {
          syncSharedBackendInternal(effective, silent = false)
        }
      }

      is MainUiEvent.TestSharedBackendConnection -> {
        val rawTarget = event.urlOverride.trim().trimEnd('/').ifBlank { effectiveBackendUrl() }
        if (rawTarget.isBlank()) {
          val msg = "Configure SHELLPILOT_BACKEND_URL in your repository to connect."
          _uiState.update {
            it.copy(
              isTestingBackend = false,
              backendHealthPing = null,
              backendSyncStatus = msg,
            )
          }
          return
        }
        val targetUrl =
          backendClient.normalizeBackendRootUrl(rawTarget)
            ?: backendClient.normalizeValidBaseUrl(rawTarget)
        if (targetUrl == null) {
          val msg = "Backend URL must start with https:// (or http://localhost for testing)."
          _uiState.update {
            it.copy(
              isTestingBackend = false,
              backendHealthPing =
                com.shellpilot.app.data.backend.BackendHealthPingResult(
                  baseUrl = rawTarget,
                  ok = false,
                  statusLabel = "Invalid URL · Must use HTTPS",
                ),
              backendSyncStatus = msg,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
          return
        }
        _uiState.update { it.copy(isTestingBackend = true) }
        viewModelScope.launch {
          managedAiProxyClient.pingHealth(targetUrl)
            .onSuccess { ping ->
              _uiState.update {
                it.copy(
                  isTestingBackend = false,
                  backendHealthPing = ping,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  isTestingBackend = false,
                  backendHealthPing =
                    com.shellpilot.app.data.backend.BackendHealthPingResult(
                      baseUrl = targetUrl,
                      ok = false,
                      statusLabel = "Error · ${err.message ?: "Connection check failed"}",
                    ),
                )
              }
            }
        }
      }

      is MainUiEvent.VerifyBackendDeepLink -> {
        _uiState.update {
          it.copy(
            isSettingsOpen = true,
            activeSettingsSection = SettingsSection.LLM_USAGE,
          )
        }
        val target = event.url.trim().trimEnd('/').ifBlank { effectiveBackendUrl() }
        if (target.isNotBlank()) {
          onEvent(MainUiEvent.TestSharedBackendConnection(target))
          onEvent(MainUiEvent.SyncSharedBackend)
        }
      }

      is MainUiEvent.OpenLivePreview -> {
        livePreviewManager.touchActivity()
        val current = livePreviewManager.previewState.value
        val activeUrl = current.fullPreviewUrl.takeIf { it.isNotBlank() }
        if (activeUrl != null && current.status == LivePreviewStatus.RUNNING) {
          _uiState.update { it.copy(pendingExternalPreviewUrl = activeUrl, isPreviewViewerOpen = false) }
        } else if (current.status == LivePreviewStatus.IDLE ||
          current.status == LivePreviewStatus.PAUSED_IDLE ||
          current.projectId != _uiState.value.activeProject.id
        ) {
          val proj = _uiState.value.activeProject
          val provider = currentActiveSandboxProvider()
          viewModelScope.launch {
            livePreviewManager.restartPreview(proj, provider)
          }
        }
      }

      is MainUiEvent.CloseLivePreview -> {
        _uiState.update { it.copy(isPreviewViewerOpen = false) }
        livePreviewManager.touchActivity()
      }

      is MainUiEvent.StartOrResumeLivePreview -> {
        val proj = _uiState.value.activeProject
        val provider = currentActiveSandboxProvider()
        viewModelScope.launch {
          livePreviewManager.restartPreview(proj, provider)
        }
      }

      is MainUiEvent.RefreshLivePreview -> {
        livePreviewManager.triggerManualReload()
      }

      is MainUiEvent.NavigatePreviewRoute -> {
        livePreviewManager.navigateToRouteOrUrl(event.routeOrUrl)
      }

      is MainUiEvent.SwitchPreviewViewport -> {
        livePreviewManager.setViewportMode(event.mode)
      }

      is MainUiEvent.StopLivePreview -> {
        _uiState.update { it.copy(isPreviewViewerOpen = false) }
        livePreviewManager.stopPreviewAsync("Preview server stopped by operator")
      }

      is MainUiEvent.ClearPreviewConsoleLogs -> {
        livePreviewManager.clearConsoleLogs()
      }

      is MainUiEvent.RecordPreviewConsoleMessage -> {
        livePreviewManager.recordWebConsoleMessage(event.isError, event.message)
      }

      is MainUiEvent.AskAgentToFixPreviewError -> {
        _uiState.update {
          it.copy(
            isPreviewViewerOpen = false,
            activeTab = WorkspaceTab.AGENT,
          )
        }
        val state = _uiState.value
        orchestrator.startTask(
          project = state.activeProject,
          userPrompt = "Debug and fix this error observed in Live Preview:\n${event.errorSummary}",
          mode = state.agentMode,
          effort = state.agentEffort,
          thinkingEnabled = state.isThinkingEnabled,
          routingPreference = state.routingPreference,
        )
      }

      is MainUiEvent.SetRuntimeDiagnosticOpen -> {
        val refreshedEnvironment =
          if (event.open) sandboxTransport.refreshProotEnvironment() else null
        _uiState.update {
          it.copy(
            isRuntimeDiagnosticOpen = event.open,
            prootEnvironment = refreshedEnvironment ?: it.prootEnvironment,
          )
        }
      }

      is MainUiEvent.RefreshProotEnvironment -> {
        val snapshot = sandboxTransport.refreshProotEnvironment()
        _uiState.update { it.copy(prootEnvironment = snapshot) }
        if (cliProviderRegistry != null) {
          viewModelScope.launch { refreshCliProvidersInternal() }
        }
      }

      is MainUiEvent.CheckProotPackageUpdates -> {
        val state = _uiState.value
        when {
          !state.prootEnvironment.isRootfsReady -> {
            _uiState.update {
              it.copy(
                prootPackageUpdateState =
                  ProotPackageUpdateState(
                    errorMessage = "Install Ubuntu before checking for package updates."
                  )
              )
            }
          }
          state.prootPackageUpdateState.isChecking ||
            state.prootPackageUpdateState.isUpdating ||
            state.prootSetupProgress.isRunning -> Unit
          else -> {
            _uiState.update {
              it.copy(
                prootPackageUpdateState =
                  it.prootPackageUpdateState.copy(isChecking = true, errorMessage = null)
              )
            }
            viewModelScope.launch {
              sandboxTransport.checkProotPackageUpdates().fold(
                onSuccess = { result ->
                  _uiState.update {
                    it.copy(
                      prootPackageUpdateState =
                        ProotPackageUpdateState(
                          packages = result.packages,
                          downloadBytes = result.downloadBytes,
                          archiveCount = result.archiveCount,
                          checkedAtMs = System.currentTimeMillis(),
                        )
                    )
                  }
                },
                onFailure = { error ->
                  _uiState.update {
                    it.copy(
                      prootPackageUpdateState =
                        ProotPackageUpdateState(
                          checkedAtMs = System.currentTimeMillis(),
                          errorMessage = error.message ?: "Could not check Ubuntu package updates.",
                        )
                    )
                  }
                },
              )
            }
          }
        }
      }

      is MainUiEvent.UpdateProotPackages -> {
        val updateState = _uiState.value.prootPackageUpdateState
        when {
          updateState.packages.isEmpty() -> {
            _uiState.update {
              it.copy(
                prootPackageUpdateState =
                  updateState.copy(errorMessage = "Check for updates before installing them.")
              )
            }
          }
          updateState.isChecking ||
            updateState.isUpdating ||
            _uiState.value.prootSetupProgress.isRunning -> Unit
          else -> {
            _uiState.update {
              it.copy(
                prootPackageUpdateState =
                  it.prootPackageUpdateState.copy(isUpdating = true, errorMessage = null)
              )
            }
            viewModelScope.launch {
              sandboxTransport.updateProotPackages().fold(
                onSuccess = {
                  _uiState.update {
                    it.copy(
                      prootEnvironment = sandboxTransport.refreshProotEnvironment(),
                      prootPackageUpdateState =
                        ProotPackageUpdateState(checkedAtMs = System.currentTimeMillis()),
                    )
                  }
                  if (cliProviderRegistry != null) {
                    refreshCliProvidersInternal()
                  }
                },
                onFailure = { error ->
                  _uiState.update {
                    it.copy(
                      prootPackageUpdateState =
                        it.prootPackageUpdateState.copy(
                          isUpdating = false,
                          errorMessage = error.message ?: "Ubuntu package updates could not be installed.",
                        )
                    )
                  }
                },
              )
            }
          }
        }
      }

      is MainUiEvent.StartProotProvisioning -> {
        _uiState.update { it.copy(prootPackageUpdateState = ProotPackageUpdateState()) }
        viewModelScope.launch {
          sandboxTransport.setupProotEnvironment(forceReinstall = event.forceReinstall)
          val snapshot = sandboxTransport.refreshProotEnvironment()
          _uiState.update { it.copy(prootEnvironment = snapshot) }
          if (cliProviderRegistry != null) {
            refreshCliProvidersInternal()
          }
        }
      }

      is MainUiEvent.PauseProotProvisioning -> sandboxTransport.pauseProotSetup()

      is MainUiEvent.ResumeProotProvisioning -> sandboxTransport.resumeProotSetup()

      is MainUiEvent.RunProotDiagnostic -> {
        val cmd = event.command.ifBlank { ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND }
        _uiState.update {
          it.copy(
            prootDiagnosticReport =
              it.prootDiagnosticReport.copy(
                isRunning = true,
                command = cmd,
                exitCode = null,
                stdout = "",
                stderr = "",
              )
          )
        }
        viewModelScope.launch {
          val res = sandboxTransport.runProotDiagnostic(cmd)
          res.fold(
            onSuccess = { exec ->
              _uiState.update {
                it.copy(
                  prootDiagnosticReport =
                    ProotDiagnosticReport(
                      isRunning = false,
                      command = cmd,
                      exitCode = exec.exitCode,
                      stdout = exec.stdout,
                      stderr = exec.stderr,
                      durationMs = exec.durationMs,
                      checkedAtMs = System.currentTimeMillis(),
                    )
                )
              }
            },
            onFailure = { err ->
              _uiState.update {
                it.copy(
                  prootDiagnosticReport =
                    ProotDiagnosticReport(
                      isRunning = false,
                      command = cmd,
                      exitCode = 1,
                      stdout = "",
                      stderr = err.message ?: "Diagnostic check failed.",
                      durationMs = 0L,
                      checkedAtMs = System.currentTimeMillis(),
                    )
                )
              }
            },
          )
        }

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
        viewModelScope.launch {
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
        viewModelScope.launch {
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

      is MainUiEvent.SetAgentMode -> {
        _uiState.update { it.copy(agentMode = event.mode) }
      }

      is MainUiEvent.SetAgentEffort -> {
        _uiState.update { it.copy(agentEffort = event.effort) }
      }

      is MainUiEvent.SetRoutingPreference -> {
        hasUserModifiedRoutingPreference = true
        _uiState.update { it.copy(routingPreference = event.preference) }
        viewModelScope.launch { userPreferencesRepository.setRoutingPreference(event.preference) }
      }

      is MainUiEvent.SetThinkingEnabled -> {
        _uiState.update { it.copy(isThinkingEnabled = event.enabled) }
      }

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

      is MainUiEvent.OpenIdeFile -> {
        val projectId = _uiState.value.activeProject.id
        _uiState.update { it.copy(activeTab = WorkspaceTab.IDE) }
        viewModelScope.launch {
          openFileIntoEditorInternal(projectId = projectId, relativePath = event.relativePath)
        }
      }

      is MainUiEvent.BrowserNavigate -> {
        val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
        val rawTrimmed = event.rawUrlOrQuery.trim()
        if (rawTrimmed == BrowserState.NEW_TAB_URL) {
          updateBrowserTab(targetTabId) { tab ->
            tab.copy(
              title = "New Tab",
              currentUrl = BrowserState.NEW_TAB_URL,
              pendingUrlInput = "",
              isNewTabPage = true,
              navigationError = null,
              securityWarning = null,
              reloadToken = tab.reloadToken + 1L,
            )
          }
          return
        }
        when (val validated = BrowserUrlValidator.normalizeAddressBarInput(rawTrimmed)) {
          is ValidatedBrowserTarget.Allowed -> {
            val isBlankTab = validated.url == BrowserState.NEW_TAB_URL
            updateBrowserTab(targetTabId) { tab ->
              tab.copy(
                currentUrl = validated.url,
                pendingUrlInput = if (isBlankTab) "" else validated.url,
                title =
                  when {
                    isBlankTab -> "New Tab"
                    tab.isNewTabPage -> validated.url
                    else -> tab.title
                  },
                isNewTabPage = isBlankTab,
                navigationError = null,
                securityWarning = null,
                reloadToken = tab.reloadToken + 1L,
              )
            }
            _uiState.update { state ->
              state.copy(browserState = state.browserState.copy(isTabSwitcherOpen = false))
            }
          }
          is ValidatedBrowserTarget.Blocked -> {
            updateBrowserTab(targetTabId) { tab ->
              tab.copy(securityWarning = validated.reason)
            }
          }
        }
      }

      is MainUiEvent.BrowserReload -> {
        val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
        updateBrowserTab(targetTabId) { tab ->
          tab.copy(
            navigationError = null,
            reloadToken = tab.reloadToken + 1L,
          )
        }
      }

      is MainUiEvent.BrowserSetDesktopMode -> {
        val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
        updateBrowserTab(targetTabId) { tab ->
          tab.copy(
            isDesktopMode = event.enabled,
            reloadToken = tab.reloadToken + 1L,
          )
        }
      }

      is MainUiEvent.BrowserNewTab -> {
        val newTabId = "tab-${java.util.UUID.randomUUID().toString().take(8)}"
        val rawInitial = event.initialUrl?.trim()?.takeIf { it.isNotEmpty() && it != BrowserState.NEW_TAB_URL }
        val newTab =
          if (rawInitial == null) {
            BrowserTabState(id = newTabId)
          } else {
            when (val validated = BrowserUrlValidator.normalizeAddressBarInput(rawInitial)) {
              is ValidatedBrowserTarget.Allowed -> {
                val isBlankTab = validated.url == BrowserState.NEW_TAB_URL
                BrowserTabState(
                  id = newTabId,
                  title = if (isBlankTab) "New Tab" else validated.url,
                  currentUrl = validated.url,
                  pendingUrlInput = if (isBlankTab) "" else validated.url,
                  isNewTabPage = isBlankTab,
                  reloadToken = 1L,
                )
              }
              is ValidatedBrowserTarget.Blocked ->
                BrowserTabState(
                  id = newTabId,
                  securityWarning = validated.reason,
                )
            }
          }
        _uiState.update { state ->
          val currentBrowser = state.browserState
          state.copy(
            browserState =
              currentBrowser.copy(
                tabs = currentBrowser.tabs + newTab,
                activeTabId = if (event.switchToTab) newTab.id else currentBrowser.activeTabId,
                isTabSwitcherOpen = false,
              )
          )
        }
        if (event.switchToTab) {
          browserControllerService.setActiveTab(newTab.id)
        }
      }

      is MainUiEvent.BrowserSelectTab -> {
        val currentTabs = _uiState.value.browserState.tabs
        if (currentTabs.any { it.id == event.tabId }) {
          _uiState.update { state ->
            state.copy(
              browserState =
                state.browserState.copy(
                  activeTabId = event.tabId,
                  isTabSwitcherOpen = false,
                )
            )
          }
          browserControllerService.setActiveTab(event.tabId)
        }
      }

      is MainUiEvent.BrowserCloseTab -> {
        browserControllerService.destroyTab(event.tabId)
        var nextActiveId = BrowserState.DEFAULT_TAB_ID
        _uiState.update { state ->
          val currentBrowser = state.browserState
          val closedIdx = currentBrowser.tabs.indexOfFirst { it.id == event.tabId }
          if (closedIdx < 0) {
            nextActiveId = currentBrowser.activeTabId
            return@update state
          }
          val remaining = currentBrowser.tabs.filterNot { it.id == event.tabId }
          val nextBrowserState =
            if (remaining.isEmpty()) {
              val freshTab =
                BrowserTabState(
                  id = "tab-${java.util.UUID.randomUUID().toString().take(8)}",
                )
              nextActiveId = freshTab.id
              currentBrowser.copy(
                tabs = listOf(freshTab),
                activeTabId = freshTab.id,
                isTabSwitcherOpen = false,
              )
            } else {
              val resolvedActive =
                if (currentBrowser.activeTabId == event.tabId) {
                  remaining[closedIdx.coerceAtMost(remaining.lastIndex)].id
                } else {
                  currentBrowser.activeTabId
                }
              nextActiveId = resolvedActive
              currentBrowser.copy(
                tabs = remaining,
                activeTabId = resolvedActive,
              )
            }
          state.copy(browserState = nextBrowserState)
        }
        browserControllerService.setActiveTab(nextActiveId)
      }

      is MainUiEvent.BrowserCloseAllTabs -> {
        _uiState.value.browserState.tabs.forEach { tab ->
          browserControllerService.destroyTab(tab.id)
        }
        val freshTab = BrowserTabState(id = "tab-${java.util.UUID.randomUUID().toString().take(8)}")
        _uiState.update { state ->
          state.copy(
            browserState =
              state.browserState.copy(
                tabs = listOf(freshTab),
                activeTabId = freshTab.id,
                isTabSwitcherOpen = false,
              )
          )
        }
        browserControllerService.setActiveTab(freshTab.id)
      }

      is MainUiEvent.BrowserSetTabSwitcherOpen -> {
        _uiState.update { state ->
          state.copy(
            browserState = state.browserState.copy(isTabSwitcherOpen = event.open)
          )
        }
      }

      is MainUiEvent.BrowserUpdateNavigationMeta -> {
        updateBrowserTab(event.tabId) { tab ->
          val incomingUrl = event.currentUrl.trim()
          val keepNewTabPage =
            tab.isNewTabPage && (incomingUrl.isBlank() || incomingUrl == BrowserState.NEW_TAB_URL)
          if (keepNewTabPage) {
            tab.copy(
              isLoading = false,
              progress = 100,
              canGoBack = false,
              canGoForward = false,
              navigationError = event.navigationError,
            )
          } else {
            val resolvedUrl = incomingUrl.ifBlank { tab.currentUrl }
            tab.copy(
              currentUrl = resolvedUrl,
              pendingUrlInput = if (resolvedUrl == BrowserState.NEW_TAB_URL) "" else resolvedUrl,
              title = event.pageTitle.ifBlank { tab.title.ifBlank { resolvedUrl } },
              isLoading = event.isLoading,
              progress = event.progress.coerceIn(0, 100),
              canGoBack = event.canGoBack,
              canGoForward = event.canGoForward,
              navigationError = event.navigationError,
              isNewTabPage = resolvedUrl == BrowserState.NEW_TAB_URL,
            )
          }
        }
      }

      is MainUiEvent.BrowserSecurityWarning -> {
        val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
        updateBrowserTab(targetTabId) { tab ->
          tab.copy(securityWarning = event.message)
        }
      }

      is MainUiEvent.SelectNote -> {
        _uiState.update { it.copy(selectedNoteId = event.noteId) }
      }

      is MainUiEvent.CreateWorkspaceNote -> {
        val now = System.currentTimeMillis()
        val note =
          WorkspaceNote(
            id = "note-${java.util.UUID.randomUUID().toString().take(8)}",
            projectId = _uiState.value.activeProject.id,
            title = event.title.trim().ifEmpty { "Untitled Note" },
            topic = event.topic.trim().ifEmpty { "General" },
            content = "",
            isReadOnly = false,
            isPinned = false,
            stylePreset = NoteStylePreset.STANDARD,
            createdAtMs = now,
            updatedAtMs = now,
          )
        _uiState.update { state ->
          state.copy(
            notes = listOf(note) + state.notes,
            selectedNoteId = note.id,
          )
        }
        viewModelScope.launch { workspaceRepository.upsertNote(note) }
      }

      is MainUiEvent.SaveWorkspaceNote -> {
        val existing = _uiState.value.notes.firstOrNull { it.id == event.note.id }
        if (existing != null && existing.isReadOnly && event.note.isReadOnly) {
          // Enforce read-only lock when caller hasn't unlocked the note
          val onlyPinChanged = existing.copy(isPinned = event.note.isPinned) == event.note
          if (!onlyPinChanged) return
        }
        val updated = event.note.copy(updatedAtMs = System.currentTimeMillis())
        _uiState.update { state ->
          val nextList =
            if (state.notes.any { it.id == updated.id }) {
              state.notes.map { if (it.id == updated.id) updated else it }
            } else {
              listOf(updated) + state.notes
            }.sortedWith(compareByDescending<WorkspaceNote> { it.isPinned }.thenByDescending { it.updatedAtMs })
          state.copy(notes = nextList, selectedNoteId = updated.id)
        }
        viewModelScope.launch { workspaceRepository.upsertNote(updated) }
      }

      is MainUiEvent.ToggleNoteReadOnly -> {
        val target = _uiState.value.notes.firstOrNull { it.id == event.noteId } ?: return
        val toggled = target.copy(isReadOnly = !target.isReadOnly, updatedAtMs = System.currentTimeMillis())
        _uiState.update { state ->
          state.copy(notes = state.notes.map { if (it.id == toggled.id) toggled else it })
        }
        viewModelScope.launch { workspaceRepository.upsertNote(toggled) }
      }

      is MainUiEvent.ToggleNotePinned -> {
        val target = _uiState.value.notes.firstOrNull { it.id == event.noteId } ?: return
        val toggled = target.copy(isPinned = !target.isPinned, updatedAtMs = System.currentTimeMillis())
        _uiState.update { state ->
          val next =
            state.notes
              .map { if (it.id == toggled.id) toggled else it }
              .sortedWith(compareByDescending<WorkspaceNote> { it.isPinned }.thenByDescending { it.updatedAtMs })
          state.copy(notes = next)
        }
        viewModelScope.launch { workspaceRepository.upsertNote(toggled) }
      }

      is MainUiEvent.DeleteWorkspaceNote -> {
        _uiState.update { state ->
          val remaining = state.notes.filterNot { it.id == event.noteId }
          val nextSelection =
            if (state.selectedNoteId == event.noteId) null else state.selectedNoteId
          state.copy(notes = remaining, selectedNoteId = nextSelection)
        }
        viewModelScope.launch { workspaceRepository.deleteNote(event.noteId) }
      }

      is MainUiEvent.InstallConnector -> {
        _uiState.update {
          it.copy(
            connectorTestingIds = it.connectorTestingIds + event.connectorId,
            connectorStatusMessage = "Installing connector...",
            connectorStatusSuccess = null,
          )
        }
        viewModelScope.launch {
          connectorRepository.installConnector(event.connectorId)
            .onSuccess { item ->
              _uiState.update {
                it.copy(
                  connectorTestingIds = it.connectorTestingIds - event.connectorId,
                  connectorStatusMessage = "Installed ${item.name} (${item.connectionStatus.label}).",
                  connectorStatusSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorTestingIds = it.connectorTestingIds - event.connectorId,
                  connectorStatusMessage = err.message ?: "Failed to install connector.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.UninstallConnector -> {
        viewModelScope.launch {
          connectorRepository.uninstallConnector(event.connectorId)
            .onSuccess {
              _uiState.update { state ->
                state.copy(
                  selectedConnectorDetailId =
                    if (state.selectedConnectorDetailId == event.connectorId) null
                    else state.selectedConnectorDetailId,
                  connectorStatusMessage = "Connector uninstalled.",
                  connectorStatusSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = err.message ?: "Failed to uninstall connector.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.ToggleConnectorEnabled -> {
        viewModelScope.launch {
          connectorRepository.setConnectorEnabled(event.connectorId, event.enabled)
            .onSuccess { item ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage =
                    "${item.name} ${if (item.isEnabled) "enabled" else "disabled"}.",
                  connectorStatusSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = err.message ?: "Could not update connector state.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.TestConnectorConnection -> {
        _uiState.update {
          it.copy(
            connectorTestingIds = it.connectorTestingIds + event.connectorId,
            connectorStatusMessage = "Testing connector health...",
            connectorStatusSuccess = null,
          )
        }
        viewModelScope.launch {
          connectorRepository.testConnection(event.connectorId)
            .onSuccess { report ->
              _uiState.update {
                it.copy(
                  connectorTestingIds = it.connectorTestingIds - event.connectorId,
                  connectorStatusMessage = "${report.name}: ${report.detail}",
                  connectorStatusSuccess = report.status == com.shellpilot.app.domain.model.ConnectionStatus.CONNECTED,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorTestingIds = it.connectorTestingIds - event.connectorId,
                  connectorStatusMessage = err.message ?: "Connection check failed.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.SetConnectorPermission -> {
        viewModelScope.launch {
          connectorRepository.setPermissionGranted(
            connectorId = event.connectorId,
            permissionId = event.permissionId,
            granted = event.granted,
          )
        }
      }

      is MainUiEvent.SaveConnectorEnvVars -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          connectorRepository.updateEnvVars(event.connectorId, event.envVars)
            .onSuccess { item ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = "Saved credentials for ${item.name}.",
                  connectorStatusSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = err.message ?: "Failed to store connector credentials.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.SetConnectorWorkspaceAlwaysAllow -> {
        val projectId = _uiState.value.activeProject.id
        viewModelScope.launch {
          permissionGateManager.setWorkspaceTrusted(
            workspaceId = projectId,
            connectorId = event.connectorId,
            allowed = event.allowed,
          )
        }
      }

      is MainUiEvent.OpenConnectorDetail -> {
        _uiState.update { it.copy(selectedConnectorDetailId = event.connectorId) }
      }

      is MainUiEvent.SetAddCustomConnectorOpen -> {
        _uiState.update {
          it.copy(
            isAddCustomConnectorOpen = event.open,
            discoveredMcpPreviewTools = if (!event.open) emptyList() else it.discoveredMcpPreviewTools,
            mcpDiscoveryStatus = if (!event.open) null else it.mcpDiscoveryStatus,
          )
        }
      }

      is MainUiEvent.InstallCustomSkill -> {
        viewModelScope.launch {
          connectorRepository.installCustomSkill(
            name = event.name,
            description = event.description,
            category = event.category,
            markdownContent = event.markdownContent,
            sourceUrl = event.sourceUrl,
          ).onSuccess { item ->
            _uiState.update {
              it.copy(
                isAddCustomConnectorOpen = false,
                connectorStatusMessage = "Added custom skill '${item.name}'.",
                connectorStatusSuccess = true,
              )
            }
          }.onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to add custom skill.",
                connectorStatusSuccess = false,
              )
            }
          }
        }
      }

      is MainUiEvent.DiscoverCustomMcpTools -> {
        if (event.envVars.values.any { it.isNotBlank() } && rejectLockedKeyAction()) return
        _uiState.update {
          it.copy(
            isDiscoveringMcpTools = true,
            mcpDiscoveryStatus = "Running MCP initialize + tools/list...",
            discoveredMcpPreviewTools = emptyList(),
          )
        }
        viewModelScope.launch {
          connectorRepository.discoverMcpToolsPreview(
            transport = event.transport,
            url = event.url,
            command = event.command,
            args = event.args,
            envVars = event.envVars,
          ).onSuccess { res ->
            _uiState.update {
              it.copy(
                isDiscoveringMcpTools = false,
                discoveredMcpPreviewTools = res.tools,
                mcpDiscoveryStatus = "Connected to ${res.serverName} — discovered ${res.tools.size} tool(s).",
              )
            }
          }.onFailure { err ->
            _uiState.update {
              it.copy(
                isDiscoveringMcpTools = false,
                mcpDiscoveryStatus = "Discovery failed: ${err.message ?: "Could not reach MCP server"}",
              )
            }
          }
        }
      }

      is MainUiEvent.ClearMcpDiscoveryPreview -> {
        _uiState.update {
          it.copy(
            discoveredMcpPreviewTools = emptyList(),
            mcpDiscoveryStatus = null,
          )
        }
      }

      is MainUiEvent.InstallCustomMcpServer -> {
        if (event.envVars.values.any { it.isNotBlank() } && rejectLockedKeyAction()) return
        viewModelScope.launch {
          connectorRepository.installCustomMcpServer(
            name = event.name,
            description = event.description,
            transport = event.transport,
            url = event.url,
            command = event.command,
            args = event.args,
            envVars = event.envVars,
            discoveredTools = event.discoveredTools,
          ).onSuccess { item ->
            _uiState.update {
              it.copy(
                isAddCustomConnectorOpen = false,
                discoveredMcpPreviewTools = emptyList(),
                mcpDiscoveryStatus = null,
                connectorStatusMessage =
                  "Added MCP server '${item.name}' (${item.effectiveTools.size} tool(s)).",
                connectorStatusSuccess = true,
              )
            }
          }.onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to add MCP server.",
                connectorStatusSuccess = false,
              )
            }
          }
        }
      }

      is MainUiEvent.InstallCustomPlugin -> {
        viewModelScope.launch {
          connectorRepository.installCustomPlugin(
            manifestJson = event.manifestJson,
            skillMarkdownOverride = event.skillMarkdownOverride,
          ).onSuccess { item ->
            _uiState.update {
              it.copy(
                isAddCustomConnectorOpen = false,
                connectorStatusMessage = "Added custom plugin '${item.name}'.",
                connectorStatusSuccess = true,
              )
            }
          }.onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to import plugin manifest.",
                connectorStatusSuccess = false,
              )
            }
          }
        }
      }

      is MainUiEvent.SubmitConnectorApproval -> {
        orchestrator.submitConnectorApproval(
          requestId = event.requestId,
          toolCallId = event.toolCallId,
          scope = event.scope,
        )
      }

      is MainUiEvent.QuickSetupInstallConnector -> {
        viewModelScope.launch {
          connectorRepository.installConnector(event.connectorId)
            .onSuccess { item ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = "Installed ${item.name}.",
                  connectorStatusSuccess = true,
                )
              }
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = err.message ?: "Failed to install connector.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.QuickSetupSaveConnectorEnv -> {
        if (rejectLockedKeyAction()) return
        viewModelScope.launch {
          connectorRepository.updateEnvVars(event.connectorId, event.envVars)
            .onSuccess {
              connectorRepository.testConnection(event.connectorId)
            }
            .onFailure { err ->
              _uiState.update {
                it.copy(
                  connectorStatusMessage = err.message ?: "Failed to save connector token.",
                  connectorStatusSuccess = false,
                )
              }
            }
        }
      }

      is MainUiEvent.UpdateJarvisConfig -> {
        hasUserModifiedJarvis = true
        _uiState.update { it.copy(jarvisConfig = event.config) }
        jarvisEngineInstance?.updateConfig(event.config)
        syncJarvisBackgroundService(event.config)
        viewModelScope.launch {
          userPreferencesRepository.setJarvisConfig(event.config)
        }
      }

      is MainUiEvent.SetJarvisChatOpen -> {
        val engine = getOrCreateJarvisEngine()
        if (event.isOpen) {
          engine.clearVoiceError()
        } else {
          val keepBgListening =
            _uiState.value.jarvisConfig.backgroundListeningEnabled &&
              _uiState.value.jarvisConfig.wakeWordEnabled &&
              engine.isContinuousWakeActive.value
          if (!keepBgListening) {
            engine.stopVoiceInput()
          }
          engine.stopSpeaking()
        }
        _uiState.update {
          it.copy(
            isJarvisChatOpen = event.isOpen,
            jarvisMessages = engine.messages.value,
            jarvisVoiceError = if (event.isOpen) null else it.jarvisVoiceError,
          )
        }
      }

      is MainUiEvent.SendJarvisQuery -> {
        val query = event.query.trim()
        if (query.isEmpty()) return
        val engine = getOrCreateJarvisEngine()
        val state = _uiState.value
        val workspaceFiles = state.fileNodes.filter { !it.isDirectory }.map { it.path }
        viewModelScope.launch {
          try {
            engine.processQuery(
              query = query,
              projectContext = state.activeProject,
              workspaceFiles = workspaceFiles,
              config = state.jarvisConfig,
            )
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (err: Throwable) {
            _uiState.update {
              it.copy(
                jarvisState = JarvisState.IDLE,
                jarvisVoiceError = err.localizedMessage ?: "Failed to process JARVIS query.",
              )
            }
          }
        }
      }

      is MainUiEvent.ToggleJarvisVoiceInput -> {
        val engine = getOrCreateJarvisEngine()
        if (_uiState.value.jarvisState == JarvisState.LISTENING) {
          engine.stopVoiceInput()
        } else {
          engine.startVoiceInput(_uiState.value.jarvisConfig) { spokenQuery, inputSource ->
            val currentState = _uiState.value
            val workspaceFiles = currentState.fileNodes.filter { !it.isDirectory }.map { it.path }
            viewModelScope.launch {
              try {
                engine.processQuery(
                  query = spokenQuery,
                  projectContext = currentState.activeProject,
                  workspaceFiles = workspaceFiles,
                  config = currentState.jarvisConfig,
                  source = inputSource,
                )
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (err: Throwable) {
                _uiState.update {
                  it.copy(
                    jarvisState = JarvisState.IDLE,
                    jarvisVoiceError = err.localizedMessage ?: "Failed to process voice command.",
                  )
                }
              }
            }
          }
        }
      }

      is MainUiEvent.StopJarvisVoiceInput -> {
        jarvisEngineInstance?.stopVoiceInput()
      }

      is MainUiEvent.ReplayJarvisMessageAudio -> {
        val engine = getOrCreateJarvisEngine()
        engine.replayMessageAudio(event.messageId, _uiState.value.jarvisConfig)
      }

      is MainUiEvent.ResolveJarvisApproval -> {
        val engine = getOrCreateJarvisEngine()
        val currentState = _uiState.value
        viewModelScope.launch {
          try {
            engine.resolvePendingApproval(
              messageId = event.messageId,
              projectId = currentState.activeProject.id,
              approve = event.approve,
              config = currentState.jarvisConfig,
            )
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (err: Throwable) {
            _uiState.update {
              it.copy(
                jarvisState = JarvisState.IDLE,
                jarvisVoiceError = err.localizedMessage ?: "Failed to execute approved action.",
              )
            }
          }
        }
      }

      is MainUiEvent.SetJarvisVoiceError -> {
        _uiState.update { it.copy(jarvisVoiceError = event.message) }
      }

      is MainUiEvent.RefreshCliProviders -> {
        viewModelScope.launch { refreshCliProvidersInternal() }
      }

      is MainUiEvent.RefreshCliProvider -> {
        val registry = cliProviderRegistry ?: return
        viewModelScope.launch {
          registry.refreshProvider(event.cliId)
        }
      }

      is MainUiEvent.RefreshCliProviderModels -> {
        val registry = cliProviderRegistry ?: return
        viewModelScope.launch {
          registry.refreshModels(event.cliId)
            .onSuccess { models ->
              val msg = "Refreshed ${models.size} model(s) from ${event.cliId}."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to refresh models."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        }
      }

      is MainUiEvent.StartCliSignIn -> {
        val registry = cliProviderRegistry ?: return
        viewModelScope.launch {
          registry.startInteractiveLogin(event.cliId)
            .onFailure { err ->
              val msg = err.message ?: "Could not start CLI sign-in."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        }
      }

      is MainUiEvent.SendCliSignInInput -> {
        cliProviderRegistry?.sendLoginInput(event.text)
      }

      is MainUiEvent.CancelCliSignIn -> {
        cliProviderRegistry?.cancelLogin()
      }

      is MainUiEvent.DismissCliAuthSession -> {
        cliProviderRegistry?.dismissAuthSessionModal()
      }

      is MainUiEvent.SignOutCliProvider -> {
        val registry = cliProviderRegistry ?: return
        viewModelScope.launch {
          registry.logout(event.cliId)
            .onSuccess {
              val msg = "Signed out of ${event.cliId}."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.INFO))
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Sign-out failed."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        }
      }

      is MainUiEvent.TestCliProviderPrompt -> {
        val registry = cliProviderRegistry ?: return
        val activeProj = _uiState.value.activeProject
        viewModelScope.launch {
          registry.testPrompt(
            cliId = event.cliId,
            workingDir = activeProj.remotePath.ifBlank { "/root" },
          )
            .onSuccess { summary ->
              _uiState.update {
                it.copy(activeNotification = nextNotification(summary, NotificationTone.SUCCESS))
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "CLI prompt test failed."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        }
      }

      is MainUiEvent.SaveCliProviderConfig -> {
        val registry = cliProviderRegistry ?: return
        viewModelScope.launch {
          registry.updateConfig(event.config)
            .onSuccess { saved ->
              val msg = "Saved ${saved.cliId} CLI configuration."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Invalid CLI configuration."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        }
      }
    }
  }

  private suspend fun refreshCliProvidersInternal() {
    val registry = cliProviderRegistry ?: return
    if (_uiState.value.isRefreshingCliProviders) return
    _uiState.update { it.copy(isRefreshingCliProviders = true) }
    try {
      registry.refreshAll()
    } finally {
      _uiState.update { it.copy(isRefreshingCliProviders = false) }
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

  private fun currentActiveSandboxProvider(): SavedSandboxProviderConfig? {
    val state = _uiState.value
    return state.sandboxProviders.firstOrNull { it.providerId == state.activeSandboxProviderId }
      ?: state.sandboxProviders.firstOrNull { it.isLocalFallback }
  }

  private fun isInteractiveShellOrCliCommand(command: String): Boolean {
    val parts = command.trim().split(Regex("\\s+"))
    if (parts.isEmpty()) return false
    val bin = parts.first()
    val hasChainOperators =
      command.contains("&&") || command.contains("||") || command.contains(";") || command.contains("|")
    if (hasChainOperators) return false
    return when (bin) {
      "claude", "codex", "bash", "sh", "vim", "vi", "nano", "htop", "top", "less" -> true
      "python3", "python", "node" -> parts.size == 1
      else -> false
    }
  }

  private fun switchToProject(project: ProjectContext) {
    orchestrator.resetSessionAutoAllow()
    livePreviewManager.stopPreviewAsync("Switched project to ${project.name}")
    loadedMessagesChatId = null
    activeChatIdFlow.value = null
    _uiState.update {
      it.copy(
        activeProject = project,
        chats = emptyList(),
        activeChatId = null,
        messages = emptyList(),
        isProjectSwitcherOpen = false,
        isPreviewViewerOpen = false,
        expandedDirectories = emptySet(),
        currentDirectory = "",
        explicitFolders = emptySet(),
        selectedFilePreview = null,
        selectedToolForApproval = null,
        fileActionError = null,
      )
    }
    activeSelectionJob?.cancel()
    activeSelectionJob = viewModelScope.launch {
      if (_uiState.value.isPtyActive) {
        sandboxTransport.stopPtySession()
      }
      startupReady.await()
      if (_uiState.value.activeProject.id != project.id) return@launch
      userPreferencesRepository.setActiveProjectId(project.id)
      fileRepository.ensureProjectInitialized(project.id)
      val chats = workspaceRepository.loadWorkspaceChats(project.id, project.name)
      val savedChatId = userPreferencesRepository.preferencesFlow.first().activeChatId
      val activeChat = chats.firstOrNull { it.id == savedChatId } ?: chats.first()
      val msgs =
        workspaceRepository.loadMessagesForChat(
          workspaceId = project.id,
          chatId = activeChat.id,
          workspaceName = project.name,
        )
      if (_uiState.value.activeProject.id != project.id) return@launch
      persistMessagesMutex.withLock {
        persistedMessagesChatId = activeChat.id
        persistedMessagesSnapshot = msgs
      }
      activeProjectIdFlow.value = project.id
      activeChatIdFlow.value = activeChat.id
      userPreferencesRepository.setActiveChatId(activeChat.id)
      orchestrator.replaceMessages(msgs)
      loadedMessagesChatId = activeChat.id
      _uiState.update { state ->
        if (state.activeProject.id == project.id) {
          state.copy(chats = chats, activeChatId = activeChat.id)
        } else {
          state
        }
      }
      refreshGitStatusInternal(project.id)
      refreshRecentChatsInternal(_uiState.value.projects)
    }
  }

  private fun switchToChat(chatId: String) {
    val project = _uiState.value.activeProject
    if (_uiState.value.activeChatId == chatId) return
    if (_uiState.value.isAgentRunning) orchestrator.abort()
    orchestrator.resetSessionAutoAllow()
    loadedMessagesChatId = null
    activeChatIdFlow.value = null
    orchestrator.replaceMessages(emptyList())
    _uiState.update {
      it.copy(
        activeChatId = chatId,
        messages = emptyList(),
        selectedToolForApproval = null,
        isPreviewViewerOpen = false,
      )
    }

    activeSelectionJob?.cancel()
    activeSelectionJob = viewModelScope.launch {
      startupReady.await()
      val chats = workspaceRepository.loadWorkspaceChats(project.id, project.name)
      val selectedChat = chats.firstOrNull { it.id == chatId }
      if (selectedChat == null) {
        _uiState.update { it.copy(fileActionError = "The selected chat is no longer available.") }
        return@launch
      }
      val messages =
        workspaceRepository.loadMessagesForChat(
          workspaceId = project.id,
          chatId = selectedChat.id,
          workspaceName = project.name,
        )
      if (
        _uiState.value.activeProject.id != project.id ||
          _uiState.value.activeChatId != selectedChat.id
      ) {
        return@launch
      }
      persistMessagesMutex.withLock {
        persistedMessagesChatId = selectedChat.id
        persistedMessagesSnapshot = messages
      }
      userPreferencesRepository.setActiveChatId(selectedChat.id)
      activeChatIdFlow.value = selectedChat.id
      orchestrator.replaceMessages(messages)
      loadedMessagesChatId = selectedChat.id
      _uiState.update { state ->
        if (state.activeProject.id == project.id) {
          state.copy(chats = chats, activeChatId = selectedChat.id)
        } else {
          state
        }
      }
    }
  }

  private suspend fun openFileIntoEditorInternal(projectId: String, relativePath: String) {
    val cleanPath = normalizeRelativeDir(relativePath)
    if (cleanPath.isEmpty()) return
    fileRepository
      .readFile(projectId, cleanPath)
      .onSuccess { content ->
        val now = System.currentTimeMillis()
        _uiState.update { state ->
          val updatedRecent =
            (listOf(RecentEditorFile(projectId = projectId, path = cleanPath, openedAtMs = now)) +
              state.recentIdeFiles.filterNot { it.path == cleanPath }).take(5)
          state.copy(
            selectedFilePreview =
              WorkspaceFilePreview(
                path = cleanPath,
                content = content,
                byteCount = content.length,
              ),
            recentIdeFiles = updatedRecent,
            fileActionError = null,
          )
        }
        workspaceRepository.recordRecentEditorFile(projectId, cleanPath, now)
      }
      .onFailure { error ->
        _uiState.update { it.copy(fileActionError = error.message) }
      }
  }

  private suspend fun openMostRecentIdeFileIfNeeded() {
    val state = _uiState.value
    val projectId = state.activeProject.id
    val currentOpen = state.selectedFilePreview
    val recentList =
      state.recentIdeFiles.ifEmpty { workspaceRepository.getRecentEditorFilesOnce(projectId) }
    if (currentOpen != null) {
      // Ensure currently open file is reflected in the recent 5 MRU list
      workspaceRepository.recordRecentEditorFile(projectId, currentOpen.path)
      return
    }
    for (candidate in recentList) {
      val readRes = fileRepository.readFile(projectId, candidate.path)
      if (readRes.isSuccess) {
        val content = readRes.getOrThrow()
        _uiState.update { cur ->
          cur.copy(
            selectedFilePreview =
              WorkspaceFilePreview(
                path = candidate.path,
                content = content,
                byteCount = content.length,
              ),
            recentIdeFiles = recentList.take(5),
            fileActionError = null,
          )
        }
        return
      } else {
        workspaceRepository.removeRecentEditorFile(projectId, candidate.path)
      }
    }
  }

  private fun saveFileInternal(relativePath: String, content: String) {
    val projectId = _uiState.value.activeProject.id
    val normalizedPath = normalizeRelativeDir(relativePath)
    viewModelScope.launch {
      fileRepository
        .writeFile(projectId, normalizedPath, content)
        .onSuccess {
          val parentDir =
            if ('/' in normalizedPath) normalizedPath.substringBeforeLast('/') else ""
          val ancestorDirs = collectAncestorDirs(parentDir)
          val now = System.currentTimeMillis()
          _uiState.update { state ->
            val updatedRecent =
              (listOf(RecentEditorFile(projectId = projectId, path = normalizedPath, openedAtMs = now)) +
                state.recentIdeFiles.filterNot { it.path == normalizedPath }).take(5)
            state.copy(
              fileActionError = null,
              explicitFolders = state.explicitFolders + ancestorDirs,
              recentIdeFiles = updatedRecent,
              selectedFilePreview =
                WorkspaceFilePreview(
                  path = normalizedPath,
                  content = content,
                  byteCount = content.length,
                ),
            )
          }
          workspaceRepository.recordRecentEditorFile(projectId, normalizedPath, now)
          refreshGitStatusInternal(projectId)
          livePreviewManager.onWorkspaceFilesChangedAsync(
            _uiState.value.activeProject,
            listOf(normalizedPath),
          )
        }
        .onFailure { error ->
          _uiState.update { it.copy(fileActionError = error.message) }
        }
    }
  }

  private fun normalizeRelativeDir(raw: String): String =
    raw.trim().replace('\\', '/').trim('/').let { cleaned ->
      if (cleaned == ".") "" else cleaned
    }

  private fun collectAncestorDirs(path: String): Set<String> {
    val clean = normalizeRelativeDir(path)
    if (clean.isEmpty()) return emptySet()
    val parts = clean.split('/').filter { it.isNotBlank() }
    val out = linkedSetOf<String>()
    for (i in 1..parts.size) {
      out.add(parts.take(i).joinToString("/"))
    }
    return out
  }

  private suspend fun refreshGitHubReposInternal() {
    _uiState.update { it.copy(isLoadingRepos = true) }
    gitSyncPort
      .listRepositories()
      .onSuccess { repos ->
        _uiState.update { it.copy(gitHubRepos = repos, isLoadingRepos = false) }
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            isLoadingRepos = false,
            vaultStatusMessage = err.message ?: "Unable to fetch GitHub repositories.",
          )
        }
      }
  }

  private suspend fun refreshGitStatusInternal(projectId: String) {
    gitSyncPort.inspectWorkspaceStatus(projectId).onSuccess { status ->
      _uiState.update { current ->
        current.copy(
          gitSyncState = status.copy(
            branches = current.gitSyncState.branches,
            pullRequests = current.gitSyncState.pullRequests,
            isLoadingBranches = current.gitSyncState.isLoadingBranches,
            isLoadingPulls = current.gitSyncState.isLoadingPulls,
          )
        )
      }
    }
  }

  private suspend fun refreshBranchesAndPullsInternal() {
    val repo = _uiState.value.gitSyncState.boundRepoFullName ?: return
    _uiState.update {
      it.copy(
        gitSyncState = it.gitSyncState.copy(
          isLoadingBranches = true,
          isLoadingPulls = true,
        )
      )
    }
    val branchesResult = gitSyncPort.listBranches(repo)
    val pullsResult = gitSyncPort.listPullRequests(repo)

    _uiState.update { current ->
      current.copy(
        gitSyncState = current.gitSyncState.copy(
          branches = branchesResult.getOrDefault(current.gitSyncState.branches),
          pullRequests = pullsResult.getOrDefault(current.gitSyncState.pullRequests),
          isLoadingBranches = false,
          isLoadingPulls = false,
        ),
        vaultStatusMessage =
          if (branchesResult.isFailure) "Fetch branches: ${branchesResult.exceptionOrNull()?.message}"
          else if (pullsResult.isFailure) "Fetch PRs: ${pullsResult.exceptionOrNull()?.message}"
          else current.vaultStatusMessage,
      )
    }
  }

  private suspend fun draftPrWithAiInternal(headBranch: String, baseBranch: String) {
    _uiState.update { it.copy(isDraftingPrWithAi = true) }
    try {
      val state = _uiState.value
      val repoName = state.gitSyncState.boundRepoFullName ?: state.activeProject.name
      val modified = (state.gitSyncState.modifiedFiles + state.gitSyncState.addedFiles).distinct()

      val defaultTitle =
        if (modified.isNotEmpty()) "feat: update ${modified.first().substringAfterLast('/')}"
        else "feat: sync $headBranch into $baseBranch"

      val fileSamples = StringBuilder()
      for (file in modified.take(4)) {
        val content = fileRepository.readFile(state.activeProject.id, file).getOrNull()
        if (!content.isNullOrBlank()) {
          fileSamples.appendLine("### File: $file")
          fileSamples.appendLine("```")
          fileSamples.appendLine(content.take(400))
          fileSamples.appendLine("```")
        }
      }

      val prompt =
        """
        Generate a GitHub PR Title and Description for merging '$headBranch' into '$baseBranch' in '$repoName'.
        Modified files: ${modified.joinToString(", ")}
        $fileSamples
        Format your response exactly as:
        TITLE: <one-line title>
        DESCRIPTION:
        ## Summary
        - <bullet points>
        ## Testing & Verification
        - <bullet points>
        """.trimIndent()

      val result =
        llmClient.planNextTurn(
          project = state.activeProject,
          conversation =
            listOf(
              AgentMessage(
                id = "pr-ai-prompt-${System.currentTimeMillis()}",
                isAgent = false,
                timestamp = "NOW",
                body = prompt,
              )
            ),
          workspaceFiles = modified,
        )

      val text = result.getOrNull()?.assistantMessage.orEmpty()
      val title =
        if (text.contains("TITLE:")) {
          text.substringAfter("TITLE:").substringBefore("DESCRIPTION:").trim().lines().firstOrNull()?.ifBlank { defaultTitle } ?: defaultTitle
        } else {
          defaultTitle
        }
      val body =
        if (text.contains("DESCRIPTION:")) {
          text.substringAfter("DESCRIPTION:").trim()
        } else if (text.isNotBlank()) {
          text
        } else {
          """
          ## Summary
          - Merged changes from `$headBranch` into `$baseBranch`.
          - Changed files: ${modified.joinToString(", ")}

          ## Testing & Verification
          - Verified locally inside ShellPilot isolated sandbox environment.
          """.trimIndent()
        }

      _uiState.update {
        it.copy(
          isDraftingPrWithAi = false,
          lastAiPrDraft = title to body,
          vaultStatusMessage = "AI draft ready for PR review.",
        )
      }
    } catch (t: Throwable) {
      _uiState.update {
        it.copy(
          isDraftingPrWithAi = false,
          vaultStatusMessage = "AI draft failed: ${t.message}",
        )
      }
    }
  }

  private fun isVaultLockedForKeyAction(): Boolean {
    val state = _uiState.value
    return state.isBiometricLockEnabled && !state.isVaultUnlocked
  }

  private fun rejectLockedKeyAction(): Boolean {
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

  private fun effectiveBackendUrl(overrideUrl: String = _uiState.value.sharedBackendUrl): String {
    val buildConfigUrl = BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/')
    return if (buildConfigUrl.isNotBlank()) {
      buildConfigUrl
    } else {
      overrideUrl.trim().trimEnd('/')
    }
  }

  private suspend fun syncSharedBackendInternal(baseUrl: String, silent: Boolean) {
    if (baseUrl.isBlank()) return
    managedAiProxyClient.ensureSynced(force = true, silent = silent)
  }

  private fun parseLatencyMillis(summary: String?): Long? {
    if (summary.isNullOrBlank()) return null
    return Regex("(\\d+)ms").find(summary)?.groupValues?.getOrNull(1)?.toLongOrNull()
  }

  private fun triggerAutoModelProbeSweep(
    providerFilterId: String? = null,
    alwaysFreeOnly: Boolean = false,
    forceAll: Boolean = false,
    notify: Boolean = false,
  ) {
    if (_uiState.value.isAutoPingingModels && !forceAll) return
    autoProbeJob?.cancel()
    _uiState.update { it.copy(isAutoPingingModels = true) }
    autoProbeJob =
      viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        try {
          val providers = keyVaultRepository.observeProviderConfigs().value
          val summary =
            autoProbeCoordinator.runSweep(
              providers = providers,
              providerFilterId = providerFilterId,
              alwaysFreeOnly = alwaysFreeOnly,
              forceAll = forceAll,
              onModelStarted = { _, modelId ->
                _uiState.update { it.copy(testingModelIds = it.testingModelIds + modelId) }
              },
              onModelFinished = { _, modelId, _ ->
                _uiState.update { it.copy(testingModelIds = it.testingModelIds - modelId) }
              },
            )
          val text = summary.toStatusText()
          _uiState.update {
            it.copy(
              isAutoPingingModels = false,
              lastAutoPingSummary = text,
              lastAutoPingAtMs = summary.completedAtMs,
              activeNotification =
                if (notify) {
                  nextNotification(
                    text,
                    if (summary.passedCount > 0) NotificationTone.SUCCESS else NotificationTone.ERROR,
                  )
                } else {
                  it.activeNotification
                },
            )
          }
        } catch (ce: CancellationException) {
          _uiState.update { it.copy(isAutoPingingModels = false) }
          throw ce
        } catch (t: Throwable) {
          Log.w("MainViewModel", "Auto model probe sweep skipped or failed safely.", t)
          _uiState.update {
            it.copy(
              isAutoPingingModels = false,
              lastAutoPingSummary = t.message ?: "Auto-ping finished with errors",
              activeNotification =
                if (notify) {
                  nextNotification(t.message ?: "Model ping failed", NotificationTone.ERROR)
                } else {
                  it.activeNotification
                },
            )
          }
        }
      }
  }

  private fun updateConnectorState(
    type: ExternalConnectorType,
    transform: (ExternalConnectorState) -> ExternalConnectorState,
  ) {
    _uiState.update { state ->
      val updated =
        state.externalConnectors.map { existing ->
          if (existing.type == type) transform(existing) else existing
        }
      state.copy(externalConnectors = updated)
    }
  }

  private suspend fun refreshRecentChatsInternal(projects: List<ProjectContext>) {
    if (projects.isEmpty()) return
    try {
      val summaries = workspaceRepository.loadRecentChatSummaries(projects)
      _uiState.update { it.copy(recentChats = summaries) }
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      Log.e("MainViewModel", "Failed to load recent chat summaries.", error)
    }
  }

  private suspend fun refreshChatsInternal(projectId: String) {
    val state = _uiState.value
    if (state.activeProject.id != projectId) return
    val chats = workspaceRepository.loadWorkspaceChats(projectId, state.activeProject.name)
    _uiState.update { current ->
      if (current.activeProject.id == projectId) current.copy(chats = chats) else current
    }
  }

  private suspend fun persistMessagesSnapshot(chatId: String, messages: List<AgentMessage>) {
    if (messages.lastOrNull()?.timestamp == "STREAMING") return

    try {
      val changed =
        persistMessagesMutex.withLock {
          val projectId = _uiState.value.activeProject.id
          if (loadedMessagesChatId != chatId || activeChatIdFlow.value != chatId) {
            return@withLock false
          }
          if (persistedMessagesChatId != chatId) {
            Log.w("MainViewModel", "No message baseline for active workspace; persisting a full snapshot.")
            persistedMessagesChatId = chatId
            persistedMessagesSnapshot = emptyList()
          }
          val saved =
            workspaceRepository.saveChatMessageChanges(
              workspaceId = projectId,
              chatId = chatId,
              previousMessages = persistedMessagesSnapshot,
              messages = messages,
            )
          if (saved) persistedMessagesSnapshot = messages
          saved
        }
      if (changed) {
        refreshChatsInternal(_uiState.value.activeProject.id)
        refreshRecentChatsInternal(_uiState.value.projects)
      }
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      Log.e("MainViewModel", "Could not persist chat messages for chat $chatId.", error)
    }
  }

  private suspend fun refreshSandboxUsageInternal(fetchRemote: Boolean) {
    val state = _uiState.value
    val activeProvider =
      state.sandboxProviders.firstOrNull { it.providerId == state.activeSandboxProviderId }
        ?: state.sandboxProviders.firstOrNull { it.isLocalFallback }
    val (cmdCount, durationMs) = sandboxTransport.currentSessionStats()

    if (activeProvider == null) {
      _uiState.update {
        it.copy(
          sandboxUsage =
            SandboxUsageSnapshot(
              providerId = state.activeSandboxProviderId,
              providerName = "Ubuntu on device (PRoot)",
              isSupportedByApi = false,
              activeSessionCommands = cmdCount,
              sessionDurationMs = durationMs,
              lastCheckedStatus = "Local session stats updated",
            )
        )
      }
      return
    }

    if (!fetchRemote) {
      _uiState.update { current ->
        val prev = current.sandboxUsage
        current.copy(
          sandboxUsage =
            SandboxUsageSnapshot(
              providerId = activeProvider.providerId,
              providerName = activeProvider.displayName,
              isSupportedByApi = prev?.takeIf { it.providerId == activeProvider.providerId }?.isSupportedByApi ?: false,
              remainingCreditsLabel =
                prev?.takeIf { it.providerId == activeProvider.providerId }?.remainingCreditsLabel
                  ?: if (activeProvider.isLocalFallback) "Local execution (no cloud credits used)" else null,
              rateLimitLabel =
                prev?.takeIf { it.providerId == activeProvider.providerId }?.rateLimitLabel
                  ?: if (activeProvider.isLocalFallback) "Unlimited local session" else null,
              activeSandboxesCount =
                prev?.takeIf { it.providerId == activeProvider.providerId }?.activeSandboxesCount,
              activeSessionCommands = cmdCount,
              sessionDurationMs = durationMs,
              lastCheckedStatus =
                prev?.takeIf { it.providerId == activeProvider.providerId }?.lastCheckedStatus
                  ?: if (activeProvider.isLocalFallback) {
                    "On-device Ubuntu / PRoot"
                  } else {
                    "Tap Refresh to query ${activeProvider.displayName} credits & rate limits"
                  },
            )
        )
      }
      return
    }

    _uiState.update { current ->
      current.copy(
        sandboxUsage =
          (current.sandboxUsage ?: SandboxUsageSnapshot(activeProvider.providerId, activeProvider.displayName))
            .copy(
              isLoading = true,
              activeSessionCommands = cmdCount,
              sessionDurationMs = durationMs,
            )
      )
    }

    sandboxProviderClient
      .fetchUsageAndLimits(
        provider = activeProvider,
        activeSessionCommands = cmdCount,
        sessionDurationMs = durationMs,
      )
      .onSuccess { snapshot ->
        _uiState.update { it.copy(sandboxUsage = snapshot) }
      }
      .onFailure { err ->
        _uiState.update { current ->
          current.copy(
            sandboxUsage =
              SandboxUsageSnapshot(
                providerId = activeProvider.providerId,
                providerName = activeProvider.displayName,
                isSupportedByApi = false,
                activeSessionCommands = cmdCount,
                sessionDurationMs = durationMs,
                isLoading = false,
                lastCheckedStatus = "Usage check failed: ${err.message ?: "Network error"}",
              )
          )
        }
      }
  }

  private inline fun updateBrowserTab(
    tabId: String,
    crossinline transform: (BrowserTabState) -> BrowserTabState,
  ) {
    _uiState.update { state ->
      val currentBrowser = state.browserState
      val idx = currentBrowser.tabs.indexOfFirst { it.id == tabId }
      if (idx < 0) return@update state
      val updatedTabs =
        currentBrowser.tabs.toMutableList().apply {
          this[idx] = transform(this[idx])
        }
      state.copy(browserState = currentBrowser.copy(tabs = updatedTabs))
    }
  }

  override fun onCleared() {
    super.onCleared()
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
