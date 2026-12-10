package com.shellpilot.app.data.jarvis

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.shellpilot.app.BuildConfig
import com.shellpilot.app.MainActivity
import com.shellpilot.app.R
import com.shellpilot.app.data.backend.ManagedAiProxyClient
import com.shellpilot.app.data.backend.ShellPilotBackendClient
import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisInputSource
import com.shellpilot.app.domain.model.ProjectContext
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Shared process-level bridge allowing [JarvisBackgroundService] to attach to the live
 * ViewModel-owned [JarvisEngine] when the UI is present, or spin up a fallback engine when
 * the app restarts cleanly in the background.
 */
object JarvisRuntimeBridge {
  @Volatile var activeEngine: JarvisEngine? = null
    private set

  @Volatile var activeConfigProvider: (() -> JarvisConfig)? = null
    private set

  @Volatile var onWakeQueryCallback: ((query: String, source: JarvisInputSource) -> Unit)? = null
    private set

  @Volatile var onServiceStoppedByUser: (() -> Unit)? = null

  private val _isBackgroundServiceRunning = MutableStateFlow(false)
  val isBackgroundServiceRunning: StateFlow<Boolean> = _isBackgroundServiceRunning.asStateFlow()

  internal fun markServiceRunning(running: Boolean) {
    _isBackgroundServiceRunning.value = running
  }

  fun attach(
    engine: JarvisEngine,
    configProvider: () -> JarvisConfig,
    onWakeQuery: (query: String, source: JarvisInputSource) -> Unit,
  ) {
    activeEngine = engine
    activeConfigProvider = configProvider
    onWakeQueryCallback = onWakeQuery
  }

  fun detachIfSame(engine: JarvisEngine) {
    if (activeEngine === engine) {
      activeEngine = null
      activeConfigProvider = null
      onWakeQueryCallback = null
    }
  }

  fun hasRecordAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED

  fun syncServiceState(context: Context, config: JarvisConfig) {
    val appContext = context.applicationContext
    val shouldRun =
      config.isEnabled &&
        config.wakeWordEnabled &&
        config.backgroundListeningEnabled &&
        hasRecordAudioPermission(appContext)
    runCatching {
      if (shouldRun) {
        val intent =
          Intent(appContext, JarvisBackgroundService::class.java).apply {
            action = JarvisBackgroundService.ACTION_START
          }
        ContextCompat.startForegroundService(appContext, intent)
      } else {
        appContext.stopService(Intent(appContext, JarvisBackgroundService::class.java))
      }
    }
  }
}

class JarvisBackgroundService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var ownedFallbackEngine: JarvisEngine? = null
  private var fallbackManagedProxyClient: ManagedAiProxyClient? = null
  @Volatile private var configuredBackendUrl: String = BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/')

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      activeOrOwnedEngine()?.stopContinuousWakeListening()
      JarvisRuntimeBridge.markServiceRunning(false)
      JarvisRuntimeBridge.onServiceStoppedByUser?.invoke()
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    if (!JarvisRuntimeBridge.hasRecordAudioPermission(this)) {
      JarvisRuntimeBridge.markServiceRunning(false)
      stopSelf()
      return START_NOT_STICKY
    }

    ensureNotificationChannel()
    val config = JarvisRuntimeBridge.activeConfigProvider?.invoke() ?: JarvisConfig()
    val notification = buildNotification(config)
    val startedForeground =
      runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
          )
        } else {
          startForeground(NOTIFICATION_ID, notification)
        }
        true
      }.getOrDefault(false)

    if (!startedForeground) {
      JarvisRuntimeBridge.markServiceRunning(false)
      stopSelf()
      return START_NOT_STICKY
    }

    JarvisRuntimeBridge.markServiceRunning(true)

    serviceScope.launch {
      val prefs =
        runCatching { UserPreferencesRepository.create(applicationContext).preferencesFlow.first() }
          .getOrNull()
      if (prefs != null) {
        configuredBackendUrl =
          prefs.sharedBackendUrl.trim().trimEnd('/').ifBlank {
            BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/')
          }
      }
      val resolvedConfig =
        JarvisRuntimeBridge.activeConfigProvider?.invoke()
          ?: prefs?.jarvisConfig
          ?: config

      val engine = JarvisRuntimeBridge.activeEngine ?: getOrCreateFallbackEngine()
      if (!resolvedConfig.isEnabled || !resolvedConfig.wakeWordEnabled || !resolvedConfig.backgroundListeningEnabled) {
        engine.stopContinuousWakeListening()
        JarvisRuntimeBridge.markServiceRunning(false)
        ServiceCompat.stopForeground(this@JarvisBackgroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        return@launch
      }

      if (!engine.isContinuousWakeActive.value) {
        engine.startContinuousWakeListening(resolvedConfig) { spokenQuery, source ->
          val uiCallback = JarvisRuntimeBridge.onWakeQueryCallback
          if (uiCallback != null) {
            uiCallback(spokenQuery, source)
          } else {
            serviceScope.launch {
              val fallbackProject =
                ProjectContext(
                  id = "default",
                  name = "ShellPilot",
                  branch = "main",
                  sandboxImage = "ubuntu:24.04",
                  remotePath = "/root/projects/default",
                )
              engine.processQuery(
                query = spokenQuery,
                projectContext = fallbackProject,
                workspaceFiles = emptyList(),
                config = resolvedConfig,
                source = source,
              )
            }
          }
        }
      }
    }

    return START_STICKY
  }

  private fun activeOrOwnedEngine(): JarvisEngine? =
    JarvisRuntimeBridge.activeEngine ?: ownedFallbackEngine

  private fun getOrCreateFallbackEngine(): JarvisEngine {
    ownedFallbackEngine?.let { return it }
    val appCtx = applicationContext
    val keyVault = SecureKeyVault(appCtx)
    val fileRepo =
      LocalWorkspaceFileRepository(
        workspacesBaseDir = File(appCtx.filesDir, "ubuntu-rootfs/root/projects"),
        legacyMigrationSourceDir = File(appCtx.filesDir, "workspaces"),
      )
    val connectorRepo = ConnectorRepository(appCtx, keyVault)
    val healthTracker = ProviderHealthTracker()
    val managedProxy =
      ManagedAiProxyClient(
        backendClient = ShellPilotBackendClient(),
        keyVault = keyVault,
        healthTracker = healthTracker,
        backendUrlProvider = { configuredBackendUrl },
      ).also { fallbackManagedProxyClient = it }
    val llmClient =
      LiveAgentLlmClient(
        keyVault = keyVault,
        fileRepository = fileRepo,
        healthTracker = healthTracker,
        connectorRepository = connectorRepo,
        managedAiProxyClient = managedProxy,
      )
    return JarvisEngine(context = appCtx, llmClient = llmClient).also { engine ->
      engine.updateProviderConfigs(keyVault.observeProviderConfigs().value)
      ownedFallbackEngine = engine
    }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      val existing = manager.getNotificationChannel(CHANNEL_ID)
      if (existing == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            getString(R.string.jarvis_notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = getString(R.string.jarvis_notif_text)
            setShowBadge(false)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun buildNotification(config: JarvisConfig): Notification {
    val openIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPendingIntent =
      PendingIntent.getActivity(
        this,
        0,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val stopIntent =
      Intent(this, JarvisBackgroundService::class.java).apply {
        action = ACTION_STOP
      }
    val stopPendingIntent =
      PendingIntent.getService(
        this,
        1,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val wakePhrase = config.wakeWordPhrase.ifBlank { "hey jarvis" }
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(getString(R.string.jarvis_notif_title))
      .setContentText("Listening for \"$wakePhrase\" in background")
      .setOngoing(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(openPendingIntent)
      .addAction(0, getString(R.string.jarvis_action_stop), stopPendingIntent)
      .build()
  }

  override fun onDestroy() {
    JarvisRuntimeBridge.markServiceRunning(false)
    ownedFallbackEngine?.release()
    ownedFallbackEngine = null
    fallbackManagedProxyClient?.close()
    fallbackManagedProxyClient = null
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    const val CHANNEL_ID = "jarvis_background_listening"
    const val NOTIFICATION_ID = 4107
    const val ACTION_START = "com.shellpilot.app.jarvis.START"
    const val ACTION_STOP = "com.shellpilot.app.jarvis.STOP"
  }
}
