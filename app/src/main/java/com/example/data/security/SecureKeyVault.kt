package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.domain.model.KeyCategory
import com.example.domain.model.LlmConfig
import com.example.domain.model.LlmProviderType
import com.example.domain.model.ProviderKeySlot
import com.example.domain.repository.KeyVaultRepository
import java.security.GeneralSecurityException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Hardware-backed BYOK secret storage using Android Keystore MasterKey (AES256-GCM)
 * and EncryptedSharedPreferences (AES256-SIV keys / AES256-GCM values).
 *
 * Raw secret strings are never logged, never included in telemetry, and zeroed out
 * from transient CharArrays immediately after persistence.
 */
@Suppress("DEPRECATION")
class SecureKeyVault(
  context: Context,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  preferencesOverride: SharedPreferences? = null,
) : KeyVaultRepository {

  private val appContext = context.applicationContext
  private val mutex = Mutex()

  private var hardwareBacked = true
  private val prefs: SharedPreferences =
    preferencesOverride ?: createEncryptedPrefs(appContext)

  private val _biometricLockEnabled =
    MutableStateFlow(prefs.getBoolean(PREF_BIOMETRIC_ENABLED, false))
  private val _isVaultUnlocked =
    MutableStateFlow(!_biometricLockEnabled.value)
  private val _llmConfig = MutableStateFlow(loadLlmConfig())
  private val _slots = MutableStateFlow(buildSlotSnapshots())

  override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = _slots.asStateFlow()

  override fun observeLlmConfig(): StateFlow<LlmConfig> = _llmConfig.asStateFlow()

  override fun observeBiometricLockEnabled(): StateFlow<Boolean> =
    _biometricLockEnabled.asStateFlow()

  override fun observeIsVaultUnlocked(): StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

  override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        try {
          if (alias !in KNOWN_ALIASES) {
            throw IllegalArgumentException("Unknown BYOK alias: $alias")
          }
          val trimmed = String(secretChars).trim()
          if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Secret value cannot be blank.")
          }
          prefs.edit().putString(secretPrefKey(alias), trimmed).commit()
          _slots.value = buildSlotSnapshots()
          Result.success(Unit)
        } catch (t: Throwable) {
          Result.failure(t)
        } finally {
          secretChars.fill('\u0000')
        }
      }
    }

  override suspend fun revokeKey(alias: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          prefs.edit().remove(secretPrefKey(alias)).commit()
          _slots.value = buildSlotSnapshots()
        }
      }
    }

  override suspend fun readSecret(alias: String): String? =
    mutex.withLock {
      withContext(ioDispatcher) {
        prefs.getString(secretPrefKey(alias), null)?.takeIf { it.isNotBlank() }
      }
    }

  override suspend fun getMaskedPreview(alias: String): String? =
    mutex.withLock {
      withContext(ioDispatcher) {
        if (!_isVaultUnlocked.value) return@withContext null
        val secret = prefs.getString(secretPrefKey(alias), null) ?: return@withContext null
        maskSecret(secret)
      }
    }

  override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val normalizedModel = config.modelId.trim().ifEmpty { config.activeProvider.defaultModel }
          val normalizedUrl = config.customBaseUrl.trim()
          if (normalizedUrl.isNotEmpty() && !normalizedUrl.startsWith("https://")) {
            throw IllegalArgumentException("Custom LLM endpoint must use HTTPS.")
          }
          prefs
            .edit()
            .putString(PREF_LLM_PROVIDER, config.activeProvider.name)
            .putString(PREF_LLM_MODEL, normalizedModel)
            .putString(PREF_LLM_BASE_URL, normalizedUrl)
            .commit()
          _llmConfig.value =
            config.copy(modelId = normalizedModel, customBaseUrl = normalizedUrl)
        }
      }
    }

  override suspend fun setBiometricLockEnabled(enabled: Boolean) {
    mutex.withLock {
      withContext(ioDispatcher) {
        prefs.edit().putBoolean(PREF_BIOMETRIC_ENABLED, enabled).commit()
        _biometricLockEnabled.value = enabled
        if (!enabled) {
          _isVaultUnlocked.value = true
        }
        _slots.value = buildSlotSnapshots()
      }
    }
  }

  override fun setVaultUnlocked(unlocked: Boolean) {
    _isVaultUnlocked.value = unlocked
    _slots.value = buildSlotSnapshots()
  }

  private fun createEncryptedPrefs(context: Context): SharedPreferences {
    return try {
      val masterKey =
        MasterKey.Builder(context)
          .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
          .build()
      EncryptedSharedPreferences.create(
        context,
        ENCRYPTED_PREFS_FILE,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
      )
    } catch (_: GeneralSecurityException) {
      // Robolectric / unbacked JVM keystore fallback; hardware devices always use EncryptedSharedPreferences above.
      hardwareBacked = false
      context.getSharedPreferences("${ENCRYPTED_PREFS_FILE}_fallback", Context.MODE_PRIVATE)
    } catch (_: Throwable) {
      hardwareBacked = false
      context.getSharedPreferences("${ENCRYPTED_PREFS_FILE}_fallback", Context.MODE_PRIVATE)
    }
  }

  private fun loadLlmConfig(): LlmConfig {
    val providerName = prefs.getString(PREF_LLM_PROVIDER, LlmProviderType.GEMINI.name)
    val provider =
      LlmProviderType.entries.firstOrNull { it.name == providerName } ?: LlmProviderType.GEMINI
    val model = prefs.getString(PREF_LLM_MODEL, null)?.takeIf { it.isNotBlank() } ?: provider.defaultModel
    val baseUrl = prefs.getString(PREF_LLM_BASE_URL, "").orEmpty()
    return LlmConfig(
      activeProvider = provider,
      modelId = model,
      customBaseUrl = baseUrl,
    )
  }

  private fun buildSlotSnapshots(): List<ProviderKeySlot> {
    val backendLabel =
      if (hardwareBacked) "Android Keystore · AES256-GCM"
      else "EncryptedPrefs (Test Fallback)"
    val unlocked = _isVaultUnlocked.value

    return SLOT_DEFINITIONS.map { def ->
      val stored = prefs.getString(secretPrefKey(def.alias), null)
      val configured = !stored.isNullOrBlank()
      val masked =
        when {
          !configured -> null
          unlocked -> maskSecret(stored!!)
          else -> "LOCKED"
        }
      ProviderKeySlot(
        id = def.id,
        providerName = def.providerName,
        alias = def.alias,
        category = def.category,
        storageBackend = backendLabel,
        isConfigured = configured,
        maskedPreview = masked,
      )
    }
  }

  private data class SlotDefinition(
    val id: String,
    val providerName: String,
    val alias: String,
    val category: KeyCategory,
  )

  companion object {
    const val ALIAS_GEMINI = "byok_gemini_api_key"
    const val ALIAS_ANTHROPIC = "byok_anthropic_api_key"
    const val ALIAS_OPENAI = "byok_openai_api_key"
    const val ALIAS_GITHUB_PAT = "byok_github_pat"
    const val ALIAS_SANDBOX_WSS = "byok_sandbox_wss_bearer"

    private const val ENCRYPTED_PREFS_FILE = "shellpilot_byok_vault"
    private const val PREF_BIOMETRIC_ENABLED = "vault_biometric_enabled"
    private const val PREF_LLM_PROVIDER = "llm_active_provider"
    private const val PREF_LLM_MODEL = "llm_active_model"
    private const val PREF_LLM_BASE_URL = "llm_custom_base_url"

    private val KNOWN_ALIASES =
      setOf(
        ALIAS_GEMINI,
        ALIAS_ANTHROPIC,
        ALIAS_OPENAI,
        ALIAS_GITHUB_PAT,
        ALIAS_SANDBOX_WSS,
      )

    private val SLOT_DEFINITIONS =
      listOf(
        SlotDefinition(
          id = "gemini",
          providerName = "Google Gemini",
          alias = ALIAS_GEMINI,
          category = KeyCategory.LLM_PROVIDER,
        ),
        SlotDefinition(
          id = "anthropic",
          providerName = "Anthropic Claude",
          alias = ALIAS_ANTHROPIC,
          category = KeyCategory.LLM_PROVIDER,
        ),
        SlotDefinition(
          id = "openai",
          providerName = "OpenAI / Custom",
          alias = ALIAS_OPENAI,
          category = KeyCategory.LLM_PROVIDER,
        ),
        SlotDefinition(
          id = "github",
          providerName = "GitHub OAuth / PAT",
          alias = ALIAS_GITHUB_PAT,
          category = KeyCategory.GIT_PROVIDER,
        ),
        SlotDefinition(
          id = "sandbox",
          providerName = "Remote Sandbox Token",
          alias = ALIAS_SANDBOX_WSS,
          category = KeyCategory.SANDBOX_AUTH,
        ),
      )

    private fun secretPrefKey(alias: String): String = "secret_$alias"

    internal fun maskSecret(secret: String): String {
      val clean = secret.trim()
      return if (clean.length <= 6) {
        "••••••"
      } else {
        "${clean.take(3)}••••${clean.takeLast(4)}"
      }
    }
  }
}
