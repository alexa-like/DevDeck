package com.shellpilot.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ShellPilotApplication : Application() {

  private val appScope =
    CoroutineScope(
      SupervisorJob() +
        Dispatchers.IO +
        CoroutineExceptionHandler { _, t ->
          Log.e("ShellPilotApplication", "Unhandled appScope error", t)
        }
    )
  private var startedActivityCount = 0

  override fun onCreate() {
    super.onCreate()
    AgentBackgroundBridge.setAppInForeground(false, null)

    appScope.launch {
      runCatching { UserPreferencesRepository.create(applicationContext).preferencesFlow.first() }
        .getOrNull()
        ?.let { prefs ->
          AgentBackgroundBridge.updateJarvisConfig(prefs.jarvisConfig, applicationContext)
        }
    }

    registerActivityLifecycleCallbacks(
      object : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) {
          startedActivityCount += 1
          AgentBackgroundBridge.setAppInForeground(startedActivityCount > 0, applicationContext)
        }

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) {
          startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
          AgentBackgroundBridge.setAppInForeground(startedActivityCount > 0, applicationContext)
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
      }
    )
  }
}
