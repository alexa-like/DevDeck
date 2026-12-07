package com.example.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val activeProjectId: String? = null,
  val sandboxWssUrl: String = "",
  val isMarketTelemetryEnabled: Boolean = false,
  val alwaysAllowAgentChanges: Boolean = false,
)

/**
 * Device-local key-value preferences persisted via Jetpack DataStore Preferences.
 */
class UserPreferencesRepository(
  private val dataStore: DataStore<Preferences>,
) {

  val preferencesFlow: Flow<UserPreferences> =
    dataStore.data.map { prefs ->
      val theme =
        prefs[KEY_THEME_MODE]
          ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
          ?: ThemeMode.SYSTEM
      UserPreferences(
        themeMode = theme,
        activeProjectId = prefs[KEY_ACTIVE_PROJECT_ID],
        sandboxWssUrl = prefs[KEY_SANDBOX_WSS_URL].orEmpty(),
        isMarketTelemetryEnabled = prefs[KEY_MARKET_TELEMETRY_ENABLED] ?: false,
        alwaysAllowAgentChanges = prefs[KEY_ALWAYS_ALLOW_AGENT_CHANGES] ?: false,
      )
    }

  suspend fun setThemeMode(mode: ThemeMode) {
    dataStore.edit { it[KEY_THEME_MODE] = mode.name }
  }

  suspend fun setActiveProjectId(projectId: String) {
    dataStore.edit { it[KEY_ACTIVE_PROJECT_ID] = projectId }
  }

  suspend fun setSandboxWssUrl(url: String) {
    dataStore.edit { it[KEY_SANDBOX_WSS_URL] = url.trim() }
  }

  suspend fun setMarketTelemetryEnabled(enabled: Boolean) {
    dataStore.edit { it[KEY_MARKET_TELEMETRY_ENABLED] = enabled }
  }

  suspend fun setAlwaysAllowAgentChanges(enabled: Boolean) {
    dataStore.edit { it[KEY_ALWAYS_ALLOW_AGENT_CHANGES] = enabled }
  }

  companion object {
    private val storesByPath = java.util.concurrent.ConcurrentHashMap<String, DataStore<Preferences>>()

    fun create(context: Context): UserPreferencesRepository {
      val appContext = context.applicationContext
      val key = appContext.filesDir.canonicalPath
      val store =
        storesByPath[key]
          ?: synchronized(storesByPath) {
            storesByPath.getOrPut(key) {
              PreferenceDataStoreFactory.create(
                produceFile = {
                  appContext.preferencesDataStoreFile("shellpilot_user_prefs")
                }
              )
            }
          }
      return UserPreferencesRepository(store)
    }

    private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
    private val KEY_ACTIVE_PROJECT_ID = stringPreferencesKey("active_project_id")
    private val KEY_SANDBOX_WSS_URL = stringPreferencesKey("sandbox_wss_url")
    private val KEY_MARKET_TELEMETRY_ENABLED = booleanPreferencesKey("market_telemetry_enabled")
    private val KEY_ALWAYS_ALLOW_AGENT_CHANGES = booleanPreferencesKey("always_allow_agent_changes")
  }
}
