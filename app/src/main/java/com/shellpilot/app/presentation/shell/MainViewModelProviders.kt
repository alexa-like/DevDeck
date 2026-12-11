package com.shellpilot.app.presentation.shell

import android.net.Uri
import android.util.Log
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.RoutingPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val OPENROUTER_OAUTH_KEY_LABEL = "OpenRouter sign-in"

internal fun MainViewModel.handleProviderAndKeyEvent(event: MainUiEvent): Boolean {
  when (event) {
    is MainUiEvent.RetestUnresponsiveModels -> retestUnresponsiveModels()

    is MainUiEvent.SelectKeySlot -> {
      if (event.slot != null && rejectLockedKeyAction()) return true
      _uiState.update { it.copy(selectedKeySlot = event.slot) }
    }

    is MainUiEvent.StoreByokKey -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        val chars = event.secret.toCharArray()
        keyVaultRepository
          .storeKey(event.alias, chars)
          .onSuccess {
            _uiState.update {
              it.copy(
                selectedKeySlot = null,
                vaultStatusMessage = "Encrypted and bound '${event.alias}' in Android Keystore.",
              )
            }
            if (event.alias == com.shellpilot.app.data.security.SecureKeyVault.ALIAS_GITHUB_PAT) {
              gitHubAuthPort.refreshSession()
            }
          }
          .onFailure { err ->
            _uiState.update { it.copy(vaultStatusMessage = err.message ?: "Failed to store key.") }
          }
      }
    }

    is MainUiEvent.RevokeByokKey -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .revokeKey(event.alias)
          .onSuccess {
            _uiState.update {
              it.copy(
                selectedKeySlot = null,
                vaultStatusMessage = "Revoked secret '${event.alias}' from Keystore vault.",
              )
            }
            if (event.alias == com.shellpilot.app.data.security.SecureKeyVault.ALIAS_GITHUB_PAT) {
              gitHubAuthPort.signOut()
              _uiState.update { it.copy(gitHubRepos = emptyList()) }
            }
          }
          .onFailure { err ->
            _uiState.update { it.copy(vaultStatusMessage = err.message ?: "Failed to revoke key.") }
          }
      }
    }

    is MainUiEvent.UpdateLlmConfig -> {
      viewModelScopeLaunch {
        keyVaultRepository
          .updateLlmConfig(event.config)
          .onSuccess {
            _uiState.update {
              it.copy(
                vaultStatusMessage =
                  "Active LLM set to ${event.config.activeProvider.displayName} (${event.config.modelId.ifBlank { event.config.activeProvider.defaultModel }}).",
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(vaultStatusMessage = err.message ?: "Invalid LLM endpoint configuration.")
            }
          }
      }
    }

    is MainUiEvent.TestLlmConnection -> {
      if (_uiState.value.isTestingLlmConnection) return true
      _uiState.update {
        it.copy(
          isTestingLlmConnection = true,
          vaultStatusMessage = "Testing LLM endpoint...",
          activeNotification = nextNotification("Testing LLM endpoint...", NotificationTone.INFO),
        )
      }
      viewModelScopeLaunch {
        llmClient
          .testConnection()
          .onSuccess { summary ->
            _uiState.update {
              it.copy(
                isTestingLlmConnection = false,
                vaultStatusMessage = summary,
                activeNotification = nextNotification(summary, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val msg = "LLM connection check failed: ${err.message ?: "Network error"}"
            _uiState.update {
              it.copy(
                isTestingLlmConnection = false,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.SelectConfigProvider -> {
      _uiState.update {
        it.copy(
          selectedProviderIdForConfig = event.providerId,
          revealedKeySecretsByAlias = emptyMap(),
          keyValidationMessage = null,
          keyValidationSuccess = null,
        )
      }
    }

    is MainUiEvent.OpenProviderDetail -> {
      if (_uiState.value.selectedProviderIdForConfig != event.providerId) {
        batchModelTestJob?.cancel()
      }
      _uiState.update {
        it.copy(
          selectedProviderIdForConfig = event.providerId,
          isProviderDetailOpen = true,
          revealedKeySecretsByAlias = emptyMap(),
          keyValidationMessage = null,
          keyValidationSuccess = null,
          isBatchTestingModels = false,
          testingModelIds = emptySet(),
        )
      }
    }

    is MainUiEvent.CloseProviderDetail -> {
      batchModelTestJob?.cancel()
      _uiState.update {
        it.copy(
          isProviderDetailOpen = false,
          revealedKeySecretsByAlias = emptyMap(),
          keyValidationMessage = null,
          keyValidationSuccess = null,
          isBatchTestingModels = false,
          testingModelIds = emptySet(),
        )
      }
    }

    is MainUiEvent.SetProviderViewMode -> {
      _uiState.update { it.copy(providerViewMode = event.mode) }
    }

    is MainUiEvent.AddProviderApiKey -> {
      if (rejectLockedKeyAction()) return true
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      viewModelScopeLaunch {
        val chars = event.apiKey.toCharArray()
        keyVaultRepository
          .addProviderApiKey(
            providerId = event.providerId,
            label = event.label,
            secretChars = chars,
          )
          .onSuccess { added ->
            val msg = "Added ${added.label} for ${provider.displayName} in Android Keystore."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                keyValidationMessage =
                  "Added ${added.label} (${added.maskedPreview ?: "BOUND"}) to ${provider.displayName}.",
                keyValidationSuccess = true,
              )
            }
            if (enableStartupAutoProbe) {
              triggerAutoModelProbeSweep(providerFilterId = event.providerId, notify = false)
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to add API key."
            _uiState.update {
              it.copy(
                keyValidationMessage = msg,
                keyValidationSuccess = false,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.RevokeProviderApiKey -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .revokeProviderApiKey(event.providerId, event.alias)
          .onSuccess {
            val msg = "Revoked API key from Keystore vault."
            _uiState.update {
              it.copy(
                revealedKeySecretsByAlias = it.revealedKeySecretsByAlias - event.alias,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.INFO),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to revoke API key."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.TestSavedProviderKey -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      _uiState.update { it.copy(testingKeyAliases = it.testingKeyAliases + event.alias) }
      viewModelScopeLaunch {
        val secret = keyVaultRepository.readSecret(event.alias).orEmpty()
        val res =
          if (secret.isBlank()) {
            Result.failure(IllegalStateException("Saved key could not be read from vault."))
          } else {
            llmClient.testProviderKey(
              protocol = provider.protocol,
              baseUrl = provider.baseUrl,
              apiKey = secret,
              fallbackModel = provider.defaultModel,
            )
          }
        val success = res.isSuccess
        val msg = res.getOrElse { it.message ?: "Validation failed." }
        keyVaultRepository.updateKeyTestStatus(event.providerId, event.alias, success, msg)
        _uiState.update {
          it.copy(
            testingKeyAliases = it.testingKeyAliases - event.alias,
            keyValidationMessage = msg,
            keyValidationSuccess = success,
            activeNotification =
              nextNotification(
                "${provider.displayName}: $msg",
                if (success) NotificationTone.SUCCESS else NotificationTone.ERROR,
              ),
          )
        }
      }
    }

    is MainUiEvent.TestAllProviderKeys -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      val keys = provider.apiKeys
      if (keys.isEmpty()) return true
      _uiState.update {
        it.copy(
          testingKeyAliases = it.testingKeyAliases + keys.map { k -> k.alias },
          keyValidationMessage = "Testing ${keys.size} key(s) for ${provider.displayName}...",
          keyValidationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        val gate = Semaphore(3)
        val results =
          coroutineScope {
            keys.map { entry ->
              async {
                gate.withPermit {
                  val secret = keyVaultRepository.readSecret(entry.alias).orEmpty()
                  val res =
                    if (secret.isBlank()) {
                      Result.failure(IllegalStateException("Empty key in vault."))
                    } else {
                      llmClient.testProviderKey(
                        protocol = provider.protocol,
                        baseUrl = provider.baseUrl,
                        apiKey = secret,
                        fallbackModel = provider.defaultModel,
                      )
                    }
                  val ok = res.isSuccess
                  val msg = res.getOrElse { it.message ?: "Failed" }
                  keyVaultRepository.updateKeyTestStatus(provider.providerId, entry.alias, ok, msg)
                  _uiState.update { it.copy(testingKeyAliases = it.testingKeyAliases - entry.alias) }
                  ok
                }
              }
            }.awaitAll()
          }
        val passedCount = results.count { it }
        val failedCount = results.size - passedCount
        val summaryMsg = "Tested ${results.size} key(s): $passedCount healthy, $failedCount failed."
        _uiState.update {
          it.copy(
            keyValidationMessage = summaryMsg,
            keyValidationSuccess = passedCount > 0 && failedCount == 0,
            activeNotification =
              nextNotification(
                summaryMsg,
                if (passedCount > 0 && failedCount == 0) NotificationTone.SUCCESS else NotificationTone.ERROR,
              ),
          )
        }
      }
    }

    is MainUiEvent.SetProviderKeyRoutingMode -> {
      viewModelScopeLaunch {
        keyVaultRepository.setProviderKeyRoutingMode(event.providerId, event.mode)
      }
    }

    is MainUiEvent.RevealProviderKey -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        val secret = keyVaultRepository.readSecret(event.alias)
        if (!secret.isNullOrBlank()) {
          _uiState.update {
            it.copy(revealedKeySecretsByAlias = it.revealedKeySecretsByAlias + (event.alias to secret))
          }
        } else {
          val msg = "Saved secret could not be located in Keystore vault."
          _uiState.update {
            it.copy(
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
        }
      }
    }

    is MainUiEvent.HideProviderKey -> {
      _uiState.update {
        it.copy(revealedKeySecretsByAlias = it.revealedKeySecretsByAlias - event.alias)
      }
    }

    is MainUiEvent.TestProviderKey -> {
      if (_uiState.value.isTestingProviderKey) return true
      _uiState.update {
        it.copy(
          isTestingProviderKey = true,
          keyValidationMessage = "Validating API key...",
          keyValidationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        val resolvedKey =
          event.apiKeyInput.trim().ifEmpty {
            event.existingAlias?.let { alias -> keyVaultRepository.readSecret(alias) }.orEmpty()
          }
        val matchedProvider =
          _uiState.value.providerConfigs.firstOrNull {
            (!event.existingAlias.isNullOrBlank() && it.keystoreAlias == event.existingAlias) ||
              it.baseUrl.trimEnd('/').equals(event.baseUrl.trimEnd('/'), ignoreCase = true)
          }
        llmClient
          .testProviderKey(
            protocol = event.protocol,
            baseUrl = event.baseUrl,
            apiKey = resolvedKey,
            fallbackModel = event.fallbackModel,
            requiresApiKey = matchedProvider?.requiresApiKey ?: true,
          )
          .onSuccess { msg ->
            _uiState.update {
              it.copy(
                isTestingProviderKey = false,
                keyValidationMessage = msg,
                keyValidationSuccess = true,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "API key validation failed."
            _uiState.update {
              it.copy(
                isTestingProviderKey = false,
                keyValidationMessage = msg,
                keyValidationSuccess = false,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.SaveProviderKey -> {
      if (rejectLockedKeyAction()) return true
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      viewModelScopeLaunch {
        val chars = event.apiKey.toCharArray()
        keyVaultRepository
          .storeKey(provider.keystoreAlias, chars)
          .onSuccess {
            val msg = "Saved ${provider.displayName} API key in Android Keystore. Ready models are auto-verifying."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
                keyValidationMessage = "Key saved for ${provider.displayName}.",
                keyValidationSuccess = true,
              )
            }
            if (enableStartupAutoProbe) {
              triggerAutoModelProbeSweep(providerFilterId = event.providerId, notify = false)
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to save API key."
            _uiState.update {
              it.copy(
                keyValidationMessage = msg,
                keyValidationSuccess = false,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.SaveCustomProvider -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .saveCustomProvider(
            providerId = event.providerId,
            displayName = event.displayName,
            baseUrl = event.baseUrl,
            protocol = event.protocol,
          )
          .onSuccess { saved ->
            val keyTrimmed = event.apiKey.trim()
            if (keyTrimmed.isNotEmpty()) {
              val storeRes =
                if (saved.apiKeys.isEmpty()) {
                  keyVaultRepository.storeKey(saved.keystoreAlias, keyTrimmed.toCharArray())
                } else {
                  keyVaultRepository
                    .addProviderApiKey(saved.providerId, "", keyTrimmed.toCharArray())
                    .map {}
                }
              if (storeRes.isFailure) {
                _uiState.update {
                  it.copy(
                    keyValidationMessage =
                      storeRes.exceptionOrNull()?.message ?: "Failed to store key.",
                    keyValidationSuccess = false,
                  )
                }
                return@onSuccess
              }
            }
            val savedMsg = "Saved custom provider '${saved.displayName}'."
            _uiState.update {
              it.copy(
                selectedProviderIdForConfig = saved.providerId,
                isProviderDetailOpen = true,
                vaultStatusMessage = savedMsg,
                activeNotification = nextNotification(savedMsg, NotificationTone.SUCCESS),
                keyValidationMessage = "Saved ${saved.displayName}.",
                keyValidationSuccess = true,
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Invalid custom provider configuration."
            _uiState.update {
              it.copy(
                keyValidationMessage = msg,
                keyValidationSuccess = false,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.DeleteCustomProvider -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .deleteCustomProvider(event.providerId)
          .onSuccess {
            val msg = "Deleted custom provider."
            _uiState.update {
              it.copy(
                selectedProviderIdForConfig = "openai",
                isProviderDetailOpen = false,
                revealedKeySecretsByAlias = emptyMap(),
                keyValidationMessage = null,
                keyValidationSuccess = null,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.INFO),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to delete custom provider."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.UpdateProviderEndpointUrl -> {
      viewModelScopeLaunch {
        keyVaultRepository
          .updateProviderBaseUrl(event.providerId, event.baseUrl)
          .onSuccess {
            val msg = "Updated provider endpoint URL."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Invalid endpoint URL."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.FetchProviderModels -> {
      if (_uiState.value.isFetchingModels) return true
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      _uiState.update { it.copy(isFetchingModels = true) }
      viewModelScopeLaunch {
        llmClient
          .fetchProviderModels(provider)
          .onSuccess { models ->
            keyVaultRepository.updateProviderFetchedModels(provider.providerId, models)
            val msg = "Fetched ${models.size} model(s) from ${provider.displayName}. Select preferred models and save."
            _uiState.update {
              it.copy(
                isFetchingModels = false,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
            if (enableStartupAutoProbe) {
              triggerAutoModelProbeSweep(providerFilterId = provider.providerId, notify = false)
            }
          }
          .onFailure { err ->
            val msg = "Fetch models failed (${provider.displayName}): ${err.message ?: "Network error"}"
            _uiState.update {
              it.copy(
                isFetchingModels = false,
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.TestSingleModel -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      _uiState.update { it.copy(testingModelIds = it.testingModelIds + event.modelId) }
      viewModelScopeLaunch {
        keyVaultRepository.updateModelProbeResult(
          providerId = provider.providerId,
          modelId = event.modelId,
          status = ModelTestStatus.TESTING,
          message = "Sending verification message...",
        )
        llmClient
          .testSingleModel(provider, event.modelId)
          .onSuccess { summary ->
            val parsedLatency = parseLatencyMillis(summary)
            keyVaultRepository.updateModelProbeResult(
              providerId = provider.providerId,
              modelId = event.modelId,
              status = ModelTestStatus.PASSED,
              message = summary,
              latencyMs = parsedLatency,
            )
            _uiState.update {
              it.copy(
                testingModelIds = it.testingModelIds - event.modelId,
                activeNotification = nextNotification(summary, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val errMsg = err.message ?: "Verification message failed"
            keyVaultRepository.updateModelProbeResult(
              providerId = provider.providerId,
              modelId = event.modelId,
              status = ModelTestStatus.FAILED,
              message = errMsg,
            )
            _uiState.update {
              it.copy(
                testingModelIds = it.testingModelIds - event.modelId,
                activeNotification = nextNotification("${event.modelId}: $errMsg", NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.TestAllProviderModels -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId } ?: return true
      val targets = event.modelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
      if (targets.isEmpty()) return true

      batchModelTestJob?.cancel()
      _uiState.update {
        it.copy(
          isBatchTestingModels = true,
          testingModelIds = it.testingModelIds + targets,
        )
      }
      batchModelTestJob =
        viewModelScopeLaunch {
          try {
            val gate = Semaphore(3)
            val outcomes =
              coroutineScope {
                targets.map { modelId ->
                  async {
                    gate.withPermit {
                      keyVaultRepository.updateModelProbeResult(
                        providerId = provider.providerId,
                        modelId = modelId,
                        status = ModelTestStatus.TESTING,
                        message = "Sending verification message...",
                      )
                      val res = llmClient.testSingleModel(provider, modelId)
                      res
                        .onSuccess { summary ->
                          keyVaultRepository.updateModelProbeResult(
                            providerId = provider.providerId,
                            modelId = modelId,
                            status = ModelTestStatus.PASSED,
                            message = summary,
                            latencyMs = parseLatencyMillis(summary),
                          )
                        }
                        .onFailure { err ->
                          keyVaultRepository.updateModelProbeResult(
                            providerId = provider.providerId,
                            modelId = modelId,
                            status = ModelTestStatus.FAILED,
                            message = err.message ?: "Verification message failed",
                          )
                        }
                      _uiState.update { it.copy(testingModelIds = it.testingModelIds - modelId) }
                      res.isSuccess
                    }
                  }
                }.awaitAll()
              }
            val passed = outcomes.count { it }
            val failed = outcomes.size - passed
            val summaryMsg =
              "Tested ${outcomes.size} model(s) on ${provider.displayName}: $passed active, $failed failed."
            _uiState.update {
              it.copy(
                vaultStatusMessage = summaryMsg,
                activeNotification =
                  nextNotification(
                    summaryMsg,
                    if (passed > 0 && failed == 0) NotificationTone.SUCCESS else if (passed == 0) NotificationTone.ERROR else NotificationTone.INFO,
                  ),
              )
            }
          } finally {
            _uiState.update {
              it.copy(
                isBatchTestingModels = false,
                testingModelIds = it.testingModelIds - targets.toSet(),
              )
            }
          }
        }
    }

    is MainUiEvent.StopBatchModelTesting -> {
      batchModelTestJob?.cancel()
      batchModelTestJob = null
      _uiState.update {
        it.copy(
          isBatchTestingModels = false,
          testingModelIds = emptySet(),
        )
      }
    }

    is MainUiEvent.SaveProviderEnabledModels -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId }
      viewModelScopeLaunch {
        keyVaultRepository
          .updateProviderEnabledModels(event.providerId, event.enabledModelIds)
          .onSuccess {
            val msg =
              "Enabled ${event.enabledModelIds.size} model(s) for ${provider?.displayName ?: event.providerId} in chat selector."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to save enabled models."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.AddManualProviderModel -> {
      val provider =
        _uiState.value.providerConfigs.firstOrNull { it.providerId == event.providerId }
      viewModelScopeLaunch {
        keyVaultRepository
          .addManualProviderModel(event.providerId, event.modelId, event.displayName)
          .onSuccess { added ->
            val msg =
              "Added '${added.id}' to ${provider?.displayName ?: event.providerId}."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to add manual model."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.RemoveManualProviderModel -> {
      viewModelScopeLaunch {
        keyVaultRepository
          .removeManualProviderModel(event.providerId, event.modelId)
          .onSuccess {
            val msg = "Removed model '${event.modelId}'."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.INFO),
              )
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to remove model."
            _uiState.update {
              it.copy(
                vaultStatusMessage = msg,
                activeNotification = nextNotification(msg, NotificationTone.ERROR),
              )
            }
          }
      }
    }

    is MainUiEvent.SelectChatModel -> {
      viewModelScopeLaunch {
        keyVaultRepository.setChatModelSelection(event.selection)
      }
    }

    is MainUiEvent.PingAllReadyModels -> {
      triggerAutoModelProbeSweep(
        alwaysFreeOnly = event.alwaysFreeOnly,
        forceAll = event.forceAll,
        notify = true,
      )
    }

    is MainUiEvent.SwitchToFastestFreeModel -> {
      viewModelScopeLaunch {
        val providers = _uiState.value.providerConfigs
        val target =
          autoProbeCoordinator.findFastestReadyTarget(
            providers = providers,
            alwaysFreeOnly = event.alwaysFreeOnly,
          )
        if (target == null) {
          val msg = "No ready free model found. Add a key or tap Ping Free Models."
          _uiState.update {
            it.copy(activeNotification = nextNotification(msg, NotificationTone.INFO))
          }
        } else {
          val (provider, modelId) = target
          keyVaultRepository.setChatModelSelection(
            ChatModelSelection.SpecificModel(
              providerId = provider.providerId,
              providerName = provider.displayName,
              modelId = modelId,
            )
          )
          if (event.alwaysFreeOnly) {
            hasUserModifiedRoutingPreference = true
            _uiState.update { it.copy(routingPreference = RoutingPreference.ALWAYS_FREE) }
            userPreferencesRepository.setRoutingPreference(RoutingPreference.ALWAYS_FREE)
          }
          val msg = "Switched to fastest free model: ${provider.displayName} · $modelId"
          _uiState.update {
            it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
          }
        }
      }
    }

    is MainUiEvent.SetBiometricLockEnabled -> {
      if (!event.enabled && rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository.setBiometricLockEnabled(event.enabled)
      }
    }

    is MainUiEvent.SetVaultUnlocked -> {
      _uiState.update {
        it.copy(
          isVaultUnlocked = event.unlocked,
          revealedKeySecretsByAlias =
            if (event.unlocked) it.revealedKeySecretsByAlias else emptyMap(),
        )
      }
      keyVaultRepository.setVaultUnlocked(event.unlocked)
    }

    is MainUiEvent.SetVaultStatusMessage -> {
      _uiState.update {
        it.copy(
          vaultStatusMessage = event.message,
          activeNotification = nextNotification(event.message, NotificationTone.INFO),
        )
      }
    }

    is MainUiEvent.StartOpenRouterSignIn -> {
      if (rejectLockedKeyAction()) return true
      try {
        val authorizationUrl = openRouterOAuthPkce.beginAuthorization()
        _uiState.update {
          it.copy(
            openRouterAuthorizationUrl = authorizationUrl,
            vaultStatusMessage = null,
          )
        }
      } catch (error: Exception) {
        val msg = "Could not start OpenRouter sign-in: ${error.message ?: "Unexpected error"}"
        _uiState.update {
          it.copy(
            openRouterAuthorizationUrl = null,
            vaultStatusMessage = msg,
            activeNotification = nextNotification(msg, NotificationTone.ERROR),
          )
        }
      }
    }

    is MainUiEvent.ClearOpenRouterAuthorizationUrl -> {
      _uiState.update { it.copy(openRouterAuthorizationUrl = null) }
    }

    is MainUiEvent.OpenRouterOAuthCallback -> {
      if (rejectLockedKeyAction()) return true
      _uiState.update { it.copy(isOpenRouterConnecting = true) }
      viewModelScopeLaunch {
        try {
          val apiKey =
            openRouterOAuthPkce.exchangeCallback(Uri.parse(event.callbackUri))
          keyVaultRepository
            .addProviderApiKey(
              providerId = "openrouter",
              label = OPENROUTER_OAUTH_KEY_LABEL,
              secretChars = apiKey.toCharArray(),
            )
            .getOrThrow()
          val msg = "OpenRouter connected. The account key is stored on this device."
          _uiState.update {
            it.copy(
              isOpenRouterConnecting = false,
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.SUCCESS),
            )
          }
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          val msg = "OpenRouter sign-in failed: ${error.message ?: "Unexpected error"}"
          _uiState.update {
            it.copy(
              isOpenRouterConnecting = false,
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
        }
      }
    }

    is MainUiEvent.DisconnectOpenRouter -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        try {
          val provider =
            keyVaultRepository.observeProviderConfigs().value
              .firstOrNull { it.providerId == "openrouter" }
          provider?.apiKeys
            ?.filter { it.label == OPENROUTER_OAUTH_KEY_LABEL }
            ?.forEach { key ->
              keyVaultRepository.revokeProviderApiKey("openrouter", key.alias).getOrThrow()
            }
          _uiState.update {
            it.copy(vaultStatusMessage = "OpenRouter sign-in key removed from this device.")
          }
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _uiState.update {
            it.copy(
              vaultStatusMessage =
                "Could not remove the OpenRouter key: ${error.message ?: "Unexpected error"}",
            )
          }
        }
      }
    }

    else -> return false
  }
  return true
}

internal fun MainViewModel.parseLatencyMillis(summary: String?): Long? {
  if (summary.isNullOrBlank()) return null
  return Regex("(\\d+)ms").find(summary)?.groupValues?.getOrNull(1)?.toLongOrNull()
}

internal fun MainViewModel.triggerAutoModelProbeSweep(
  providerFilterId: String? = null,
  alwaysFreeOnly: Boolean = false,
  forceAll: Boolean = false,
  notify: Boolean = false,
) {
  if (_uiState.value.isAutoPingingModels && !forceAll) return
  autoProbeJob?.cancel()
  _uiState.update { it.copy(isAutoPingingModels = true) }
  autoProbeJob =
    viewModelScopeLaunch(Dispatchers.IO) {
      try {
        val providers = keyVaultRepository.observeProviderConfigs().value
        val summary =
          autoProbeCoordinator.runSweep(
            providers = providers,
            providerFilterId = providerFilterId,
            alwaysFreeOnly = alwaysFreeOnly,
            forceAll = forceAll,
            onModelStarted = { _, modelId ->
              _uiState.update { it.copy(testingModelIds = it.testingModelIds + modelId) }
            },
            onModelFinished = { _, modelId, _ ->
              _uiState.update { it.copy(testingModelIds = it.testingModelIds - modelId) }
            },
          )
        val text = summary.toStatusText()
        _uiState.update {
          it.copy(
            isAutoPingingModels = false,
            lastAutoPingSummary = text,
            lastAutoPingAtMs = summary.completedAtMs,
            activeNotification =
              if (notify) {
                nextNotification(
                  text,
                  if (summary.passedCount > 0) NotificationTone.SUCCESS else NotificationTone.ERROR,
                )
              } else {
                it.activeNotification
              },
          )
        }
      } catch (ce: CancellationException) {
        _uiState.update { it.copy(isAutoPingingModels = false) }
        throw ce
      } catch (t: Throwable) {
        Log.w("MainViewModel", "Auto model probe sweep skipped or failed safely.", t)
        _uiState.update {
          it.copy(
            isAutoPingingModels = false,
            lastAutoPingSummary = t.message ?: "Auto-ping finished with errors",
            activeNotification =
              if (notify) {
                nextNotification(t.message ?: "Model ping failed", NotificationTone.ERROR)
              } else {
                it.activeNotification
              },
          )
        }
      }
    }
}

internal fun MainViewModel.retestUnresponsiveModels() {
  val snapshot = _uiState.value
  if (snapshot.isAutoPingingModels) return
  val targets =
    snapshot.providerConfigs
      .filter { it.isReadyForSelection }
      .flatMap { provider ->
        val failedFromVault =
          provider.fetchedModels
            .filter { it.testStatus == ModelTestStatus.FAILED }
            .map { it.id }
        val failedFromRuntime =
          snapshot.modelHealthSnapshots.values
            .filter {
              it.providerId == provider.providerId &&
                (it.isInCooldown || it.isKeyDisabled || it.consecutiveFailures > 0)
            }
            .map { it.modelId }
        (failedFromVault + failedFromRuntime)
          .map { it.trim() }
          .filter { it.isNotEmpty() }
          .distinct()
          .map { modelId -> provider to modelId }
      }

  if (targets.isEmpty()) {
    triggerAutoModelProbeSweep(alwaysFreeOnly = false, forceAll = true, notify = true)
    return
  }

  autoProbeJob?.cancel()
  _uiState.update {
    it.copy(
      isAutoPingingModels = true,
      testingModelIds = it.testingModelIds + targets.map { (_, modelId) -> modelId },
    )
  }
  autoProbeJob =
    viewModelScopeLaunch(Dispatchers.IO) {
      try {
        val gate = Semaphore(4)
        val outcomes =
          coroutineScope {
            targets.map { (provider, modelId) ->
              async {
                gate.withPermit {
                  keyVaultRepository.updateModelProbeResult(
                    providerId = provider.providerId,
                    modelId = modelId,
                    status = ModelTestStatus.TESTING,
                    message = "Re-testing...",
                  )
                  val res = llmClient.probeModelQuick(provider, modelId)
                  res
                    .onSuccess { probe ->
                      if (probe.success) {
                        keyVaultRepository.updateModelProbeResult(
                          providerId = provider.providerId,
                          modelId = modelId,
                          status = ModelTestStatus.PASSED,
                          message = probe.message,
                          latencyMs = probe.latencyMs,
                          testedAtMs = System.currentTimeMillis(),
                        )
                      } else {
                        keyVaultRepository.updateModelProbeResult(
                          providerId = provider.providerId,
                          modelId = modelId,
                          status = ModelTestStatus.FAILED,
                          message = probe.message,
                          latencyMs = null,
                          testedAtMs = System.currentTimeMillis(),
                        )
                      }
                    }
                    .onFailure { err ->
                      keyVaultRepository.updateModelProbeResult(
                        providerId = provider.providerId,
                        modelId = modelId,
                        status = ModelTestStatus.FAILED,
                        message = err.message ?: "No response",
                        latencyMs = null,
                        testedAtMs = System.currentTimeMillis(),
                      )
                    }
                  _uiState.update { it.copy(testingModelIds = it.testingModelIds - modelId) }
                  res.getOrNull()?.success == true
                }
              }
            }.awaitAll()
          }
        val recovered = outcomes.count { it }
        val stillFailing = outcomes.size - recovered
        val summaryText =
          "Re-tested ${outcomes.size} unresponsive model(s): $recovered recovered, $stillFailing still offline"
        _uiState.update {
          it.copy(
            isAutoPingingModels = false,
            lastAutoPingSummary = summaryText,
            lastAutoPingAtMs = System.currentTimeMillis(),
            activeNotification =
              nextNotification(
                summaryText,
                if (recovered > 0) NotificationTone.SUCCESS else NotificationTone.ERROR,
              ),
          )
        }
      } catch (ce: CancellationException) {
        _uiState.update {
          it.copy(
            isAutoPingingModels = false,
            testingModelIds = it.testingModelIds - targets.map { (_, modelId) -> modelId }.toSet(),
          )
        }
        throw ce
      } catch (t: Throwable) {
        Log.w("MainViewModel", "Retest unresponsive models failed safely.", t)
        _uiState.update {
          it.copy(
            isAutoPingingModels = false,
            testingModelIds = it.testingModelIds - targets.map { (_, modelId) -> modelId }.toSet(),
            activeNotification = nextNotification(t.message ?: "Re-test failed", NotificationTone.ERROR),
          )
        }
      }
    }
}
