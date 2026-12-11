package com.shellpilot.app.data.sandbox

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shellpilot.app.MainActivity
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProotSetupTarget

/**
 * Posts progress and completion/failure Android system notifications for Ubuntu
 * base setup, developer package downloads, and Ubuntu package updates.
 */
class RuntimeDownloadNotifier(private val context: Context) {

  private var lastProgressNotifyMs = 0L
  private var lastProgressPercent = -1
  private var lastProgressStage: ProotProvisionStage? = null

  fun onProgressUpdate(progress: ProotSetupProgress) {
    if (!canPostNotifications()) return
    val manager = runCatching { context.getSystemService(NotificationManager::class.java) }.getOrNull() ?: return
    ensureChannels(manager)

    if (!progress.isRunning) {
      resetProgressThrottle()
      return
    }

    val pct = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)
    val now = System.currentTimeMillis()
    val stageChanged = progress.stage != lastProgressStage
    val pctJumped = kotlin.math.abs(pct - lastProgressPercent) >= 5
    val timedOut = now - lastProgressNotifyMs >= 900L
    if (!stageChanged && !pctJumped && !timedOut) return

    lastProgressStage = progress.stage
    lastProgressPercent = pct
    lastProgressNotifyMs = now

    val title =
      when (progress.activeTarget) {
        ProotSetupTarget.UBUNTU -> context.getString(R.string.runtime_notif_ubuntu_progress_title)
        ProotSetupTarget.PACKAGES -> context.getString(R.string.runtime_notif_packages_progress_title)
        ProotSetupTarget.UPDATES -> context.getString(R.string.runtime_notif_updates_progress_title)
        ProotSetupTarget.NONE -> context.getString(R.string.runtime_notif_ubuntu_progress_title)
      }

    val notification =
      NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setContentText(progress.statusMessage)
        .setOnlyAlertOnce(true)
        .setOngoing(!progress.isPaused)
        .setProgress(100, pct, pct == 0)
        .setContentIntent(createLaunchPendingIntent())
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    runCatching { manager.notify(PROGRESS_NOTIFICATION_ID, notification) }
  }

  fun onOperationFinished(
    target: ProotSetupTarget,
    success: Boolean,
    detailMessage: String? = null,
  ) {
    resetProgressThrottle()
    val manager = runCatching { context.getSystemService(NotificationManager::class.java) }.getOrNull() ?: return
    runCatching { manager.cancel(PROGRESS_NOTIFICATION_ID) }
    if (!canPostNotifications()) return
    ensureChannels(manager)

    val (title, body, icon) =
      if (success) {
        when (target) {
          ProotSetupTarget.UBUNTU ->
            Triple(
              context.getString(R.string.runtime_notif_ubuntu_done_title),
              detailMessage ?: context.getString(R.string.runtime_notif_ubuntu_done_body),
              android.R.drawable.stat_sys_download_done,
            )
          ProotSetupTarget.PACKAGES ->
            Triple(
              context.getString(R.string.runtime_notif_packages_done_title),
              detailMessage ?: context.getString(R.string.runtime_notif_packages_done_body),
              android.R.drawable.stat_sys_download_done,
            )
          ProotSetupTarget.UPDATES ->
            Triple(
              context.getString(R.string.runtime_notif_updates_done_title),
              detailMessage ?: context.getString(R.string.runtime_notif_updates_done_body),
              android.R.drawable.stat_sys_download_done,
            )
          ProotSetupTarget.NONE ->
            Triple(
              context.getString(R.string.runtime_notif_ubuntu_done_title),
              detailMessage ?: context.getString(R.string.runtime_notif_ubuntu_done_body),
              android.R.drawable.stat_sys_download_done,
            )
        }
      } else {
        val failTitle =
          when (target) {
            ProotSetupTarget.UBUNTU -> context.getString(R.string.runtime_notif_ubuntu_fail_title)
            ProotSetupTarget.PACKAGES -> context.getString(R.string.runtime_notif_packages_fail_title)
            ProotSetupTarget.UPDATES -> context.getString(R.string.runtime_notif_updates_fail_title)
            ProotSetupTarget.NONE -> context.getString(R.string.runtime_notif_ubuntu_fail_title)
          }
        Triple(
          failTitle,
          detailMessage?.take(180) ?: context.getString(R.string.runtime_notif_generic_fail_body),
          android.R.drawable.stat_notify_error,
        )
      }

    val notification =
      NotificationCompat.Builder(context, COMPLETION_CHANNEL_ID)
        .setSmallIcon(icon)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setAutoCancel(true)
        .setContentIntent(createLaunchPendingIntent())
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    runCatching { manager.notify(COMPLETION_NOTIFICATION_ID, notification) }
  }

  private fun resetProgressThrottle() {
    lastProgressNotifyMs = 0L
    lastProgressPercent = -1
    lastProgressStage = null
  }

  private fun canPostNotifications(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return runCatching {
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
  }

  private fun ensureChannels(manager: NotificationManager) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    if (manager.getNotificationChannel(PROGRESS_CHANNEL_ID) == null) {
      val progressChannel =
        NotificationChannel(
          PROGRESS_CHANNEL_ID,
          context.getString(R.string.runtime_notif_progress_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = context.getString(R.string.runtime_notif_progress_channel_desc)
          setShowBadge(false)
        }
      manager.createNotificationChannel(progressChannel)
    }
    if (manager.getNotificationChannel(COMPLETION_CHANNEL_ID) == null) {
      val completionChannel =
        NotificationChannel(
          COMPLETION_CHANNEL_ID,
          context.getString(R.string.runtime_notif_complete_channel_name),
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = context.getString(R.string.runtime_notif_complete_channel_desc)
          setShowBadge(true)
        }
      manager.createNotificationChannel(completionChannel)
    }
  }

  private fun createLaunchPendingIntent(): PendingIntent? =
    runCatching {
      val openIntent =
        Intent(context, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      PendingIntent.getActivity(
        context,
        LAUNCH_REQUEST_CODE,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    }.getOrNull()

  companion object {
    const val PROGRESS_CHANNEL_ID = "shellpilot_runtime_progress"
    const val COMPLETION_CHANNEL_ID = "shellpilot_runtime_complete"
    const val PROGRESS_NOTIFICATION_ID = 4101
    const val COMPLETION_NOTIFICATION_ID = 4102
    private const val LAUNCH_REQUEST_CODE = 4103
  }
}
