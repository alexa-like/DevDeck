package com.shellpilot.app.data.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shellpilot.app.MainActivity
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.JarvisConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps autonomous agent execution alive when ShellPilot is backgrounded,
 * coordinates a partial wake lock only while an agent loop is actively executing, manages the
 * system-wide draggable circular JARVIS overlay, and posts actionable background alerts.
 */
class AgentBackgroundService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var wakeLock: PowerManager.WakeLock? = null
  private var overlayController: JarvisSystemOverlayController? = null
  private var lastPostedAlertKey: String? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    ensureNotificationChannels()
    overlayController = JarvisSystemOverlayController(applicationContext)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      releaseWakeLock()
      overlayController?.hide()
      AgentBackgroundBridge.markBackgroundServiceRunning(false)
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    ensureNotificationChannels()
    val statusNotification =
      buildStatusNotification(
        loopState = AgentBackgroundBridge.loopState.value,
        projectName = AgentBackgroundBridge.activeProjectName.value,
        jarvisConfig = AgentBackgroundBridge.jarvisConfig.value,
        cliInstallTitle = AgentBackgroundBridge.activeCliInstallTitle.value,
      )

    val startedForeground =
      runCatching {
        val fgsType =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
              ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
          } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
          } else {
            0
          }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceCompat.startForeground(this, STATUS_NOTIFICATION_ID, statusNotification, fgsType)
        } else {
          startForeground(STATUS_NOTIFICATION_ID, statusNotification)
        }
        true
      }.getOrDefault(false)

    if (!startedForeground) {
      AgentBackgroundBridge.markBackgroundServiceRunning(false)
      stopSelf()
      return START_NOT_STICKY
    }

    if (!AgentBackgroundBridge.isBackgroundServiceRunning.value) {
      AgentBackgroundBridge.markBackgroundServiceRunning(true)
      observeBridgeState()
    }

    return START_STICKY
  }

  private fun observeBridgeState() {
    serviceScope.launch {
      combine(
        AgentBackgroundBridge.isAppInForeground,
        AgentBackgroundBridge.loopState,
        AgentBackgroundBridge.jarvisState,
        AgentBackgroundBridge.jarvisConfig,
        AgentBackgroundBridge.activeAlert,
      ) { inForeground, loopState, jarvisState, config, alert ->
        ServiceSnapshot(
          inForeground = inForeground,
          loopState = loopState,
          jarvisState = jarvisState,
          config = config,
          alert = alert,
          cliInstallTitle = AgentBackgroundBridge.activeCliInstallTitle.value,
        )
      }.combine(AgentBackgroundBridge.activeCliInstallTitle) { snapshot, cliInstallTitle ->
        snapshot.copy(cliInstallTitle = cliInstallTitle)
      }.collect { snapshot ->
        val keepWakeLock =
          (snapshot.config.backgroundAgentExecutionEnabled && snapshot.loopState.isActiveExecution()) ||
            !snapshot.cliInstallTitle.isNullOrBlank()
        syncWakeLock(keepWakeLock)

        updateStatusNotification(
          loopState = snapshot.loopState,
          projectName = AgentBackgroundBridge.activeProjectName.value,
          jarvisConfig = snapshot.config,
          cliInstallTitle = snapshot.cliInstallTitle,
        )

        val shouldShowOverlay =
          !snapshot.inForeground &&
            snapshot.config.isEnabled &&
            snapshot.config.systemOverlayEnabled &&
            AgentBackgroundBridge.canDrawOverlays(this@AgentBackgroundService)

        if (shouldShowOverlay) {
          overlayController?.showOrUpdate(
            loopState = snapshot.loopState,
            jarvisState = snapshot.jarvisState,
            config = snapshot.config,
            alert = snapshot.alert,
            projectName = AgentBackgroundBridge.activeProjectName.value,
          )
        } else {
          overlayController?.hide()
        }

        syncAlertNotification(inForeground = snapshot.inForeground, alert = snapshot.alert)

        if (!AgentBackgroundBridge.shouldRunBackgroundService(this@AgentBackgroundService)) {
          releaseWakeLock()
          overlayController?.hide()
          AgentBackgroundBridge.markBackgroundServiceRunning(false)
          ServiceCompat.stopForeground(
            this@AgentBackgroundService,
            ServiceCompat.STOP_FOREGROUND_REMOVE,
          )
          stopSelf()
        }
      }
    }
  }

  private fun syncWakeLock(shouldHold: Boolean) {
    if (shouldHold) {
      if (wakeLock == null) {
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock =
          pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
          }
      }
      if (wakeLock?.isHeld == false) {
        runCatching { wakeLock?.acquire(MAX_WAKE_LOCK_TIMEOUT_MS) }
      }
    } else {
      releaseWakeLock()
    }
  }

  private fun releaseWakeLock() {
    runCatching {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    }
  }

  private fun ensureNotificationChannels() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = getSystemService(NotificationManager::class.java) ?: return

    if (manager.getNotificationChannel(STATUS_CHANNEL_ID) == null) {
      val statusChannel =
        NotificationChannel(
          STATUS_CHANNEL_ID,
          getString(R.string.agent_bg_status_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = getString(R.string.agent_bg_status_channel_desc)
          setShowBadge(false)
        }
      manager.createNotificationChannel(statusChannel)
    }

    if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
      val alertChannel =
        NotificationChannel(
          ALERT_CHANNEL_ID,
          getString(R.string.agent_bg_alerts_channel_name),
          NotificationManager.IMPORTANCE_HIGH,
        ).apply {
          description = getString(R.string.agent_bg_alerts_channel_desc)
          setShowBadge(true)
        }
      manager.createNotificationChannel(alertChannel)
    }
  }

  private fun updateStatusNotification(
    loopState: AgentLoopState,
    projectName: String,
    jarvisConfig: JarvisConfig,
    cliInstallTitle: String? = null,
  ) {
    if (!canPostNotifications()) return
    val manager = getSystemService(NotificationManager::class.java) ?: return
    manager.notify(
      STATUS_NOTIFICATION_ID,
      buildStatusNotification(loopState, projectName, jarvisConfig, cliInstallTitle),
    )
  }

  private fun buildStatusNotification(
    loopState: AgentLoopState,
    projectName: String,
    jarvisConfig: JarvisConfig,
    cliInstallTitle: String? = null,
  ): Notification {
    val openIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPendingIntent =
      PendingIntent.getActivity(
        this,
        10,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val stopIntent =
      Intent(this, AgentBackgroundService::class.java).apply {
        action = ACTION_STOP
      }
    val stopPendingIntent =
      PendingIntent.getService(
        this,
        11,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val title =
      when {
        !cliInstallTitle.isNullOrBlank() -> "Installing $cliInstallTitle"
        loopState.isActiveExecution() -> "ShellPilot Agent Active · $projectName"
        jarvisConfig.systemOverlayEnabled -> "JARVIS Floating Overlay Ready"
        else -> getString(R.string.agent_bg_notif_title)
      }
    val body =
      when {
        !cliInstallTitle.isNullOrBlank() -> "Downloading and verifying $cliInstallTitle packages..."
        loopState is AgentLoopState.Thinking -> "Thinking (step ${loopState.step}): ${loopState.detail}"
        loopState is AgentLoopState.ExecutingTool -> "Running ${loopState.toolName} on ${loopState.target}"
        loopState is AgentLoopState.Observing -> "Observing ${loopState.toolName}: ${loopState.summary}"
        loopState is AgentLoopState.AwaitingApproval -> "Waiting for permission: ${loopState.toolCall.toolName}"
        loopState is AgentLoopState.AwaitingConnectorApproval ->
          "Waiting for connector permission: ${loopState.request.connectorName}"
        else -> "JARVIS stays active over apps for instant approvals, updates & status."
      }

    return NotificationCompat.Builder(this, STATUS_CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_jarvis_orb)
      .setContentTitle(title)
      .setContentText(body)
      .setOngoing(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(openPendingIntent)
      .addAction(0, getString(R.string.action_stop_background), stopPendingIntent)
      .build()
  }

  private fun syncAlertNotification(inForeground: Boolean, alert: BackgroundAlertState?) {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (inForeground || alert == null) {
      if (lastPostedAlertKey != null) {
        lastPostedAlertKey = null
        manager.cancel(ALERT_NOTIFICATION_ID)
      }
      return
    }
    if (!canPostNotifications()) return

    val alertKey =
      when (alert) {
        is BackgroundAlertState.PendingApproval -> "${alert.id}:${alert.detail}"
        is BackgroundAlertState.AgentCompleted -> alert.id
        is BackgroundAlertState.AppUpdateAvailable -> "${alert.id}:${alert.downloadedApkPath != null}"
      }
    if (alertKey == lastPostedAlertKey) return
    lastPostedAlertKey = alertKey

    val builder =
      NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_jarvis_orb)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)

    when (alert) {
      is BackgroundAlertState.PendingApproval -> {
        val openPending =
          PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java).apply {
              flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
              putExtra(AgentBackgroundBridge.EXTRA_OPEN_APPROVALS, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        val approvePending =
          PendingIntent.getBroadcast(
            this,
            21,
            Intent(this, AgentNotificationActionReceiver::class.java).apply {
              action = AgentNotificationActionReceiver.ACTION_APPROVE_ONCE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        val sessionPending =
          PendingIntent.getBroadcast(
            this,
            22,
            Intent(this, AgentNotificationActionReceiver::class.java).apply {
              action = AgentNotificationActionReceiver.ACTION_APPROVE_SESSION
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        val declinePending =
          PendingIntent.getBroadcast(
            this,
            23,
            Intent(this, AgentNotificationActionReceiver::class.java).apply {
              action = AgentNotificationActionReceiver.ACTION_DECLINE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        builder
          .setContentTitle(alert.title)
          .setContentText(alert.detail)
          .setStyle(NotificationCompat.BigTextStyle().bigText(alert.detail))
          .setOngoing(true)
          .setContentIntent(openPending)
          .addAction(0, getString(R.string.action_accept), approvePending)
          .addAction(0, getString(R.string.action_session_short), sessionPending)
          .addAction(0, getString(R.string.action_decline), declinePending)
      }

      is BackgroundAlertState.AgentCompleted -> {
        val openPending =
          PendingIntent.getActivity(
            this,
            24,
            Intent(this, MainActivity::class.java).apply {
              flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        val dismissPending =
          PendingIntent.getBroadcast(
            this,
            25,
            Intent(this, AgentNotificationActionReceiver::class.java).apply {
              action = AgentNotificationActionReceiver.ACTION_DISMISS_ALERT
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        builder
          .setContentTitle(alert.title)
          .setContentText(alert.summary)
          .setStyle(NotificationCompat.BigTextStyle().bigText(alert.summary))
          .setContentIntent(openPending)
          .addAction(0, getString(R.string.action_dismiss), dismissPending)
      }

      is BackgroundAlertState.AppUpdateAvailable -> {
        val openPending =
          PendingIntent.getActivity(
            this,
            26,
            Intent(this, MainActivity::class.java).apply {
              flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
              putExtra(AgentBackgroundBridge.EXTRA_OPEN_UPDATES, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )
        builder
          .setContentTitle("ShellPilot Update Available · v${alert.versionName}")
          .setContentText(alert.summary)
          .setContentIntent(openPending)
      }
    }

    manager.notify(ALERT_NOTIFICATION_ID, builder.build())
  }

  private fun canPostNotifications(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

  override fun onDestroy() {
    releaseWakeLock()
    overlayController?.hide()
    overlayController = null
    AgentBackgroundBridge.markBackgroundServiceRunning(false)
    serviceScope.cancel()
    super.onDestroy()
  }

  private data class ServiceSnapshot(
    val inForeground: Boolean,
    val loopState: AgentLoopState,
    val jarvisState: com.shellpilot.app.domain.model.JarvisState,
    val config: JarvisConfig,
    val alert: BackgroundAlertState?,
    val cliInstallTitle: String? = null,
  )

  companion object {
    const val STATUS_CHANNEL_ID = "agent_background_status"
    const val ALERT_CHANNEL_ID = "agent_background_alerts"
    const val STATUS_NOTIFICATION_ID = 4201
    const val ALERT_NOTIFICATION_ID = 4202
    const val ACTION_SYNC = "com.shellpilot.app.agent.SYNC"
    const val ACTION_STOP = "com.shellpilot.app.agent.STOP"
    private const val WAKE_LOCK_TAG = "ShellPilot:AgentExecutionWakeLock"
    private const val MAX_WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
  }
}
