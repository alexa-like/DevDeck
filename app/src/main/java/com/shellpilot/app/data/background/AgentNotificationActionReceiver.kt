package com.shellpilot.app.data.background

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles quick-action taps from background agent notifications (Accept, Allow Session, Decline,
 * Dismiss) without forcing the user back into the main app.
 */
class AgentNotificationActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent?) {
    val action = intent?.action ?: return
    when (action) {
      ACTION_APPROVE_ONCE -> {
        AgentBackgroundBridge.approveCurrentAlert(allowSession = false)
        cancelAlertNotification(context)
      }
      ACTION_APPROVE_SESSION -> {
        AgentBackgroundBridge.approveCurrentAlert(allowSession = true)
        cancelAlertNotification(context)
      }
      ACTION_DECLINE -> {
        AgentBackgroundBridge.declineCurrentAlert()
        cancelAlertNotification(context)
      }
      ACTION_DISMISS_ALERT -> {
        AgentBackgroundBridge.dismissCurrentAlert()
        cancelAlertNotification(context)
      }
    }
  }

  private fun cancelAlertNotification(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.cancel(AgentBackgroundService.ALERT_NOTIFICATION_ID)
  }

  companion object {
    const val ACTION_APPROVE_ONCE = "com.shellpilot.app.agent.ACTION_APPROVE_ONCE"
    const val ACTION_APPROVE_SESSION = "com.shellpilot.app.agent.ACTION_APPROVE_SESSION"
    const val ACTION_DECLINE = "com.shellpilot.app.agent.ACTION_DECLINE"
    const val ACTION_DISMISS_ALERT = "com.shellpilot.app.agent.ACTION_DISMISS_ALERT"
  }
}
