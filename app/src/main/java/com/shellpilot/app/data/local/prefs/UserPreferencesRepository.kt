package com.shellpilot.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale
import com.shellpilot.app.ui.theme.DEFAULT_THEME_ID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val themeId: String = DEFAULT_THEME_ID,
  val activeProjectId: String? = null,
  val activeChatId: String? = null,
  val sandboxWssUrl: String = "",
  val isMarketTelemetryEnabled: Boolean = false,
  val alwaysAllowAgentChanges: Boolean = false,
  val accentPreset: UiAccentPreset = UiAccentPreset.MONOCHROME,
  val fontScale: UiFontScale = UiFontScale.STANDARD,
  val chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.CARD,
  val routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  val accountProfile: AccountProfile = AccountProfile(),
  val floatingSwitcherXFraction: Float = 1.0f,
  val floatingSwitcherYFraction: Float = 0.5f,
  val jarvisConfig: JarvisConfig = JarvisConfig(),
  val sharedBackendUrl: String = "",
  val cliProviderConfigsJson: String = "",
  val claudeSessionsJson: String = "",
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
      val accent =
        prefs[KEY_ACCENT_PRESET]
          ?.let { name -> UiAccentPreset.entries.firstOrNull { it.name == name } }
          ?: UiAccentPreset.MONOCHROME
      val fontScale =
        prefs[KEY_FONT_SCALE]
          ?.let { name -> UiFontScale.entries.firstOrNull { it.name == name } }
          ?: UiFontScale.STANDARD
      val bubbleStyle =
        prefs[KEY_CHAT_BUBBLE_STYLE]
          ?.let { name -> ChatBubbleStyle.entries.firstOrNull { it.name == name } }
          ?: ChatBubbleStyle.CARD
      val routingPreference =
        prefs[KEY_ROUTING_PREFERENCE]
          ?.let { name -> RoutingPreference.entries.firstOrNull { it.name == name } }
          ?: RoutingPreference.BALANCED
      val account =
        AccountProfile(
          username = prefs[KEY_ACCOUNT_USERNAME]?.takeIf { it.isNotBlank() } ?: "Operator",
          bio = prefs[KEY_ACCOUNT_BIO] ?: "Autonomous coding & terminal workspace",
          avatarPreset = prefs[KEY_ACCOUNT_AVATAR_PRESET] ?: 0,
        )
      UserPreferences(
        themeMode = theme,
        themeId = prefs[KEY_ACTIVE_THEME_ID] ?: DEFAULT_THEME_ID,
        activeProjectId = prefs[KEY_ACTIVE_PROJECT_ID],
        activeChatId = prefs[KEY_ACTIVE_CHAT_ID],
        sandboxWssUrl = prefs[KEY_SANDBOX_WSS_URL].orEmpty(),
        isMarketTelemetryEnabled = prefs[KEY_MARKET_TELEMETRY_ENABLED] ?: false,
        alwaysAllowAgentChanges = prefs[KEY_ALWAYS_ALLOW_AGENT_CHANGES] ?: false,
        accentPreset = accent,
        fontScale = fontScale,
        chatBubbleStyle = bubbleStyle,
        routingPreference = routingPreference,
        accountProfile = account,
        floatingSwitcherXFraction = (prefs[KEY_FLOATING_SWITCHER_X] ?: 1.0f).coerceIn(0f, 1f),
        floatingSwitcherYFraction = (prefs[KEY_FLOATING_SWITCHER_Y] ?: 0.5f).coerceIn(0f, 1f),
        jarvisConfig =
          JarvisConfig(
            isEnabled = prefs[KEY_JARVIS_ENABLED] ?: true,
            wakeWordEnabled = prefs[KEY_JARVIS_WAKE_WORD] ?: true,
            wakeWordPhrase = prefs[KEY_JARVIS_WAKE_PHRASE] ?: "hey jarvis",
            voiceOutputEnabled = prefs[KEY_JARVIS_VOICE_OUTPUT] ?: true,
            voiceName = prefs[KEY_JARVIS_VOICE_NAME] ?: "en-US-default",
            autoExecuteMid = prefs[KEY_JARVIS_AUTO_MID] ?: true,
            autoExecuteCritical = prefs[KEY_JARVIS_AUTO_CRITICAL] ?: false,
            speechRate = (prefs[KEY_JARVIS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f),
            modelSelectionSerialized = prefs[KEY_JARVIS_MODEL_SELECTION] ?: "global_auto",
            backgroundListeningEnabled = prefs[KEY_JARVIS_BACKGROUND_LISTENING] ?: false,
            systemOverlayEnabled = prefs[KEY_JARVIS_SYSTEM_OVERLAY] ?: true,
            backgroundAgentExecutionEnabled = prefs[KEY_JARVIS_BACKGROUND_AGENT] ?: true,
            hudXFraction = (prefs[KEY_JARVIS_HUD_X] ?: 0.94f).coerceIn(0f, 1f),
            hudYFraction = (prefs[KEY_JARVIS_HUD_Y] ?: 0.16f).coerceIn(0f, 1f),
          ),
        sharedBackendUrl = prefs[KEY_SHARED_BACKEND_URL].orEmpty(),
        cliProviderConfigsJson = prefs[KEY_CLI_PROVIDER_CONFIGS_JSON].orEmpty(),
        claudeSessionsJson = prefs[KEY_CLAUDE_SESSIONS_JSON].orEmpty(),
      )
    }

  suspend fun setThemeMode(mode: ThemeMode) {
    dataStore.edit { it[KEY_THEME_MODE] = mode.name }
  }

  suspend fun setThemeId(themeId: String) {
    dataStore.edit { it[KEY_ACTIVE_THEME_ID] = themeId }
  }

  suspend fun setActiveProjectId(projectId: String) {
    dataStore.edit { it[KEY_ACTIVE_PROJECT_ID] = projectId }
  }

  suspend fun setActiveChatId(chatId: String) {
    dataStore.edit { it[KEY_ACTIVE_CHAT_ID] = chatId }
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

  suspend fun setAccentPreset(preset: UiAccentPreset) {
    dataStore.edit { it[KEY_ACCENT_PRESET] = preset.name }
  }

  suspend fun setFontScale(scale: UiFontScale) {
    dataStore.edit { it[KEY_FONT_SCALE] = scale.name }
  }

  suspend fun setChatBubbleStyle(style: ChatBubbleStyle) {
    dataStore.edit { it[KEY_CHAT_BUBBLE_STYLE] = style.name }
  }

  suspend fun setRoutingPreference(preference: RoutingPreference) {
    dataStore.edit { it[KEY_ROUTING_PREFERENCE] = preference.name }
  }

  suspend fun setAccountProfile(profile: AccountProfile) {
    dataStore.edit {
      it[KEY_ACCOUNT_USERNAME] = profile.username.trim().ifEmpty { "Operator" }
      it[KEY_ACCOUNT_BIO] = profile.bio.trim()
      it[KEY_ACCOUNT_AVATAR_PRESET] = profile.avatarPreset.coerceIn(0, 5)
    }
  }

  suspend fun setFloatingSwitcherPosition(xFraction: Float, yFraction: Float) {
    dataStore.edit {
      it[KEY_FLOATING_SWITCHER_X] = xFraction.coerceIn(0f, 1f)
      it[KEY_FLOATING_SWITCHER_Y] = yFraction.coerceIn(0f, 1f)
    }
  }

  suspend fun setJarvisConfig(config: JarvisConfig) {
    dataStore.edit {
      it[KEY_JARVIS_ENABLED] = config.isEnabled
      it[KEY_JARVIS_WAKE_WORD] = config.wakeWordEnabled
      it[KEY_JARVIS_WAKE_PHRASE] = config.wakeWordPhrase.trim().ifEmpty { "hey jarvis" }
      it[KEY_JARVIS_VOICE_OUTPUT] = config.voiceOutputEnabled
      it[KEY_JARVIS_VOICE_NAME] = config.voiceName
      it[KEY_JARVIS_AUTO_MID] = config.autoExecuteMid
      it[KEY_JARVIS_AUTO_CRITICAL] = config.autoExecuteCritical
      it[KEY_JARVIS_SPEECH_RATE] = config.speechRate.coerceIn(0.5f, 2.0f)
      it[KEY_JARVIS_MODEL_SELECTION] = config.modelSelectionSerialized.ifBlank { "global_auto" }
      it[KEY_JARVIS_BACKGROUND_LISTENING] = config.backgroundListeningEnabled
      it[KEY_JARVIS_SYSTEM_OVERLAY] = config.systemOverlayEnabled
      it[KEY_JARVIS_BACKGROUND_AGENT] = config.backgroundAgentExecutionEnabled
      it[KEY_JARVIS_HUD_X] = config.hudXFraction.coerceIn(0f, 1f)
      it[KEY_JARVIS_HUD_Y] = config.hudYFraction.coerceIn(0f, 1f)
    }
  }

  suspend fun setSharedBackendUrl(url: String) {
    dataStore.edit { it[KEY_SHARED_BACKEND_URL] = url.trim().trimEnd('/') }
  }

  suspend fun setCliProviderConfigsJson(json: String) {
    dataStore.edit { it[KEY_CLI_PROVIDER_CONFIGS_JSON] = json }
  }

  suspend fun getClaudeSessionId(chatId: String): String? {
    val cleanId = chatId.trim()
    if (cleanId.isEmpty()) return null
    val raw = preferencesFlow.first().claudeSessionsJson
    if (raw.isBlank()) return null
    return runCatching {
      JSONObject(raw).optString(cleanId, "").trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
  }

  suspend fun setClaudeSessionId(chatId: String, sessionId: String) {
    val cleanChat = chatId.trim()
    val cleanSession = sessionId.trim()
    if (cleanChat.isEmpty() || cleanSession.isEmpty()) return
    dataStore.edit { prefs ->
      val existing = prefs[KEY_CLAUDE_SESSIONS_JSON].orEmpty()
      val obj = runCatching { if (existing.isBlank()) JSONObject() else JSONObject(existing) }.getOrElse { JSONObject() }
      obj.put(cleanChat, cleanSession)
      prefs[KEY_CLAUDE_SESSIONS_JSON] = obj.toString()
    }
  }

  suspend fun clearClaudeSessionId(chatId: String) {
    val cleanChat = chatId.trim()
    if (cleanChat.isEmpty()) return
    dataStore.edit { prefs ->
      val existing = prefs[KEY_CLAUDE_SESSIONS_JSON].orEmpty()
      if (existing.isBlank()) return@edit
      val obj = runCatching { JSONObject(existing) }.getOrNull() ?: return@edit
      obj.remove(cleanChat)
      prefs[KEY_CLAUDE_SESSIONS_JSON] = obj.toString()
    }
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
    private val KEY_ACTIVE_THEME_ID = stringPreferencesKey("active_theme_id")
    private val KEY_ACTIVE_PROJECT_ID = stringPreferencesKey("active_project_id")
    private val KEY_ACTIVE_CHAT_ID = stringPreferencesKey("active_chat_id")
    private val KEY_SANDBOX_WSS_URL = stringPreferencesKey("sandbox_wss_url")
    private val KEY_MARKET_TELEMETRY_ENABLED = booleanPreferencesKey("market_telemetry_enabled")
    private val KEY_ALWAYS_ALLOW_AGENT_CHANGES = booleanPreferencesKey("always_allow_agent_changes")
    private val KEY_ACCENT_PRESET = stringPreferencesKey("ui_accent_preset")
    private val KEY_FONT_SCALE = stringPreferencesKey("ui_font_scale")
    private val KEY_CHAT_BUBBLE_STYLE = stringPreferencesKey("ui_chat_bubble_style")
    private val KEY_ROUTING_PREFERENCE = stringPreferencesKey("llm_routing_preference")
    private val KEY_ACCOUNT_USERNAME = stringPreferencesKey("account_username")
    private val KEY_ACCOUNT_BIO = stringPreferencesKey("account_bio")
    private val KEY_ACCOUNT_AVATAR_PRESET = intPreferencesKey("account_avatar_preset")
    private val KEY_FLOATING_SWITCHER_X = floatPreferencesKey("floating_switcher_x")
    private val KEY_FLOATING_SWITCHER_Y = floatPreferencesKey("floating_switcher_y")
    private val KEY_JARVIS_ENABLED = booleanPreferencesKey("jarvis_enabled")
    private val KEY_JARVIS_WAKE_WORD = booleanPreferencesKey("jarvis_wake_word")
    private val KEY_JARVIS_WAKE_PHRASE = stringPreferencesKey("jarvis_wake_phrase")
    private val KEY_JARVIS_VOICE_OUTPUT = booleanPreferencesKey("jarvis_voice_output")
    private val KEY_JARVIS_VOICE_NAME = stringPreferencesKey("jarvis_voice_name")
    private val KEY_JARVIS_AUTO_MID = booleanPreferencesKey("jarvis_auto_mid")
    private val KEY_JARVIS_AUTO_CRITICAL = booleanPreferencesKey("jarvis_auto_critical")
    private val KEY_JARVIS_SPEECH_RATE = floatPreferencesKey("jarvis_speech_rate")
    private val KEY_JARVIS_MODEL_SELECTION = stringPreferencesKey("jarvis_model_selection")
    private val KEY_JARVIS_BACKGROUND_LISTENING = booleanPreferencesKey("jarvis_background_listening")
    private val KEY_JARVIS_SYSTEM_OVERLAY = booleanPreferencesKey("jarvis_system_overlay")
    private val KEY_JARVIS_BACKGROUND_AGENT = booleanPreferencesKey("jarvis_background_agent")
    private val KEY_JARVIS_HUD_X = floatPreferencesKey("jarvis_hud_x")
    private val KEY_JARVIS_HUD_Y = floatPreferencesKey("jarvis_hud_y")
    private val KEY_SHARED_BACKEND_URL = stringPreferencesKey("shared_backend_url")
    private val KEY_CLI_PROVIDER_CONFIGS_JSON = stringPreferencesKey("cli_provider_configs_json")
    private val KEY_CLAUDE_SESSIONS_JSON = stringPreferencesKey("claude_sessions_json")
  }
}
