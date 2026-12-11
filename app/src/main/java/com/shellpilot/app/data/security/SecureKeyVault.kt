package com.shellpilot.app.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.KeyCategory
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelCategory
import com.shellpilot.app.domain.model.ModelCategoryClassifier
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ModelTierClassifier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.PRECONFIGURED_SANDBOX_PROVIDERS
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderCatalogEntry
import com.shellpilot.app.domain.model.ProviderFreeCategory
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.security.GeneralSecurityException
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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
  @Volatile
  private var remoteCatalogOverrides: Map<String, ProviderCatalogEntry> = emptyMap()
  @Volatile
  private var cliBackedProviders: List<SavedProviderConfig> = emptyList()

  override val clientInstanceId: String by lazy {
    synchronized(this) {
      val existing = prefs.getString(PREF_CLIENT_INSTANCE_ID, null)
      if (!existing.isNullOrBlank()) {
        existing
      } else {
        val newId = "sp_" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        prefs.edit().putString(PREF_CLIENT_INSTANCE_ID, newId).commit()
        newId
      }
    }
  }

  private val _biometricLockEnabled =
    MutableStateFlow(prefs.getBoolean(PREF_BIOMETRIC_ENABLED, false))
  private val _isVaultUnlocked =
    MutableStateFlow(!_biometricLockEnabled.value)
  private val _llmConfig = MutableStateFlow(loadLlmConfig())
  private val _slots = MutableStateFlow(buildSlotSnapshots())
  private val _providerConfigs = MutableStateFlow(buildProviderConfigs())
  private val _chatModelSelection =
    MutableStateFlow(
      ChatModelSelection.deserialize(
        prefs.getString(PREF_CHAT_MODEL_SELECTION, null),
        _providerConfigs.value,
      )
    )
  private val _sandboxProviders = MutableStateFlow(buildSandboxProviders())
  private val _activeSandboxProviderId =
    MutableStateFlow(loadActiveSandboxProviderId(_sandboxProviders.value))

  override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = _slots.asStateFlow()

  override fun observeLlmConfig(): StateFlow<LlmConfig> = _llmConfig.asStateFlow()

  override fun observeBiometricLockEnabled(): StateFlow<Boolean> =
    _biometricLockEnabled.asStateFlow()

  override fun observeIsVaultUnlocked(): StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

  override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> =
    _providerConfigs.asStateFlow()

  override fun observeChatModelSelection(): StateFlow<ChatModelSelection> =
    _chatModelSelection.asStateFlow()

  override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> =
    _sandboxProviders.asStateFlow()

  override fun observeActiveSandboxProviderId(): StateFlow<String> =
    _activeSandboxProviderId.asStateFlow()

  override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        try {
          if (!isAllowedAlias(alias)) {
            throw IllegalArgumentException("Unknown BYOK alias: $alias")
          }
          val trimmed = String(secretChars).trim()
          if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Secret value cannot be blank.")
          }
          prefs.edit().putString(secretPrefKey(alias), trimmed).commit()
          seedDefaultEnabledModelsForAliasLocked(alias)
          refreshStateLocked()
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
          revokeAliasLocked(alias = alias, providerIdHint = null)
        }
      }
    }

  override suspend fun addProviderApiKey(
    providerId: String,
    label: String,
    secretChars: CharArray,
  ): Result<ProviderApiKeyEntry> =
    mutex.withLock {
      withContext(ioDispatcher) {
        try {
          val trimmed = String(secretChars).trim()
          require(trimmed.isNotEmpty()) { "API key cannot be blank." }
          val targetProvider =
            _providerConfigs.value.firstOrNull { it.providerId == providerId }
              ?: throw IllegalArgumentException("Unknown provider '$providerId'.")

          val primaryAlias =
            PRECONFIGURED_PROVIDERS.firstOrNull { it.id == providerId }?.keystoreAlias
              ?: loadCustomProviderDefsLocked().firstOrNull { it.providerId == providerId }?.keystoreAlias
              ?: targetProvider.keystoreAlias

          val metadataMap = loadProviderMetadataLocked().toMutableMap()
          val existingMeta = metadataMap[providerId] ?: ProviderModelMetadata()
          val activeSlots = resolveActiveKeySlotsLocked(primaryAlias, existingMeta).toMutableList()

          val primaryInUse =
            activeSlots.any { it.alias == primaryAlias } ||
              !prefs.getString(secretPrefKey(primaryAlias), null).isNullOrBlank()
          val chosenAlias =
            if (!primaryInUse) {
              primaryAlias
            } else {
              generateUniqueMultiKeyAlias(providerId, activeSlots.map { it.alias }.toSet())
            }
          require(isAllowedAlias(chosenAlias)) { "Invalid BYOK alias generated: $chosenAlias" }

          val nextIndex = activeSlots.size + 1
          val cleanLabel = label.trim().ifEmpty { "Key #$nextIndex" }
          val keyId =
            if (chosenAlias == primaryAlias && activeSlots.isEmpty()) "primary"
            else "key_${System.currentTimeMillis()}_$nextIndex"

          prefs.edit().putString(secretPrefKey(chosenAlias), trimmed).commit()
          activeSlots.add(
            StoredKeySlotMeta(
              keyId = keyId,
              alias = chosenAlias,
              label = cleanLabel,
            )
          )
          val seededEnabled =
            if (existingMeta.enabledModelIds.isNotEmpty()) existingMeta.enabledModelIds
            else defaultAutoEnableModelIdsForProviderLocked(providerId)
          metadataMap[providerId] =
            existingMeta.copy(
              keySlots = activeSlots,
              enabledModelIds = seededEnabled,
            )
          saveProviderMetadataLocked(metadataMap)
          refreshStateLocked()

          val refreshed = _providerConfigs.value.first { it.providerId == providerId }
          Result.success(refreshed.apiKeys.first { it.alias == chosenAlias })
        } catch (t: Throwable) {
          Result.failure(t)
        } finally {
          secretChars.fill('\u0000')
        }
      }
    }

  override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          revokeAliasLocked(alias = alias, providerIdHint = providerId)
        }
      }
    }

  override suspend fun setProviderKeyRoutingMode(
    providerId: String,
    mode: ProviderKeyRoutingMode,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          map[providerId] = existing.copy(keyRoutingMode = mode)
          saveProviderMetadataLocked(map)
          refreshStateLocked()
        }
      }
    }

  override suspend fun updateKeyTestStatus(
    providerId: String,
    alias: String,
    success: Boolean,
    message: String?,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val primaryAlias =
            PRECONFIGURED_PROVIDERS.firstOrNull { it.id == providerId }?.keystoreAlias
              ?: loadCustomProviderDefsLocked().firstOrNull { it.providerId == providerId }?.keystoreAlias
              ?: return@runCatching
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          val slots = resolveActiveKeySlotsLocked(primaryAlias, existing).map { slot ->
            if (slot.alias == alias) {
              slot.copy(lastTestSuccess = success, lastTestMessage = message)
            } else {
              slot
            }
          }
          map[providerId] = existing.copy(keySlots = slots)
          saveProviderMetadataLocked(map)
          refreshStateLocked()
        }
      }
    }

  private fun revokeAliasLocked(alias: String, providerIdHint: String?) {
    prefs.edit().remove(secretPrefKey(alias)).commit()

    val metadataMap = loadProviderMetadataLocked().toMutableMap()
    var mutatedMetadata = false
    val keysToScan =
      if (providerIdHint != null) listOf(providerIdHint) else metadataMap.keys.toList()
    for (pid in keysToScan) {
      val meta = metadataMap[pid] ?: continue
      val filtered = meta.keySlots.filterNot { it.alias == alias }
      if (filtered.size != meta.keySlots.size) {
        metadataMap[pid] = meta.copy(keySlots = filtered)
        mutatedMetadata = true
      }
    }
    if (mutatedMetadata) {
      saveProviderMetadataLocked(metadataMap)
    }

    refreshStateLocked()

    val currentSel = _chatModelSelection.value
    val selectedProviderId =
      when (currentSel) {
        is ChatModelSelection.ProviderAuto -> currentSel.providerId
        is ChatModelSelection.SpecificModel -> currentSel.providerId
        is ChatModelSelection.GlobalAuto -> null
      }
    if (selectedProviderId != null) {
      val affectedProvider =
        _providerConfigs.value.firstOrNull { it.providerId == selectedProviderId }
      if (
        affectedProvider != null &&
          affectedProvider.requiresApiKey &&
          !affectedProvider.isKeyConfigured
      ) {
        persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
      }
    }

    val affectedSandbox =
      _sandboxProviders.value.firstOrNull {
        it.keystoreAlias == alias || it.secondaryKeystoreAlias == alias
      }
    if (
      affectedSandbox != null &&
        affectedSandbox.providerId == _activeSandboxProviderId.value &&
        !affectedSandbox.isReadyToActivate
    ) {
      persistActiveSandboxProviderLocked(DEFAULT_SANDBOX_PROVIDER_ID)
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
          if (normalizedUrl.isNotEmpty() && !isValidEndpointUrl(normalizedUrl)) {
            throw IllegalArgumentException("Custom LLM endpoint must use HTTPS.")
          }
          prefs
            .edit()
            .putString(PREF_LLM_PROVIDER, config.activeProvider.name)
            .putString(PREF_LLM_MODEL, normalizedModel)
            .putString(PREF_LLM_BASE_URL, normalizedUrl)
            .commit()
          val normalizedConfig = config.copy(modelId = normalizedModel, customBaseUrl = normalizedUrl)
          _llmConfig.value = normalizedConfig

          val mappedProviderId = mapLegacyProviderId(config.activeProvider)
          val provider = _providerConfigs.value.firstOrNull { it.providerId == mappedProviderId }
          if (provider != null) {
            persistChatSelectionLocked(
              ChatModelSelection.SpecificModel(
                providerId = provider.providerId,
                providerName = provider.displayName,
                modelId = normalizedModel,
              )
            )
          }
        }
      }
    }

  override suspend fun saveCustomProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
    protocol: LlmProviderType,
    defaultModel: String,
  ): Result<SavedProviderConfig> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanName = displayName.trim()
          require(cleanName.isNotEmpty()) { "Provider name cannot be blank." }
          val cleanUrl = baseUrl.trim().trimEnd('/')
          require(isValidEndpointUrl(cleanUrl)) {
            "Provider Base Endpoint URL must use HTTPS (or http://localhost / http://127.0.0.1 for local testing)."
          }

          val existingList = loadCustomProviderDefsLocked().toMutableList()
          val slug = ChatModelSelection.toSlug(cleanName)
          val resolvedId =
            providerId?.takeIf { it.isNotBlank() }
              ?: generateUniqueCustomProviderId(slug, existingList.map { it.providerId }.toSet())
          val sanitizedId = resolvedId.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
          val alias = "byok_custom_$sanitizedId"
          val existingDef = existingList.firstOrNull { it.providerId == resolvedId }
          val resolvedDefaultModel =
            defaultModel.trim().ifEmpty { existingDef?.defaultModel ?: protocol.defaultModel }

          val newDef =
            CustomProviderDef(
              providerId = resolvedId,
              displayName = cleanName,
              slug = slug,
              protocol = protocol,
              baseUrl = cleanUrl,
              keystoreAlias = existingDef?.keystoreAlias ?: alias,
              defaultModel = resolvedDefaultModel,
            )

          val idx = existingList.indexOfFirst { it.providerId == resolvedId }
          if (idx >= 0) existingList[idx] = newDef else existingList.add(newDef)
          saveCustomProviderDefsLocked(existingList)
          refreshStateLocked()
          _providerConfigs.value.first { it.providerId == resolvedId }
        }
      }
    }

  override suspend fun updateProviderBaseUrl(
    providerId: String,
    baseUrl: String,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanUrl = baseUrl.trim().trimEnd('/')
          require(isValidEndpointUrl(cleanUrl)) {
            "Provider Endpoint URL must use HTTPS (or http://localhost / http://127.0.0.1 for local testing)."
          }
          val entry = PRECONFIGURED_PROVIDERS.firstOrNull { it.id == providerId }
            ?: throw IllegalArgumentException("Unknown preconfigured provider '$providerId'.")
          require(entry.allowsCustomBaseUrl) {
            "Endpoint URL is fixed for ${entry.displayName}."
          }
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          val overrideValue = if (cleanUrl == entry.defaultBaseUrl) null else cleanUrl
          map[providerId] = existing.copy(customBaseUrl = overrideValue)
          saveProviderMetadataLocked(map)
          refreshStateLocked()
        }
      }
    }

  override suspend fun deleteCustomProvider(providerId: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existingList = loadCustomProviderDefsLocked().toMutableList()
          val target =
            existingList.firstOrNull { it.providerId == providerId }
              ?: throw IllegalArgumentException("Custom provider '$providerId' not found.")
          existingList.removeAll { it.providerId == providerId }
          saveCustomProviderDefsLocked(existingList)

          val metadataMap = loadProviderMetadataLocked().toMutableMap()
          val removedMeta = metadataMap.remove(providerId)
          saveProviderMetadataLocked(metadataMap)

          val editor = prefs.edit().remove(secretPrefKey(target.keystoreAlias))
          removedMeta?.keySlots?.forEach { slot ->
            editor.remove(secretPrefKey(slot.alias))
          }
          editor.commit()
          refreshStateLocked()

          val currentSel = _chatModelSelection.value
          if (
            (currentSel is ChatModelSelection.ProviderAuto && currentSel.providerId == providerId) ||
              (currentSel is ChatModelSelection.SpecificModel && currentSel.providerId == providerId)
          ) {
            persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
          }
        }
      }
    }

  override suspend fun updateProviderFetchedModels(
    providerId: String,
    models: List<ProviderModelInfo>,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          val previousStatusById = existing.fetchedModels.associateBy { it.id }
          val manualModels = existing.fetchedModels.filter { it.isManual }
          val mergedFetched =
            models.distinctBy { it.id }.map { incoming ->
              val prev = previousStatusById[incoming.id]
              val preserved =
                if (prev != null && incoming.testStatus == ModelTestStatus.UNTESTED) {
                  incoming.copy(
                    testStatus = prev.testStatus,
                    testMessage = prev.testMessage,
                    lastLatencyMs = prev.lastLatencyMs,
                    lastTestedAtMs = prev.lastTestedAtMs,
                    isAlwaysFree = incoming.isAlwaysFree || prev.isAlwaysFree,
                  )
                } else {
                  incoming.copy(isAlwaysFree = incoming.isAlwaysFree || (prev?.isAlwaysFree == true))
                }
              if (prev?.isManual == true) preserved.copy(isManual = true) else preserved
            }
          val fetchedIds = mergedFetched.map { it.id }.toSet()
          val mergedModels = manualModels.filterNot { it.id in fetchedIds } + mergedFetched
          map[providerId] = existing.copy(fetchedModels = mergedModels)
          saveProviderMetadataLocked(map)
          refreshStateLocked()
        }
      }
    }

  override suspend fun updateProviderEnabledModels(
    providerId: String,
    enabledModelIds: List<String>,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanedRaw = enabledModelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
          val cleaned =
            if (providerId == "kilo-gateway-free" && cleanedRaw.isEmpty()) {
              listOf("kilo-auto/free")
            } else {
              cleanedRaw
            }
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          map[providerId] = existing.copy(enabledModelIds = cleaned)
          saveProviderMetadataLocked(map)
          refreshStateLocked()

          val currentSel = _chatModelSelection.value
          if (
            currentSel is ChatModelSelection.ProviderAuto &&
              currentSel.providerId == providerId &&
              cleaned.size <= 1
          ) {
            val provider = _providerConfigs.value.firstOrNull { it.providerId == providerId }
            if (provider != null && cleaned.size == 1) {
              persistChatSelectionLocked(
                ChatModelSelection.SpecificModel(
                  providerId = provider.providerId,
                  providerName = provider.displayName,
                  modelId = cleaned.first(),
                )
              )
            } else {
              persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
            }
          }
        }
      }
    }

  override suspend fun updateModelTestStatus(
    providerId: String,
    modelId: String,
    status: ModelTestStatus,
    message: String?,
  ): Result<Unit> =
    updateModelProbeResult(
      providerId = providerId,
      modelId = modelId,
      status = status,
      message = message,
      latencyMs = null,
      testedAtMs = null,
    )

  override suspend fun updateModelProbeResult(
    providerId: String,
    modelId: String,
    status: ModelTestStatus,
    message: String?,
    latencyMs: Long?,
    testedAtMs: Long?,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanModelId = modelId.trim()
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          val catalogEntry =
            remoteCatalogOverrides[providerId]
              ?: PRECONFIGURED_PROVIDERS.firstOrNull { it.id == providerId }
          val cliEntry = cliBackedProviders.firstOrNull { it.providerId == providerId }
          val baseList =
            if (existing.fetchedModels.isNotEmpty()) {
              existing.fetchedModels
            } else {
              catalogEntry?.defaultModels ?: cliEntry?.fetchedModels.orEmpty()
            }
          var matched = false
          val resolvedTestedAt =
            testedAtMs
              ?: if (status == ModelTestStatus.PASSED || status == ModelTestStatus.FAILED) {
                System.currentTimeMillis()
              } else {
                null
              }
          val updatedModels =
            baseList.map { item ->
              if (item.id == cleanModelId) {
                matched = true
                item.copy(
                  testStatus = status,
                  testMessage = message,
                  lastLatencyMs = latencyMs ?: item.lastLatencyMs,
                  lastTestedAtMs = resolvedTestedAt ?: item.lastTestedAtMs,
                )
              } else {
                item
              }
            }.let { list ->
              if (matched || cleanModelId.isEmpty()) {
                list
              } else {
                val (tier, pricingLabel) = ModelTierClassifier.classify(providerId, cleanModelId)
                val synthesized =
                  ProviderModelInfo(
                    id = cleanModelId,
                    displayName = cleanModelId,
                    testStatus = status,
                    testMessage = message,
                    tier = tier,
                    pricingLabel = pricingLabel,
                    categories = ModelCategoryClassifier.classify(cleanModelId, cleanModelId, tier),
                    isAlwaysFree = catalogEntry?.requiresApiKey == false || tier == ModelTier.FREE,
                    lastLatencyMs = latencyMs,
                    lastTestedAtMs = resolvedTestedAt,
                  )
                list + synthesized
              }
            }
          map[providerId] = existing.copy(fetchedModels = updatedModels)
          saveProviderMetadataLocked(map)
          refreshStateLocked()
        }
      }
    }

  private fun seedDefaultEnabledModelsForAliasLocked(alias: String) {
    val catalogEntry = PRECONFIGURED_PROVIDERS.firstOrNull { it.keystoreAlias == alias } ?: return
    val map = loadProviderMetadataLocked().toMutableMap()
    val existing = map[catalogEntry.id] ?: ProviderModelMetadata()
    if (existing.enabledModelIds.isEmpty()) {
      val defaults = defaultAutoEnableModelIdsForProviderLocked(catalogEntry.id)
      if (defaults.isNotEmpty()) {
        map[catalogEntry.id] = existing.copy(enabledModelIds = defaults)
        saveProviderMetadataLocked(map)
      }
    }
  }

  private fun defaultAutoEnableModelIdsForProviderLocked(providerId: String): List<String> {
    val entry =
      remoteCatalogOverrides[providerId]
        ?: PRECONFIGURED_PROVIDERS.firstOrNull { it.id == providerId }
        ?: return emptyList()
    return (
      entry.defaultModels.filter { it.isAlwaysFree || it.tier == ModelTier.FREE }.map { it.id } +
        entry.defaultModel
    )
      .filter { it.isNotBlank() }
      .distinct()
  }

  override suspend fun addManualProviderModel(
    providerId: String,
    modelId: String,
    displayName: String?,
  ): Result<ProviderModelInfo> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanId = modelId.trim()
          require(cleanId.isNotEmpty()) { "Enter a valid model ID (e.g., gpt-4.1-mini or claude-sonnet-4)." }
          val cleanDisplay = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: cleanId
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: ProviderModelMetadata()
          require(existing.fetchedModels.none { it.id.equals(cleanId, ignoreCase = true) }) {
            "Model '$cleanId' already exists in this provider."
          }
          val (tier, pricingLabel) = ModelTierClassifier.classify(providerId, cleanId)
          val categories =
            ModelCategoryClassifier.classify(
              modelId = cleanId,
              displayName = cleanDisplay,
              tier = tier,
            )
          val created =
            ProviderModelInfo(
              id = cleanId,
              displayName = cleanDisplay,
              tier = tier,
              pricingLabel = pricingLabel,
              categories = categories,
              isManual = true,
            )
          val updatedFetched = listOf(created) + existing.fetchedModels
          val updatedEnabled = (existing.enabledModelIds + cleanId).distinct()
          map[providerId] =
            existing.copy(
              fetchedModels = updatedFetched,
              enabledModelIds = updatedEnabled,
            )
          saveProviderMetadataLocked(map)
          refreshStateLocked()
          created
        }
      }
    }

  override suspend fun removeManualProviderModel(
    providerId: String,
    modelId: String,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanId = modelId.trim()
          val map = loadProviderMetadataLocked().toMutableMap()
          val existing = map[providerId] ?: return@runCatching
          val updatedFetched = existing.fetchedModels.filterNot { it.id == cleanId }
          val updatedEnabled = existing.enabledModelIds.filterNot { it == cleanId }
          map[providerId] =
            existing.copy(
              fetchedModels = updatedFetched,
              enabledModelIds = updatedEnabled,
            )
          saveProviderMetadataLocked(map)
          refreshStateLocked()

          val currentSel = _chatModelSelection.value
          if (currentSel is ChatModelSelection.SpecificModel &&
            currentSel.providerId == providerId &&
            currentSel.modelId == cleanId
          ) {
            persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
          }
        }
      }
    }

  override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          persistChatSelectionLocked(selection)
          when (selection) {
            is ChatModelSelection.SpecificModel -> {
              val provider =
                _providerConfigs.value.firstOrNull { it.providerId == selection.providerId }
              if (provider != null) {
                syncLegacyLlmConfigLocked(provider, selection.modelId)
              }
            }
            is ChatModelSelection.ProviderAuto -> {
              val provider =
                _providerConfigs.value.firstOrNull { it.providerId == selection.providerId }
              if (provider != null) {
                val model = provider.enabledModelIds.firstOrNull() ?: provider.defaultModel
                syncLegacyLlmConfigLocked(provider, model)
              }
            }
            is ChatModelSelection.GlobalAuto -> Unit
          }
        }
      }
    }

  override suspend fun saveCustomSandboxProvider(
    providerId: String?,
    displayName: String,
    baseUrl: String,
  ): Result<SavedSandboxProviderConfig> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanName = displayName.trim()
          require(cleanName.isNotEmpty()) { "Sandbox provider name cannot be blank." }
          val cleanUrl = baseUrl.trim().trimEnd('/')
          require(isValidSandboxEndpointUrl(cleanUrl)) {
            "Sandbox Base Endpoint URL must use HTTPS or WSS (or localhost/127.0.0.1 for local dev)."
          }

          val existingList = loadCustomSandboxDefsLocked().toMutableList()
          val slug = ChatModelSelection.toSlug(cleanName)
          val resolvedId =
            providerId?.takeIf { it.isNotBlank() }
              ?: generateUniqueCustomSandboxId(slug, existingList.map { it.providerId }.toSet())
          val sanitizedId = resolvedId.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
          val alias = "byok_custom_sbx_$sanitizedId"
          val existingDef = existingList.firstOrNull { it.providerId == resolvedId }

          val newDef =
            CustomSandboxDef(
              providerId = resolvedId,
              displayName = cleanName,
              slug = slug,
              baseUrl = cleanUrl,
              keystoreAlias = existingDef?.keystoreAlias ?: alias,
            )

          val idx = existingList.indexOfFirst { it.providerId == resolvedId }
          if (idx >= 0) existingList[idx] = newDef else existingList.add(newDef)
          saveCustomSandboxDefsLocked(existingList)
          refreshStateLocked()
          _sandboxProviders.value.first { it.providerId == resolvedId }
        }
      }
    }

  override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existingList = loadCustomSandboxDefsLocked().toMutableList()
          val target =
            existingList.firstOrNull { it.providerId == providerId }
              ?: throw IllegalArgumentException("Custom sandbox '$providerId' not found.")
          existingList.removeAll { it.providerId == providerId }
          saveCustomSandboxDefsLocked(existingList)

          prefs.edit().remove(secretPrefKey(target.keystoreAlias)).commit()
          refreshStateLocked()

          if (_activeSandboxProviderId.value == providerId) {
            persistActiveSandboxProviderLocked(DEFAULT_SANDBOX_PROVIDER_ID)
          }
        }
      }
    }

  override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val target =
            _sandboxProviders.value.firstOrNull { it.providerId == providerId }
              ?: throw IllegalArgumentException("Unknown sandbox provider '$providerId'.")
          require(target.isReadyToActivate) {
            "Configure API credentials for ${target.displayName} before activating."
          }
          persistActiveSandboxProviderLocked(target.providerId)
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
        refreshStateLocked()
      }
    }
  }

  override suspend fun applyKeylessCatalogOverrides(entries: List<ProviderCatalogEntry>) {
    val filtered = entries.filter { !it.requiresApiKey }.associateBy { it.id }
    if (filtered.isEmpty()) return
    mutex.withLock {
      withContext(ioDispatcher) {
        remoteCatalogOverrides = filtered
        refreshStateLocked()
      }
    }
  }

  override suspend fun syncCliBackedProviders(configs: List<SavedProviderConfig>) {
    mutex.withLock {
      withContext(ioDispatcher) {
        cliBackedProviders = configs
        refreshStateLocked()

        val persistedRaw = prefs.getString(PREF_CHAT_MODEL_SELECTION, null)
        val persistedCliTargetProvider =
          when {
            persistedRaw?.startsWith("provider_auto:cli-") == true ->
              persistedRaw.removePrefix("provider_auto:")
            persistedRaw?.startsWith("specific:cli-") == true -> {
              val rest = persistedRaw.removePrefix("specific:")
              val sep = rest.indexOf(':')
              if (sep > 0) rest.substring(0, sep) else null
            }
            else -> null
          }

        if (persistedCliTargetProvider != null && _chatModelSelection.value is ChatModelSelection.GlobalAuto) {
          val targetProvider = _providerConfigs.value.firstOrNull { it.providerId == persistedCliTargetProvider }
          if (targetProvider != null && targetProvider.isCliReady) {
            val restored = ChatModelSelection.deserialize(persistedRaw, _providerConfigs.value)
            if (restored !is ChatModelSelection.GlobalAuto) {
              _chatModelSelection.value = restored
              return@withContext
            }
          } else if (targetProvider != null && !targetProvider.isCliProbePending) {
            persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
            return@withContext
          } else {
            return@withContext
          }
        }

        val currentSel = _chatModelSelection.value
        val selectedProviderId =
          when (currentSel) {
            is ChatModelSelection.ProviderAuto -> currentSel.providerId
            is ChatModelSelection.SpecificModel -> currentSel.providerId
            is ChatModelSelection.GlobalAuto -> null
          }
        if (selectedProviderId != null) {
          val affected = _providerConfigs.value.firstOrNull { it.providerId == selectedProviderId }
          if (affected != null &&
            affected.protocol == LlmProviderType.CLI_BACKED &&
            !affected.isCliReady &&
            !affected.isCliProbePending
          ) {
            persistChatSelectionLocked(ChatModelSelection.GlobalAuto)
          }
        }
      }
    }
  }

  override fun setVaultUnlocked(unlocked: Boolean) {
    _isVaultUnlocked.value = unlocked
    _slots.value = buildSlotSnapshots()
    _providerConfigs.value = buildProviderConfigs()
    _sandboxProviders.value = buildSandboxProviders()
  }

  private fun refreshStateLocked() {
    _slots.value = buildSlotSnapshots()
    _providerConfigs.value = buildProviderConfigs()
    _sandboxProviders.value = buildSandboxProviders()
  }

  private fun persistActiveSandboxProviderLocked(providerId: String) {
    prefs.edit().putString(PREF_ACTIVE_SANDBOX_PROVIDER, providerId).commit()
    _activeSandboxProviderId.value = providerId
  }

  private fun persistChatSelectionLocked(selection: ChatModelSelection) {
    prefs.edit().putString(PREF_CHAT_MODEL_SELECTION, selection.serialize()).commit()
    _chatModelSelection.value = selection
  }

  private fun syncLegacyLlmConfigLocked(provider: SavedProviderConfig, modelId: String) {
    val customUrl =
      if (provider.baseUrl != provider.protocol.defaultBaseUrl) provider.baseUrl else ""
    prefs
      .edit()
      .putString(PREF_LLM_PROVIDER, provider.protocol.name)
      .putString(PREF_LLM_MODEL, modelId)
      .putString(PREF_LLM_BASE_URL, customUrl)
      .commit()
    _llmConfig.value =
      LlmConfig(
        activeProvider = provider.protocol,
        modelId = modelId,
        customBaseUrl = customUrl,
      )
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
          unlocked -> maskSecret(stored)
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

  private fun buildProviderConfigs(): List<SavedProviderConfig> {
    val unlocked = _isVaultUnlocked.value
    val metadataMap = loadProviderMetadataLocked()
    val customDefs = loadCustomProviderDefsLocked()
    val preconfiguredIds = PRECONFIGURED_PROVIDERS.mapTo(HashSet()) { it.id }

    val defaults =
      PRECONFIGURED_PROVIDERS.map { baseEntry ->
        val remote = if (!baseEntry.requiresApiKey) remoteCatalogOverrides[baseEntry.id] else null
        val entry =
          if (remote != null) {
            baseEntry.copy(
              defaultBaseUrl = remote.defaultBaseUrl.ifBlank { baseEntry.defaultBaseUrl },
              defaultModel = remote.defaultModel.ifBlank { baseEntry.defaultModel },
              defaultModels = remote.defaultModels.ifEmpty { baseEntry.defaultModels },
            )
          } else {
            baseEntry
          }
        buildCatalogProviderConfigLocked(entry, metadataMap, unlocked)
      }

    val remoteDiscoveredKeyless =
      remoteCatalogOverrides.values
        .filter { !it.requiresApiKey && it.id !in preconfiguredIds }
        .map { entry -> buildCatalogProviderConfigLocked(entry, metadataMap, unlocked) }

    val customs =
      customDefs.map { def ->
        val meta = metadataMap[def.providerId] ?: ProviderModelMetadata()
        val keyEntries = buildApiKeyEntriesLocked(def.keystoreAlias, meta, unlocked)
        val configured = keyEntries.isNotEmpty()
        SavedProviderConfig(
          providerId = def.providerId,
          displayName = def.displayName,
          slug = def.slug,
          protocol = def.protocol,
          baseUrl = def.baseUrl,
          keystoreAlias = keyEntries.firstOrNull()?.alias ?: def.keystoreAlias,
          defaultModel = def.defaultModel,
          isCustom = true,
          isKeyConfigured = configured,
          maskedKeyPreview = keyEntries.firstOrNull()?.maskedPreview,
          fetchedModels = meta.fetchedModels,
          enabledModelIds = meta.enabledModelIds,
          apiKeys = keyEntries,
          keyRoutingMode = meta.keyRoutingMode,
          freeCategory = ProviderFreeCategory.CUSTOM,
          allowsCustomBaseUrl = true,
        )
      }

    val cliMerged =
      cliBackedProviders.map { cliConfig ->
        val meta = metadataMap[cliConfig.providerId]
        val probedById = meta?.fetchedModels?.associateBy { it.id }.orEmpty()
        val mergedModels =
          cliConfig.fetchedModels.map { incoming ->
            val prev = probedById[incoming.id]
            if (prev != null) {
              incoming.copy(
                testStatus = prev.testStatus,
                testMessage = prev.testMessage,
                lastLatencyMs = prev.lastLatencyMs,
                lastTestedAtMs = prev.lastTestedAtMs,
              )
            } else {
              incoming
            }
          }
        val effectiveEnabled =
          meta?.enabledModelIds?.takeIf { it.isNotEmpty() } ?: cliConfig.enabledModelIds
        cliConfig.copy(
          fetchedModels = mergedModels,
          enabledModelIds = effectiveEnabled,
        )
      }

    return defaults + remoteDiscoveredKeyless + cliMerged + customs
  }

  private fun buildCatalogProviderConfigLocked(
    entry: ProviderCatalogEntry,
    metadataMap: Map<String, ProviderModelMetadata>,
    unlocked: Boolean,
  ): SavedProviderConfig {
    val meta = metadataMap[entry.id] ?: ProviderModelMetadata()
    val keyEntries = buildApiKeyEntriesLocked(entry.keystoreAlias, meta, unlocked)
    val configured = keyEntries.isNotEmpty()
    val baseModels =
      if (meta.fetchedModels.isEmpty()) {
        entry.defaultModels
      } else {
        val existingById = meta.fetchedModels.associateBy { it.id }
        val mergedList = meta.fetchedModels.toMutableList()
        for (defaultModel in entry.defaultModels) {
          if (!existingById.containsKey(defaultModel.id)) {
            mergedList.add(defaultModel)
          }
        }
        mergedList
      }
    val defaultAlwaysFreeIds = entry.defaultModels.filter { it.isAlwaysFree }.mapTo(HashSet()) { it.id }
    val resolvedModels =
      baseModels.map { model ->
        val resolvedTier: ModelTier
        val resolvedLabel: String?
        if (model.tier == ModelTier.UNKNOWN) {
          val (tier, label) = ModelTierClassifier.classify(entry.id, model.id)
          resolvedTier = tier
          resolvedLabel = model.pricingLabel ?: label
        } else {
          resolvedTier = model.tier
          resolvedLabel = model.pricingLabel
        }
        val resolvedAlwaysFree =
          model.isAlwaysFree ||
            !entry.requiresApiKey ||
            model.id in defaultAlwaysFreeIds ||
            resolvedTier == ModelTier.FREE
        val resolvedCats =
          model.categories.ifEmpty {
            ModelCategoryClassifier.classify(
              modelId = model.id,
              displayName = model.displayName,
              tier = resolvedTier,
              supportsToolCalling = model.supportsToolCalling,
              supportsVision = model.supportsVision,
            )
          }
        model.copy(
          tier = resolvedTier,
          pricingLabel = resolvedLabel,
          categories = resolvedCats,
          isAlwaysFree = resolvedAlwaysFree,
        )
      }
    val effectiveEnabled =
      if (meta.enabledModelIds.isNotEmpty()) {
        if (!entry.requiresApiKey) {
          (meta.enabledModelIds + entry.defaultModels.map { it.id }).distinct()
        } else {
          meta.enabledModelIds
        }
      } else if (!entry.requiresApiKey) {
        if (entry.id == "kilo-gateway-free") {
          listOf(entry.defaultModel.ifBlank { "kilo-auto/free" })
        } else {
          (entry.defaultModels.map { it.id } + entry.defaultModel)
            .filter { it.isNotBlank() }
            .distinct()
        }
      } else {
        emptyList()
      }
    val resolvedBaseUrl =
      if (entry.allowsCustomBaseUrl && !meta.customBaseUrl.isNullOrBlank()) {
        meta.customBaseUrl
      } else {
        entry.defaultBaseUrl
      }
    return SavedProviderConfig(
      providerId = entry.id,
      displayName = entry.displayName,
      slug = entry.slug,
      protocol = entry.protocol,
      baseUrl = resolvedBaseUrl,
      keystoreAlias = keyEntries.firstOrNull()?.alias ?: entry.keystoreAlias,
      defaultModel = entry.defaultModel,
      isCustom = false,
      isKeyConfigured = configured,
      maskedKeyPreview = keyEntries.firstOrNull()?.maskedPreview,
      fetchedModels = resolvedModels,
      enabledModelIds = effectiveEnabled,
      apiKeys = keyEntries,
      keyRoutingMode = meta.keyRoutingMode,
      requiresApiKey = entry.requiresApiKey,
      apiKeyPortalUrl = entry.apiKeyPortalUrl,
      freeCategory = entry.freeCategory,
      requiresCreditCard = entry.requiresCreditCard,
      freeTierSummary = entry.freeTierSummary,
      howToGetApiSteps = entry.howToGetApiSteps,
      endpointNote = entry.endpointNote,
      allowsCustomBaseUrl = entry.allowsCustomBaseUrl,
    )
  }

  private fun buildApiKeyEntriesLocked(
    primaryAlias: String,
    meta: ProviderModelMetadata,
    unlocked: Boolean,
  ): List<ProviderApiKeyEntry> {
    val activeSlots = resolveActiveKeySlotsLocked(primaryAlias, meta)
    return activeSlots.mapIndexed { idx, slot ->
      val secret = prefs.getString(secretPrefKey(slot.alias), null).orEmpty()
      val masked = if (unlocked) maskSecret(secret) else "LOCKED"
      ProviderApiKeyEntry(
        keyId = slot.keyId,
        alias = slot.alias,
        label = slot.label,
        maskedPreview = masked,
        isPrimary = idx == 0,
        lastTestSuccess = slot.lastTestSuccess,
        lastTestMessage = slot.lastTestMessage,
      )
    }
  }

  private fun resolveActiveKeySlotsLocked(
    primaryAlias: String,
    meta: ProviderModelMetadata,
  ): List<StoredKeySlotMeta> {
    val activeExisting =
      meta.keySlots.filter { slot ->
        !prefs.getString(secretPrefKey(slot.alias), null).isNullOrBlank()
      }
    val hasPrimarySecret = !prefs.getString(secretPrefKey(primaryAlias), null).isNullOrBlank()
    return if (hasPrimarySecret && activeExisting.none { it.alias == primaryAlias }) {
      listOf(
        StoredKeySlotMeta(
          keyId = "primary",
          alias = primaryAlias,
          label = "Key #1",
        )
      ) + activeExisting
    } else {
      activeExisting
    }
  }

  private fun loadCustomProviderDefsLocked(): List<CustomProviderDef> {
    val raw = prefs.getString(PREF_CUSTOM_PROVIDERS_JSON, null) ?: return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("providerId")
          val name = obj.optString("displayName")
          val slug = obj.optString("slug")
          val protocolName = obj.optString("protocol", LlmProviderType.OPENAI_COMPATIBLE.name)
          val protocol =
            LlmProviderType.entries.firstOrNull { it.name == protocolName }
              ?: LlmProviderType.OPENAI_COMPATIBLE
          val baseUrl = obj.optString("baseUrl")
          val alias = obj.optString("keystoreAlias")
          val defaultModel = obj.optString("defaultModel", protocol.defaultModel)
          if (id.isNotBlank() && name.isNotBlank() && baseUrl.isNotBlank() && alias.isNotBlank()) {
            add(
              CustomProviderDef(
                providerId = id,
                displayName = name,
                slug = slug.ifBlank { ChatModelSelection.toSlug(name) },
                protocol = protocol,
                baseUrl = baseUrl,
                keystoreAlias = alias,
                defaultModel = defaultModel,
              )
            )
          }
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun saveCustomProviderDefsLocked(defs: List<CustomProviderDef>) {
    val arr = JSONArray()
    defs.forEach { def ->
      arr.put(
        JSONObject().apply {
          put("providerId", def.providerId)
          put("displayName", def.displayName)
          put("slug", def.slug)
          put("protocol", def.protocol.name)
          put("baseUrl", def.baseUrl)
          put("keystoreAlias", def.keystoreAlias)
          put("defaultModel", def.defaultModel)
        }
      )
    }
    prefs.edit().putString(PREF_CUSTOM_PROVIDERS_JSON, arr.toString()).commit()
  }

  private fun loadProviderMetadataLocked(): Map<String, ProviderModelMetadata> {
    val raw = prefs.getString(PREF_PROVIDER_METADATA_JSON, null) ?: return emptyMap()
    return runCatching {
      val root = JSONObject(raw)
      val result = mutableMapOf<String, ProviderModelMetadata>()
      val keys = root.keys()
      while (keys.hasNext()) {
        val providerId = keys.next()
        val obj = root.optJSONObject(providerId) ?: continue
        val fetchedArr = obj.optJSONArray("fetchedModels") ?: JSONArray()
        val fetched =
          buildList {
            for (i in 0 until fetchedArr.length()) {
              val mObj = fetchedArr.optJSONObject(i) ?: continue
              val id = mObj.optString("id")
              if (id.isNotBlank()) {
                val statusName = mObj.optString("testStatus", ModelTestStatus.UNTESTED.name)
                val status =
                  ModelTestStatus.entries.firstOrNull { it.name == statusName }
                    ?: ModelTestStatus.UNTESTED
                val testMessage =
                  if (mObj.has("testMessage") && !mObj.isNull("testMessage")) {
                    mObj.optString("testMessage")
                  } else {
                    null
                  }
                val tierName = mObj.optString("tier", ModelTier.UNKNOWN.name)
                val tier =
                  ModelTier.entries.firstOrNull { it.name == tierName } ?: ModelTier.UNKNOWN
                val pricingLabel =
                  if (mObj.has("pricingLabel") && !mObj.isNull("pricingLabel")) {
                    mObj.optString("pricingLabel")
                  } else {
                    null
                  }
                val displayName = mObj.optString("displayName", id).ifBlank { id }
                val supportsToolCalling =
                  if (mObj.has("supportsToolCalling") && !mObj.isNull("supportsToolCalling")) {
                    mObj.optBoolean("supportsToolCalling")
                  } else {
                    null
                  }
                val supportsVision =
                  if (mObj.has("supportsVision") && !mObj.isNull("supportsVision")) {
                    mObj.optBoolean("supportsVision")
                  } else {
                    null
                  }
                val categoriesArr = mObj.optJSONArray("categories")
                val parsedCategories =
                  if (categoriesArr != null && categoriesArr.length() > 0) {
                    buildSet {
                      for (cIdx in 0 until categoriesArr.length()) {
                        val cName = categoriesArr.optString(cIdx)
                        ModelCategory.entries.firstOrNull { it.name == cName }?.let { add(it) }
                      }
                    }
                  } else {
                    ModelCategoryClassifier.classify(
                      modelId = id,
                      displayName = displayName,
                      tier = tier,
                      supportsToolCalling = supportsToolCalling,
                      supportsVision = supportsVision,
                    )
                  }
                val lastLatencyMs =
                  if (mObj.has("lastLatencyMs") && !mObj.isNull("lastLatencyMs")) {
                    mObj.optLong("lastLatencyMs").takeIf { it > 0L }
                  } else {
                    null
                  }
                val lastTestedAtMs =
                  if (mObj.has("lastTestedAtMs") && !mObj.isNull("lastTestedAtMs")) {
                    mObj.optLong("lastTestedAtMs").takeIf { it > 0L }
                  } else {
                    null
                  }
                add(
                  ProviderModelInfo(
                    id = id,
                    displayName = displayName,
                    testStatus = status,
                    testMessage = testMessage,
                    tier = tier,
                    pricingLabel = pricingLabel,
                    supportsToolCalling = supportsToolCalling,
                    supportsVision = supportsVision,
                    categories = parsedCategories,
                    isManual = mObj.optBoolean("isManual", false),
                    isAlwaysFree = mObj.optBoolean("isAlwaysFree", tier == ModelTier.FREE),
                    lastLatencyMs = lastLatencyMs,
                    lastTestedAtMs = lastTestedAtMs,
                  )
                )
              }
            }
          }
        val enabledArr = obj.optJSONArray("enabledModelIds") ?: JSONArray()
        val enabled =
          buildList {
            for (i in 0 until enabledArr.length()) {
              val id = enabledArr.optString(i)
              if (id.isNotBlank()) add(id)
            }
          }
        val routingName = obj.optString("keyRoutingMode", ProviderKeyRoutingMode.FAILOVER.name)
        val routingMode =
          ProviderKeyRoutingMode.entries.firstOrNull { it.name == routingName }
            ?: ProviderKeyRoutingMode.FAILOVER
        val slotsArr = obj.optJSONArray("keySlots") ?: JSONArray()
        val keySlots =
          buildList {
            for (i in 0 until slotsArr.length()) {
              val sObj = slotsArr.optJSONObject(i) ?: continue
              val keyId = sObj.optString("keyId")
              val alias = sObj.optString("alias")
              val label = sObj.optString("label")
              val hasSuccess = sObj.has("lastTestSuccess") && !sObj.isNull("lastTestSuccess")
              val lastSuccess = if (hasSuccess) sObj.optBoolean("lastTestSuccess") else null
              val lastMsg =
                if (sObj.has("lastTestMessage") && !sObj.isNull("lastTestMessage")) {
                  sObj.optString("lastTestMessage")
                } else {
                  null
                }
              if (keyId.isNotBlank() && alias.isNotBlank()) {
                add(
                  StoredKeySlotMeta(
                    keyId = keyId,
                    alias = alias,
                    label = label.ifBlank { "Key #${size + 1}" },
                    lastTestSuccess = lastSuccess,
                    lastTestMessage = lastMsg,
                  )
                )
              }
            }
          }
        val customBaseUrl =
          if (obj.has("customBaseUrl") && !obj.isNull("customBaseUrl")) {
            obj.optString("customBaseUrl").takeIf { it.isNotBlank() }
          } else {
            null
          }
        result[providerId] =
          ProviderModelMetadata(
            fetchedModels = fetched,
            enabledModelIds = enabled,
            keySlots = keySlots,
            keyRoutingMode = routingMode,
            customBaseUrl = customBaseUrl,
          )
      }
      result
    }.getOrDefault(emptyMap())
  }

  private fun saveProviderMetadataLocked(map: Map<String, ProviderModelMetadata>) {
    val root = JSONObject()
    map.forEach { (providerId, meta) ->
      val fetchedArr = JSONArray()
      meta.fetchedModels.forEach { model ->
        fetchedArr.put(
          JSONObject().apply {
            put("id", model.id)
            put("displayName", model.displayName)
            put("testStatus", model.testStatus.name)
            if (model.testMessage != null) {
              put("testMessage", model.testMessage)
            }
            put("tier", model.tier.name)
            if (model.pricingLabel != null) {
              put("pricingLabel", model.pricingLabel)
            }
            if (model.supportsToolCalling != null) {
              put("supportsToolCalling", model.supportsToolCalling)
            }
            if (model.supportsVision != null) {
              put("supportsVision", model.supportsVision)
            }
            if (model.isManual) {
              put("isManual", true)
            }
            if (model.isAlwaysFree) {
              put("isAlwaysFree", true)
            }
            if (model.lastLatencyMs != null) {
              put("lastLatencyMs", model.lastLatencyMs)
            }
            if (model.lastTestedAtMs != null) {
              put("lastTestedAtMs", model.lastTestedAtMs)
            }
            if (model.categories.isNotEmpty()) {
              put("categories", JSONArray(model.categories.map { it.name }))
            }
          }
        )
      }
      val enabledArr = JSONArray(meta.enabledModelIds)
      val slotsArr = JSONArray()
      meta.keySlots.forEach { slot ->
        slotsArr.put(
          JSONObject().apply {
            put("keyId", slot.keyId)
            put("alias", slot.alias)
            put("label", slot.label)
            if (slot.lastTestSuccess != null) {
              put("lastTestSuccess", slot.lastTestSuccess)
            }
            if (slot.lastTestMessage != null) {
              put("lastTestMessage", slot.lastTestMessage)
            }
          }
        )
      }
      root.put(
        providerId,
        JSONObject().apply {
          put("fetchedModels", fetchedArr)
          put("enabledModelIds", enabledArr)
          put("keyRoutingMode", meta.keyRoutingMode.name)
          put("keySlots", slotsArr)
          if (!meta.customBaseUrl.isNullOrBlank()) {
            put("customBaseUrl", meta.customBaseUrl)
          }
        },
      )
    }
    prefs.edit().putString(PREF_PROVIDER_METADATA_JSON, root.toString()).commit()
  }

  private fun loadActiveSandboxProviderId(providers: List<SavedSandboxProviderConfig>): String {
    val saved = prefs.getString(PREF_ACTIVE_SANDBOX_PROVIDER, DEFAULT_SANDBOX_PROVIDER_ID)
      ?.takeIf { it.isNotBlank() }
      ?: DEFAULT_SANDBOX_PROVIDER_ID
    val match = providers.firstOrNull { it.providerId == saved && it.isReadyToActivate }
    return match?.providerId ?: DEFAULT_SANDBOX_PROVIDER_ID
  }

  private fun buildSandboxProviders(): List<SavedSandboxProviderConfig> {
    val unlocked = _isVaultUnlocked.value
    val customDefs = loadCustomSandboxDefsLocked()

    val defaults =
      PRECONFIGURED_SANDBOX_PROVIDERS.map { entry ->
        val primary = prefs.getString(secretPrefKey(entry.keystoreAlias), null)
        val hasPrimary = !primary.isNullOrBlank()
        val secondary =
          entry.secondaryKeystoreAlias?.let { alias -> prefs.getString(secretPrefKey(alias), null) }
        val hasSecondary = !entry.requiresSecondarySecret || !secondary.isNullOrBlank()

        val configured =
          if (entry.isLocalFallback) true else hasPrimary && hasSecondary

        val maskedPrimary =
          when {
            !hasPrimary -> null
            unlocked -> maskSecret(primary)
            else -> "LOCKED"
          }
        val maskedSecondary =
          when {
            secondary.isNullOrBlank() -> null
            unlocked -> maskSecret(secondary)
            else -> "LOCKED"
          }

        SavedSandboxProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          subtitle = entry.subtitle,
          adapterKind = entry.adapterKind,
          authScheme = entry.authScheme,
          baseUrl = entry.defaultBaseUrl,
          testEndpointPath = entry.testEndpointPath,
          keystoreAlias = entry.keystoreAlias,
          secondaryKeystoreAlias = entry.secondaryKeystoreAlias,
          primaryKeyLabel = entry.primaryKeyLabel,
          secondaryKeyLabel = entry.secondaryKeyLabel,
          requiresSecondarySecret = entry.requiresSecondarySecret,
          isCustom = false,
          isLocalFallback = entry.isLocalFallback,
          isConfigured = configured,
          maskedPrimaryPreview = maskedPrimary,
          maskedSecondaryPreview = maskedSecondary,
        )
      }

    val customs =
      customDefs.map { def ->
        val stored = prefs.getString(secretPrefKey(def.keystoreAlias), null)
        val configured = !stored.isNullOrBlank()
        val masked =
          when {
            !configured -> null
            unlocked -> maskSecret(stored)
            else -> "LOCKED"
          }
        SavedSandboxProviderConfig(
          providerId = def.providerId,
          displayName = def.displayName,
          slug = def.slug,
          subtitle = "Custom Sandbox Endpoint",
          adapterKind = SandboxAdapterKind.CUSTOM_REST,
          authScheme = SandboxAuthScheme.BEARER,
          baseUrl = def.baseUrl,
          testEndpointPath = "/health",
          keystoreAlias = def.keystoreAlias,
          isCustom = true,
          isLocalFallback = false,
          isConfigured = configured,
          maskedPrimaryPreview = masked,
        )
      }

    return defaults + customs
  }

  private fun loadCustomSandboxDefsLocked(): List<CustomSandboxDef> {
    val raw = prefs.getString(PREF_CUSTOM_SANDBOXES_JSON, null) ?: return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("providerId")
          val name = obj.optString("displayName")
          val slug = obj.optString("slug")
          val baseUrl = obj.optString("baseUrl")
          val alias = obj.optString("keystoreAlias")
          if (id.isNotBlank() && name.isNotBlank() && baseUrl.isNotBlank() && alias.isNotBlank()) {
            add(
              CustomSandboxDef(
                providerId = id,
                displayName = name,
                slug = slug.ifBlank { ChatModelSelection.toSlug(name) },
                baseUrl = baseUrl,
                keystoreAlias = alias,
              )
            )
          }
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun saveCustomSandboxDefsLocked(defs: List<CustomSandboxDef>) {
    val arr = JSONArray()
    defs.forEach { def ->
      arr.put(
        JSONObject().apply {
          put("providerId", def.providerId)
          put("displayName", def.displayName)
          put("slug", def.slug)
          put("baseUrl", def.baseUrl)
          put("keystoreAlias", def.keystoreAlias)
        }
      )
    }
    prefs.edit().putString(PREF_CUSTOM_SANDBOXES_JSON, arr.toString()).commit()
  }

  private fun generateUniqueCustomSandboxId(slug: String, existingIds: Set<String>): String {
    val cleanSlug = slug.replace('-', '_').take(18).ifEmpty { "sandbox" }
    var candidate = "custom_sbx_$cleanSlug"
    var idx = 2
    while (candidate in existingIds) {
      candidate = "custom_sbx_${cleanSlug}_$idx"
      idx++
    }
    return candidate
  }

  private fun isAllowedAlias(alias: String): Boolean {
    if (alias in KNOWN_ALIASES) return true
    return CUSTOM_ALIAS_REGEX.matches(alias) ||
      CUSTOM_SANDBOX_ALIAS_REGEX.matches(alias) ||
      PROVIDER_MULTI_KEY_ALIAS_REGEX.matches(alias) ||
      CONNECTOR_ENV_ALIAS_REGEX.matches(alias) ||
      KEYLESS_ALIAS_REGEX.matches(alias)
  }

  private fun generateUniqueMultiKeyAlias(providerId: String, existingAliases: Set<String>): String {
    val cleanId = providerId.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_").take(28)
      .ifEmpty { "provider" }
    var idx = 2
    var candidate = "byok_pkey_${cleanId}_$idx"
    while (
      candidate in existingAliases ||
        !prefs.getString(secretPrefKey(candidate), null).isNullOrBlank()
    ) {
      idx++
      candidate = "byok_pkey_${cleanId}_$idx"
    }
    return candidate
  }

  private fun generateUniqueCustomProviderId(slug: String, existingIds: Set<String>): String {
    val cleanSlug = slug.replace('-', '_').take(20).ifEmpty { "provider" }
    var candidate = "custom_$cleanSlug"
    var idx = 2
    while (candidate in existingIds) {
      candidate = "custom_${cleanSlug}_$idx"
      idx++
    }
    return candidate
  }

  private fun mapLegacyProviderId(type: LlmProviderType): String =
    when (type) {
      LlmProviderType.GEMINI -> "google"
      LlmProviderType.ANTHROPIC -> "anthropic"
      LlmProviderType.OPENAI_COMPATIBLE -> "openai"
      LlmProviderType.CLI_BACKED -> "cli-opencode"
    }

  private data class CustomProviderDef(
    val providerId: String,
    val displayName: String,
    val slug: String,
    val protocol: LlmProviderType,
    val baseUrl: String,
    val keystoreAlias: String,
    val defaultModel: String,
  )

  private data class CustomSandboxDef(
    val providerId: String,
    val displayName: String,
    val slug: String,
    val baseUrl: String,
    val keystoreAlias: String,
  )

  private data class StoredKeySlotMeta(
    val keyId: String,
    val alias: String,
    val label: String,
    val lastTestSuccess: Boolean? = null,
    val lastTestMessage: String? = null,
  )

  private data class ProviderModelMetadata(
    val fetchedModels: List<ProviderModelInfo> = emptyList(),
    val enabledModelIds: List<String> = emptyList(),
    val keySlots: List<StoredKeySlotMeta> = emptyList(),
    val keyRoutingMode: ProviderKeyRoutingMode = ProviderKeyRoutingMode.FAILOVER,
    val customBaseUrl: String? = null,
  )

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
    const val ALIAS_GITHUB_REFRESH_TOKEN = "byok_github_refresh_token"
    const val ALIAS_GITHUB_TOKEN_EXPIRES_AT = "byok_github_token_expires_at"
    const val ALIAS_GITLAB_PAT = "byok_gitlab_pat"
    const val ALIAS_VERCEL_TOKEN = "byok_vercel_token"
    const val ALIAS_SANDBOX_WSS = "byok_sandbox_wss_bearer"
    const val DEFAULT_SANDBOX_PROVIDER_ID = "docker_local"

    private const val ENCRYPTED_PREFS_FILE = "shellpilot_byok_vault"
    private const val PREF_BIOMETRIC_ENABLED = "vault_biometric_enabled"
    private const val PREF_LLM_PROVIDER = "llm_active_provider"
    private const val PREF_LLM_MODEL = "llm_active_model"
    private const val PREF_LLM_BASE_URL = "llm_custom_base_url"
    private const val PREF_CUSTOM_PROVIDERS_JSON = "llm_custom_providers_json"
    private const val PREF_PROVIDER_METADATA_JSON = "llm_provider_metadata_json"
    private const val PREF_CHAT_MODEL_SELECTION = "llm_chat_model_selection"
    private const val PREF_CUSTOM_SANDBOXES_JSON = "sandbox_custom_providers_json"
    private const val PREF_ACTIVE_SANDBOX_PROVIDER = "sandbox_active_provider_id"
    private const val PREF_CLIENT_INSTANCE_ID = "shellpilot_client_instance_id"

    private val CUSTOM_ALIAS_REGEX = Regex("^byok_custom_[a-z0-9_]{2,48}$")
    private val CUSTOM_SANDBOX_ALIAS_REGEX = Regex("^byok_custom_sbx_[a-z0-9_]{2,48}$")
    private val PROVIDER_MULTI_KEY_ALIAS_REGEX = Regex("^byok_pkey_[a-z0-9_]{2,64}$")
    private val CONNECTOR_ENV_ALIAS_REGEX = Regex("^byok_conn_[a-z0-9_]{2,110}$")
    private val KEYLESS_ALIAS_REGEX = Regex("^byok_[a-z0-9_]{2,48}_keyless$")

    fun connectorEnvAlias(connectorId: String, envKey: String): String {
      val cleanConn =
        connectorId.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "_").trim('_').take(44)
          .ifEmpty { "conn" }
      val cleanKey =
        envKey.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "_").trim('_').take(50)
          .ifEmpty { "secret" }
      return "byok_conn_${cleanConn}__${cleanKey}"
    }

    private val KNOWN_ALIASES =
      (PRECONFIGURED_PROVIDERS.map { it.keystoreAlias } +
        PRECONFIGURED_SANDBOX_PROVIDERS.map { it.keystoreAlias } +
        PRECONFIGURED_SANDBOX_PROVIDERS.mapNotNull { it.secondaryKeystoreAlias } +
        listOf(
          ALIAS_GITHUB_PAT,
          ALIAS_GITHUB_REFRESH_TOKEN,
          ALIAS_GITHUB_TOKEN_EXPIRES_AT,
          ALIAS_GITLAB_PAT,
          ALIAS_VERCEL_TOKEN,
          ALIAS_SANDBOX_WSS,
          ExternalConnectorType.BRAVE_SEARCH.keystoreAlias,
        ))
        .toSet()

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

    internal fun isValidEndpointUrl(url: String): Boolean =
      url.startsWith("https://") ||
        url.startsWith("http://localhost") ||
        url.startsWith("http://127.0.0.1")

    internal fun isValidSandboxEndpointUrl(url: String): Boolean =
      isValidEndpointUrl(url) ||
        url.startsWith("wss://") ||
        url.startsWith("ws://localhost") ||
        url.startsWith("ws://127.0.0.1")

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
