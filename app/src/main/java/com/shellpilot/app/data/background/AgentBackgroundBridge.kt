package com.shellpilot.app.data.background

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.shellpilot.app.MainActivity
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface BackgroundAlertState {
  val id: String
  val timestampMs: Long

  data class PendingApproval(
    override val id: String,
    val toolCallId: String,
    val toolName: String,
    val title: String,
    val detail: String,
    val riskLabel: String,
    val isConnectorApproval: Boolean = false,
    val connectorRequestId: String? = null,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : BackgroundAlertState

  data class AgentCompleted(
    override val id: String,
    val title: String,
    val summary: String,
    val isError: Boolean,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : BackgroundAlertState

  data class AppUpdateAvailable(
    override val id: String,
    val versionName: String,
    val versionCode: Long,
    val summary: String,
    val isDownloading: Boolean,
    val downloadProgress: Float,
    val downloadedApkPath: String?,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : BackgroundAlertState
}

data class PendingAppLaunchAction(
  val openJarvis: Boolean = false,
  val startJarvisVoice: Boolean = false,
  val openApprovals: Boolean = false,
  val openUpdates: Boolean = false,
)

/**
 * Process-scoped runtime bridge coordinating foreground/background transitions, continuous
 * background execution of [AgentOrchestrator], system floating overlay alerts, and quick actions
 * from outside the app.
 */
object AgentBackgroundBridge {
  const val EXTRA_OPEN_JARVIS = "com.shellpilot.app.extra.OPEN_JARVIS"
  const val EXTRA_START_JARVIS_VOICE = "com.shellpilot.app.extra.START_JARVIS_VOICE"
  const val EXTRA_OPEN_APPROVALS = "com.shellpilot.app.extra.OPEN_APPROVALS"
  const val EXTRA_OPEN_UPDATES = "com.shellpilot.app.extra.OPEN_UPDATES"
  const val EXTRA_TRIGGER_UPDATE_DOWNLOAD = "com.shellpilot.app.extra.TRIGGER_UPDATE_DOWNLOAD"

  private val completionSeq = AtomicInteger(0)

  private val _isAppInForeground = MutableStateFlow(true)
  val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

  private val _isBackgroundServiceRunning = MutableStateFlow(false)
  val isBackgroundServiceRunning: StateFlow<Boolean> = _isBackgroundServiceRunning.asStateFlow()

  private val _loopState = MutableStateFlow<AgentLoopState>(AgentLoopState.Idle)
  val loopState: StateFlow<AgentLoopState> = _loopState.asStateFlow()

  private val _jarvisState = MutableStateFlow(JarvisState.IDLE)
  val jarvisState: StateFlow<JarvisState> = _jarvisState.asStateFlow()

  private val _jarvisConfig = MutableStateFlow(JarvisConfig())
  val jarvisConfig: StateFlow<JarvisConfig> = _jarvisConfig.asStateFlow()

  private val _appUpdateState = MutableStateFlow(AppUpdateState())
  val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

  private val _activeProjectName = MutableStateFlow("ShellPilot")
  val activeProjectName: StateFlow<String> = _activeProjectName.asStateFlow()

  private val _activeAlert = MutableStateFlow<BackgroundAlertState?>(null)
  val activeAlert: StateFlow<BackgroundAlertState?> = _activeAlert.asStateFlow()

  private val _pendingLaunchAction = MutableStateFlow<PendingAppLaunchAction?>(null)
  val pendingLaunchAction: StateFlow<PendingAppLaunchAction?> = _pendingLaunchAction.asStateFlow()

  private val _activeCliInstallTitle = MutableStateFlow<String?>(null)
  val activeCliInstallTitle: StateFlow<String?> = _activeCliInstallTitle.asStateFlow()

  @Volatile private var attachedOrchestrator: AgentOrchestrator? = null
  @Volatile private var onApproveTool: ((toolCallId: String, allowSession: Boolean) -> Unit)? = null
  @Volatile private var onDeclineTool: ((toolCallId: String) -> Unit)? = null
  @Volatile private var onApproveConnector: ((requestId: String, toolCallId: String, allowSession: Boolean) -> Unit)? = null
  @Volatile private var onDeclineConnector: ((requestId: String, toolCallId: String) -> Unit)? = null
  @Volatile private var onRequestUpdateDownload: (() -> Unit)? = null
  @Volatile private var onPersistHudPosition: ((xFraction: Float, yFraction: Float) -> Unit)? = null
  @Volatile private var onOpenJarvisInApp: ((startVoice: Boolean) -> Unit)? = null

  @Volatile private var runObservedInBackground: Boolean = false
  @Volatile private var activeRunTerminalAlertId: String? = null
  private val dismissedAlertIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

  fun attachSession(
    orchestrator: AgentOrchestrator,
    onApproveTool: (toolCallId: String, allowSession: Boolean) -> Unit,
    onDeclineTool: (toolCallId: String) -> Unit,
    onApproveConnector: (requestId: String, toolCallId: String, allowSession: Boolean) -> Unit,
    onDeclineConnector: (requestId: String, toolCallId: String) -> Unit,
    onRequestUpdateDownload: () -> Unit,
    onPersistHudPosition: (xFraction: Float, yFraction: Float) -> Unit,
    onOpenJarvisInApp: (startVoice: Boolean) -> Unit,
  ) {
    this.attachedOrchestrator = orchestrator
    this.onApproveTool = onApproveTool
    this.onDeclineTool = onDeclineTool
    this.onApproveConnector = onApproveConnector
    this.onDeclineConnector = onDeclineConnector
    this.onRequestUpdateDownload = onRequestUpdateDownload
    this.onPersistHudPosition = onPersistHudPosition
    this.onOpenJarvisInApp = onOpenJarvisInApp
  }

  fun detachSessionIfSame(orchestrator: AgentOrchestrator) {
    if (attachedOrchestrator === orchestrator) {
      attachedOrchestrator = null
      onApproveTool = null
      onDeclineTool = null
      onApproveConnector = null
      onDeclineConnector = null
      onRequestUpdateDownload = null
      onPersistHudPosition = null
      onOpenJarvisInApp = null
    }
  }

  fun setAppInForeground(inForeground: Boolean, context: Context? = null) {
    val changed = _isAppInForeground.value != inForeground
    _isAppInForeground.value = inForeground
    if (!inForeground && _loopState.value.isActiveExecution()) {
      runObservedInBackground = true
    }
    if (changed && context != null) {
      syncBackgroundService(context)
    }
  }

  internal fun markBackgroundServiceRunning(running: Boolean) {
    _isBackgroundServiceRunning.value = running
  }

  fun updateProjectName(name: String) {
    if (name.isNotBlank()) {
      _activeProjectName.value = name
    }
  }

  fun updateJarvisState(state: JarvisState) {
    _jarvisState.value = state
  }

  fun updateJarvisConfig(config: JarvisConfig, context: Context? = null) {
    _jarvisConfig.value = config
    recomputeActiveAlert()
    if (context != null) {
      syncBackgroundService(context)
    }
  }

  fun updateLoopState(state: AgentLoopState, context: Context? = null) {
    val prev = _loopState.value
    _loopState.value = state
    when (state) {
      is AgentLoopState.Thinking,
      is AgentLoopState.ExecutingTool,
      is AgentLoopState.Observing,
      is AgentLoopState.AwaitingApproval,
      is AgentLoopState.AwaitingConnectorApproval -> {
        activeRunTerminalAlertId = null
        if (!_isAppInForeground.value) {
          runObservedInBackground = true
        }
      }
      is AgentLoopState.Completed,
      is AgentLoopState.Error -> {
        if (prev != state) {
          activeRunTerminalAlertId = "terminal_${completionSeq.incrementAndGet()}"
        }
      }
      AgentLoopState.Idle,
      is AgentLoopState.Aborted -> {
        activeRunTerminalAlertId = null
        runObservedInBackground = false
      }
    }
    recomputeActiveAlert()
    if (context != null) {
      syncBackgroundService(context)
    }
  }

  fun updateAppUpdateState(state: AppUpdateState, context: Context? = null) {
    _appUpdateState.value = state
    recomputeActiveAlert()
    if (context != null) {
      syncBackgroundService(context)
    }
  }

  fun setCliInstallActive(displayName: String?, context: Context? = null) {
    _activeCliInstallTitle.value = displayName?.takeIf { it.isNotBlank() }
    if (context != null) {
      syncBackgroundService(context)
    }
  }

  fun persistHudPosition(xFraction: Float, yFraction: Float) {
    val clampedX = xFraction.coerceIn(0f, 1f)
    val clampedY = yFraction.coerceIn(0f, 1f)
    _jarvisConfig.value = _jarvisConfig.value.copy(hudXFraction = clampedX, hudYFraction = clampedY)
    onPersistHudPosition?.invoke(clampedX, clampedY)
  }

  fun approveCurrentAlert(allowSession: Boolean = false): Boolean {
    val alert = _activeAlert.value as? BackgroundAlertState.PendingApproval ?: return false
    if (alert.isConnectorApproval) {
      val reqId = alert.connectorRequestId ?: return false
      val handler = onApproveConnector
      if (handler != null) {
        handler(reqId, alert.toolCallId, allowSession)
      } else {
        attachedOrchestrator?.submitConnectorApproval(
          requestId = reqId,
          toolCallId = alert.toolCallId,
          scope =
            if (allowSession) ConnectorApprovalScope.SESSION
            else ConnectorApprovalScope.ONCE,
        )
      }
    } else {
      val handler = onApproveTool
      if (handler != null) {
        handler(alert.toolCallId, allowSession)
      } else {
        attachedOrchestrator?.let { orch ->
          if (allowSession) orch.setAutoAllowSession(true)
          orch.submitApprovalDecision(
            alert.toolCallId,
            if (allowSession) HitlDecision.AutoAllowSession else HitlDecision.Approve,
          )
        }
      }
    }
    return true
  }

  fun declineCurrentAlert(): Boolean {
    val alert = _activeAlert.value as? BackgroundAlertState.PendingApproval ?: return false
    if (alert.isConnectorApproval) {
      val reqId = alert.connectorRequestId ?: return false
      val handler = onDeclineConnector
      if (handler != null) {
        handler(reqId, alert.toolCallId)
      } else {
        attachedOrchestrator?.submitConnectorApproval(
          requestId = reqId,
          toolCallId = alert.toolCallId,
          scope = ConnectorApprovalScope.DENY,
        )
      }
    } else {
      val handler = onDeclineTool
      if (handler != null) {
        handler(alert.toolCallId)
      } else {
        attachedOrchestrator?.submitApprovalDecision(
          alert.toolCallId,
          HitlDecision.Reject("Declined via JARVIS overlay"),
        )
      }
    }
    return true
  }

  fun dismissCurrentAlert() {
    val current = _activeAlert.value ?: return
    if (current !is BackgroundAlertState.PendingApproval) {
      dismissedAlertIds += current.id
      recomputeActiveAlert()
    }
  }

  fun requestUpdateFromOverlay(context: Context) {
    val updateState = _appUpdateState.value
    if (updateState.downloadedApkPath.isNullOrBlank()) {
      onRequestUpdateDownload?.invoke()
    }
    openApp(context, openUpdates = true, triggerUpdateDownload = updateState.downloadedApkPath.isNullOrBlank())
  }

  fun requestOpenJarvis(context: Context, startVoice: Boolean = false) {
    if (_isAppInForeground.value) {
      onOpenJarvisInApp?.invoke(startVoice)
    } else {
      openApp(context, openJarvis = true, startJarvisVoice = startVoice)
    }
  }

  fun openApp(
    context: Context,
    openJarvis: Boolean = false,
    startJarvisVoice: Boolean = false,
    openApprovals: Boolean = false,
    openUpdates: Boolean = false,
    triggerUpdateDownload: Boolean = false,
  ) {
    _pendingLaunchAction.value =
      PendingAppLaunchAction(
        openJarvis = openJarvis,
        startJarvisVoice = startJarvisVoice,
        openApprovals = openApprovals,
        openUpdates = openUpdates,
      )
    val intent =
      Intent(context.applicationContext, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_JARVIS, openJarvis)
        putExtra(EXTRA_START_JARVIS_VOICE, startJarvisVoice)
        putExtra(EXTRA_OPEN_APPROVALS, openApprovals)
        putExtra(EXTRA_OPEN_UPDATES, openUpdates)
        putExtra(EXTRA_TRIGGER_UPDATE_DOWNLOAD, triggerUpdateDownload)
      }
    runCatching { context.applicationContext.startActivity(intent) }
  }

  fun consumePendingLaunchAction(): PendingAppLaunchAction? {
    val current = _pendingLaunchAction.value
    _pendingLaunchAction.value = null
    return current
  }

  fun canDrawOverlays(context: Context): Boolean =
    runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

  fun shouldRunBackgroundService(context: Context): Boolean {
    val config = _jarvisConfig.value
    val isAgentRunning = _loopState.value.isActiveExecution()
    val keepForAgent = config.backgroundAgentExecutionEnabled && isAgentRunning
    val keepForCliInstall = !_activeCliInstallTitle.value.isNullOrBlank()
    val keepForOverlay = config.isEnabled && config.systemOverlayEnabled && canDrawOverlays(context)
    val hasPendingBgAlert = !_isAppInForeground.value && _activeAlert.value != null
    return keepForAgent || keepForCliInstall || keepForOverlay || hasPendingBgAlert
  }

  fun syncBackgroundService(context: Context) {
    val appContext = context.applicationContext
    val shouldRun = shouldRunBackgroundService(appContext)
    val isCurrentlyRunning = _isBackgroundServiceRunning.value
    val canStartFromBg = _isAppInForeground.value || canDrawOverlays(appContext)
    runCatching {
      if (shouldRun) {
        if (isCurrentlyRunning || canStartFromBg) {
          val intent =
            Intent(appContext, AgentBackgroundService::class.java).apply {
              action = AgentBackgroundService.ACTION_SYNC
            }
          ContextCompat.startForegroundService(appContext, intent)
        }
      } else if (isCurrentlyRunning) {
        appContext.stopService(Intent(appContext, AgentBackgroundService::class.java))
      }
    }
  }

  internal fun resetForTesting() {
    _isAppInForeground.value = true
    _isBackgroundServiceRunning.value = false
    _loopState.value = AgentLoopState.Idle
    _jarvisState.value = JarvisState.IDLE
    _jarvisConfig.value = JarvisConfig()
    _appUpdateState.value = AppUpdateState()
    _activeProjectName.value = "ShellPilot"
    _activeAlert.value = null
    _pendingLaunchAction.value = null
    _activeCliInstallTitle.value = null
    attachedOrchestrator = null
    onApproveTool = null
    onDeclineTool = null
    onApproveConnector = null
    onDeclineConnector = null
    onRequestUpdateDownload = null
    onPersistHudPosition = null
    onOpenJarvisInApp = null
    runObservedInBackground = false
    activeRunTerminalAlertId = null
    dismissedAlertIds.clear()
  }

  private fun recomputeActiveAlert() {
    val loop = _loopState.value
    val update = _appUpdateState.value
    val resolved: BackgroundAlertState? =
      when (loop) {
        is AgentLoopState.AwaitingApproval -> {
          val summary = summarizeToolCall(loop.toolCall, loop.detail)
          BackgroundAlertState.PendingApproval(
            id = "approval_${loop.toolCall.id}",
            toolCallId = loop.toolCall.id,
            toolName = loop.toolCall.toolName,
            title = "Permission Needed · ${loop.toolCall.toolName}",
            detail = summary,
            riskLabel = loop.toolCall.riskLevel.name,
          )
        }
        is AgentLoopState.AwaitingConnectorApproval -> {
          BackgroundAlertState.PendingApproval(
            id = "conn_approval_${loop.request.requestId}",
            toolCallId = loop.toolCall.id,
            toolName = loop.request.toolName,
            title = "Connector Permission · ${loop.request.connectorName}",
            detail = loop.request.targetSummary.ifBlank { loop.request.argumentsJson },
            riskLabel = loop.toolCall.riskLevel.name,
            isConnectorApproval = true,
            connectorRequestId = loop.request.requestId,
          )
        }
        is AgentLoopState.Completed -> {
          val alertId = activeRunTerminalAlertId
          if (runObservedInBackground && alertId != null && alertId !in dismissedAlertIds) {
            BackgroundAlertState.AgentCompleted(
              id = alertId,
              title = "Agent Task Complete",
              summary = loop.summary.ifBlank { "Finished ${loop.stepsExecuted} step(s)." },
              isError = false,
            )
          } else {
            null
          }
        }
        is AgentLoopState.Error -> {
          val alertId = activeRunTerminalAlertId
          if (runObservedInBackground && alertId != null && alertId !in dismissedAlertIds) {
            BackgroundAlertState.AgentCompleted(
              id = alertId,
              title = "Agent Encountered Error",
              summary = loop.message.ifBlank { "Agent run stopped with an error." },
              isError = true,
            )
          } else {
            null
          }
        }
        else -> null
      }

    if (resolved != null) {
      _activeAlert.value = resolved
      return
    }

    if (update.isUpdateAvailable && update.latestRelease != null) {
      val updateAlertId = "update_${update.latestRelease.versionCode}"
      if (updateAlertId !in dismissedAlertIds) {
        _activeAlert.value =
          BackgroundAlertState.AppUpdateAvailable(
            id = updateAlertId,
            versionName = update.latestRelease.versionName,
            versionCode = update.latestRelease.versionCode,
            summary = update.message ?: "New version ${update.latestRelease.versionName} is ready.",
            isDownloading = update.isDownloading,
            downloadProgress = update.downloadProgress,
            downloadedApkPath = update.downloadedApkPath,
          )
        return
      }
    }

    _activeAlert.value = null
  }

  private fun summarizeToolCall(toolCall: AgentToolCall, fallbackDetail: String): String =
    when (toolCall) {
      is AgentToolCall.WriteFile ->
        "Write ${toolCall.path}: ${toolCall.summary.ifBlank { "${toolCall.proposedContent.length} bytes" }}"
      is AgentToolCall.PatchFile ->
        "Patch ${toolCall.path}: ${toolCall.summary.ifBlank { "Apply code diff" }}"
      is AgentToolCall.DeleteFile ->
        "Delete ${toolCall.path}: ${toolCall.reason.ifBlank { "Remove workspace file" }}"
      is AgentToolCall.RunCommand ->
        "Run in ${toolCall.workingDir}: ${toolCall.command}"
      is AgentToolCall.GitSync ->
        "Git ${toolCall.action.name.lowercase()}: ${toolCall.commitMessage.takeIf { it.isNotBlank() } ?: toolCall.repoFullName}"
      is AgentToolCall.Extension ->
        "${toolCall.toolName}: ${fallbackDetail.ifBlank { toolCall.argumentsJson }}"
      else -> fallbackDetail.ifBlank { toolCall.toolName }
    }
}

fun AgentLoopState.isActiveExecution(): Boolean =
  this is AgentLoopState.Thinking ||
    this is AgentLoopState.ExecutingTool ||
    this is AgentLoopState.Observing ||
    this is AgentLoopState.AwaitingApproval ||
    this is AgentLoopState.AwaitingConnectorApproval
