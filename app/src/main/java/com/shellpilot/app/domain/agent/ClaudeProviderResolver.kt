package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

enum class ClaudeBackendKind(val label: String) {
  ANTHROPIC_API("Anthropic API"),
  ANTHROPIC_GATEWAY("Anthropic Gateway"),
  AMAZON_BEDROCK("Amazon Bedrock"),
  GOOGLE_VERTEX("Google Vertex AI"),
  MICROSOFT_FOUNDRY("Microsoft Foundry"),
}

data class ClaudeResolvedProvider(
  val providerId: String,
  val displayName: String,
  val backendKind: ClaudeBackendKind,
  val modelId: String,
  val envVars: Map<String, String>,
  val ephemeralGcpServiceAccountJson: String? = null,
) {
  /** Safe log/status representation without secrets. */
  fun redactedSummary(): String =
    "$displayName (${backendKind.label}) · $modelId"
}

class ClaudeProviderConfigException(
  val kind: ProviderCompatibilityErrorKind,
  override val message: String,
) : IllegalStateException(message)

sealed interface EngineRoutingDecision {
  data class UseClaudeSdk(val resolved: ClaudeResolvedProvider) : EngineRoutingDecision

  data class UseExistingEngine(
    val reason: String,
    val providerId: String? = null,
  ) : EngineRoutingDecision

  data class Failure(
    val kind: ProviderCompatibilityErrorKind,
    val message: String,
  ) : EngineRoutingDecision
}

/**
 * Resolves the active ShellPilot provider & Keystore credential configuration into
 * official Claude Code / Claude Agent SDK environment variables and model identifiers,
 * and determines whether a selected provider is compatible with the Claude Agent SDK
 * or should remain on ShellPilot's existing multi-provider engine.
 *
 * Supports:
 * - Anthropic API (`ANTHROPIC_API_KEY`)
 * - Amazon Bedrock (`CLAUDE_CODE_USE_BEDROCK=1`)
 * - Google Vertex AI (`CLAUDE_CODE_USE_VERTEX=1`)
 * - Microsoft Foundry (`CLAUDE_CODE_USE_FOUNDRY=1`)
 * - Official Anthropic-compatible gateways (`ANTHROPIC_BASE_URL` + `ANTHROPIC_API_KEY` / `ANTHROPIC_AUTH_TOKEN`)
 *
 * Intentionally keeps generic OpenAI-compatible, Gemini, free keyless, and CLI providers
 * routed to ShellPilot's existing agent engine without lossy OpenAI->Anthropic translation.
 */
class ClaudeProviderResolver(
  private val keyVault: KeyVaultRepository,
) {
  private val roundRobinCursor = ConcurrentHashMap<String, AtomicInteger>()

  suspend fun resolveEngineForActiveSelection(
    routingPreference: com.shellpilot.app.domain.model.RoutingPreference =
      com.shellpilot.app.domain.model.RoutingPreference.BALANCED,
    isClaudeRuntimeReady: Boolean = true,
    hasExistingEngineFallback: Boolean = true,
  ): EngineRoutingDecision {
    val providers = keyVault.observeProviderConfigs().value
    val selection = keyVault.observeChatModelSelection().value
    val llmConfig = keyVault.observeLlmConfig().value

    return when (selection) {
      is ChatModelSelection.SpecificModel,
      is ChatModelSelection.ProviderAuto -> {
        val providerId =
          when (selection) {
            is ChatModelSelection.SpecificModel -> selection.providerId
            is ChatModelSelection.ProviderAuto -> selection.providerId
          }
        val requestedModel =
          (selection as? ChatModelSelection.SpecificModel)?.modelId?.trim()?.takeIf { it.isNotEmpty() }
        val targetProvider = providers.firstOrNull { it.providerId == providerId }
        if (targetProvider == null) {
          if (hasExistingEngineFallback) {
            EngineRoutingDecision.UseExistingEngine(
              reason = "Selected provider '$providerId' routed to existing agent engine.",
              providerId = providerId,
            )
          } else {
            EngineRoutingDecision.Failure(
              kind = ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER,
              message = UNCONFIGURED_CLAUDE_MESSAGE,
            )
          }
        } else {
          val backendKind = classifyBackendKind(targetProvider)
          if (backendKind == null) {
            if (hasExistingEngineFallback) {
              EngineRoutingDecision.UseExistingEngine(
                reason =
                  "${targetProvider.displayName} uses ${targetProvider.protocol.displayName}; preserved on existing agent engine.",
                providerId = targetProvider.providerId,
              )
            } else {
              EngineRoutingDecision.Failure(
                kind = ProviderCompatibilityErrorKind.UNSUPPORTED_PROTOCOL,
                message = unsupportedProtocolMessage(targetProvider),
              )
            }
          } else {
            resolveValidatedProvider(
              provider = targetProvider,
              backendKind = backendKind,
              requestedModel = requestedModel,
              llmConfigBaseUrl = llmConfig.customBaseUrl,
            ).fold(
              onSuccess = { EngineRoutingDecision.UseClaudeSdk(it) },
              onFailure = { err ->
                val kind =
                  (err as? ClaudeProviderConfigException)?.kind
                    ?: ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER
                EngineRoutingDecision.Failure(
                  kind = kind,
                  message = err.message ?: "Claude Agent SDK provider configuration error.",
                )
              },
            )
          }
        }
      }

      is ChatModelSelection.GlobalAuto -> {
        val alwaysFreeOnly =
          routingPreference == com.shellpilot.app.domain.model.RoutingPreference.ALWAYS_FREE
        val autoClaude = selectAutoClaudeProvider(providers, alwaysFreeOnly = alwaysFreeOnly)
        if (autoClaude == null) {
          if (hasExistingEngineFallback) {
            EngineRoutingDecision.UseExistingEngine(
              reason =
                if (alwaysFreeOnly) {
                  "Always Free preference routed to free keyless & existing providers."
                } else {
                  "Global Auto routed to configured & free existing providers."
                }
            )
          } else {
            EngineRoutingDecision.Failure(
              kind = ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER,
              message = UNCONFIGURED_CLAUDE_MESSAGE,
            )
          }
        } else if (!isClaudeRuntimeReady && hasExistingEngineFallback) {
          EngineRoutingDecision.UseExistingEngine(
            reason =
              "Ubuntu PRoot runtime is not provisioned yet; preserving Global Auto via existing HTTPS provider pipeline.",
            providerId = autoClaude.providerId,
          )
        } else {
          val backendKind = classifyBackendKind(autoClaude)
            ?: return EngineRoutingDecision.Failure(
              kind = ProviderCompatibilityErrorKind.UNSUPPORTED_PROTOCOL,
              message = unsupportedProtocolMessage(autoClaude),
            )
          resolveValidatedProvider(
            provider = autoClaude,
            backendKind = backendKind,
            requestedModel = null,
            llmConfigBaseUrl = llmConfig.customBaseUrl,
          ).fold(
            onSuccess = { EngineRoutingDecision.UseClaudeSdk(it) },
            onFailure = { err ->
              val kind =
                (err as? ClaudeProviderConfigException)?.kind
                  ?: ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER
              EngineRoutingDecision.Failure(
                kind = kind,
                message = err.message ?: "Claude Agent SDK provider configuration error.",
              )
            },
          )
        }
      }
    }
  }

  suspend fun resolveActiveProvider(): Result<ClaudeResolvedProvider> {
    val providers = keyVault.observeProviderConfigs().value
    val selection = keyVault.observeChatModelSelection().value
    val llmConfig = keyVault.observeLlmConfig().value

    val targetProvider: SavedProviderConfig?
    val requestedModel: String?

    when (selection) {
      is ChatModelSelection.SpecificModel -> {
        targetProvider = providers.firstOrNull { it.providerId == selection.providerId }
        requestedModel = selection.modelId.trim().takeIf { it.isNotEmpty() }
      }
      is ChatModelSelection.ProviderAuto -> {
        targetProvider = providers.firstOrNull { it.providerId == selection.providerId }
        requestedModel = null
      }
      is ChatModelSelection.GlobalAuto -> {
        targetProvider = selectAutoClaudeProvider(providers, alwaysFreeOnly = false)
        requestedModel = null
      }
    }

    if (targetProvider == null) {
      return Result.failure(
        ClaudeProviderConfigException(
          kind = ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER,
          message = UNCONFIGURED_CLAUDE_MESSAGE,
        )
      )
    }

    val backendKind = classifyBackendKind(targetProvider)
      ?: return Result.failure(
        ClaudeProviderConfigException(
          kind = ProviderCompatibilityErrorKind.UNSUPPORTED_PROTOCOL,
          message = unsupportedProtocolMessage(targetProvider),
        )
      )

    return resolveValidatedProvider(
      provider = targetProvider,
      backendKind = backendKind,
      requestedModel = requestedModel,
      llmConfigBaseUrl = llmConfig.customBaseUrl,
    )
  }

  private suspend fun resolveValidatedProvider(
    provider: SavedProviderConfig,
    backendKind: ClaudeBackendKind,
    requestedModel: String?,
    llmConfigBaseUrl: String,
  ): Result<ClaudeResolvedProvider> {
    val effectiveBaseUrl =
      if (provider.providerId == "anthropic" && llmConfigBaseUrl.isNotBlank() && !provider.isCustom) {
        llmConfigBaseUrl.trim().trimEnd('/')
      } else {
        provider.baseUrl.trim().trimEnd('/')
      }

    validateEndpoint(provider, backendKind, effectiveBaseUrl)?.let { err ->
      return Result.failure(err)
    }

    val rawSecret = readActiveSecretForProvider(provider)
    if (rawSecret == null && provider.requiresApiKey) {
      return Result.failure(
        ClaudeProviderConfigException(
          kind = ProviderCompatibilityErrorKind.MISSING_AUTHENTICATION,
          message =
            "Missing authentication for ${provider.displayName}. Open Settings -> LLM Providers to configure a valid credential.",
        )
      )
    }

    val modelId =
      requestedModel
        ?: provider.enabledModelIds.firstOrNull { it.isNotBlank() }
        ?: provider.defaultModel.takeIf { it.isNotBlank() }
        ?: DEFAULT_CLAUDE_MODEL

    validateModelId(provider, backendKind, modelId)?.let { err ->
      return Result.failure(err)
    }

    return buildResolvedConfig(
      provider = provider,
      backendKind = backendKind,
      baseUrl = effectiveBaseUrl,
      modelId = modelId,
      secret = rawSecret.orEmpty(),
    )
  }

  private fun validateEndpoint(
    provider: SavedProviderConfig,
    backendKind: ClaudeBackendKind,
    baseUrl: String,
  ): ClaudeProviderConfigException? {
    if (baseUrl.isBlank()) {
      return if (backendKind == ClaudeBackendKind.ANTHROPIC_GATEWAY || backendKind == ClaudeBackendKind.MICROSOFT_FOUNDRY) {
        ClaudeProviderConfigException(
          kind = ProviderCompatibilityErrorKind.INVALID_ENDPOINT,
          message = "Invalid endpoint for ${provider.displayName}: base URL cannot be blank.",
        )
      } else null
    }
    val parsed = runCatching { URI(baseUrl) }.getOrNull()
    val scheme = parsed?.scheme?.lowercase(Locale.US).orEmpty()
    val host = parsed?.host?.lowercase(Locale.US).orEmpty()
    val allowedScheme =
      scheme == "https" ||
        (scheme == "http" && (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2")) ||
        (scheme == "bedrock" && backendKind == ClaudeBackendKind.AMAZON_BEDROCK)
    if (parsed == null || !allowedScheme || host.isBlank()) {
      return ClaudeProviderConfigException(
        kind = ProviderCompatibilityErrorKind.INVALID_ENDPOINT,
        message =
          "Invalid endpoint for ${provider.displayName}: '$baseUrl'. Provide a valid https:// (or localhost http://) endpoint URL.",
      )
    }
    return null
  }

  private fun validateModelId(
    provider: SavedProviderConfig,
    backendKind: ClaudeBackendKind,
    modelId: String,
  ): ClaudeProviderConfigException? {
    val clean = modelId.trim()
    if (clean.isEmpty()) {
      return ClaudeProviderConfigException(
        kind = ProviderCompatibilityErrorKind.UNSUPPORTED_MODEL,
        message = "Unsupported model for ${provider.displayName}: model ID cannot be empty.",
      )
    }
    if (backendKind == ClaudeBackendKind.ANTHROPIC_API) {
      val lower = clean.lowercase(Locale.US).substringAfterLast('/')
      val nonClaudePrefixes =
        listOf("gpt-", "o1-", "o3-", "o4-", "gemini-", "llama-", "deepseek-", "mistral-", "qwen", "command-", "sonar")
      if (nonClaudePrefixes.any { lower.startsWith(it) }) {
        return ClaudeProviderConfigException(
          kind = ProviderCompatibilityErrorKind.UNSUPPORTED_MODEL,
          message =
            "Unsupported model '$clean' for ${provider.displayName} (Claude Agent SDK). Select a Claude model or switch to a compatible provider.",
        )
      }
    }
    return null
  }

  private fun unsupportedProtocolMessage(provider: SavedProviderConfig): String =
    "Unsupported API protocol: ${provider.displayName} uses ${provider.protocol.displayName}, which is not compatible with Claude Agent SDK. " +
      "Select Anthropic API, a custom Anthropic-protocol gateway (Bedrock, Vertex AI, Microsoft Foundry), or switch back to an existing provider model."

  private suspend fun selectAutoClaudeProvider(
    providers: List<SavedProviderConfig>,
    alwaysFreeOnly: Boolean,
  ): SavedProviderConfig? {
    val compatible =
      providers.filter { provider ->
        val backend = classifyBackendKind(provider) ?: return@filter false
        if (alwaysFreeOnly && provider.requiresApiKey) {
          val candidateModel =
            provider.enabledModelIds.firstOrNull { it.isNotBlank() } ?: provider.defaultModel
          if (!provider.isAlwaysFreeModel(candidateModel)) {
            return@filter false
          }
        }
        val readyFlag = !provider.requiresApiKey || provider.isKeyConfigured
        if (!readyFlag) return@filter false
        // Only auto-select providers whose credential is currently readable (vault unlocked & non-blank).
        !provider.requiresApiKey || readActiveSecretForProvider(provider) != null
      }
    return compatible.firstOrNull { it.providerId == "anthropic" }
      ?: compatible.firstOrNull()
  }

  internal fun classifyBackendKind(provider: SavedProviderConfig): ClaudeBackendKind? {
    val lowerUrl = provider.baseUrl.trim().lowercase(Locale.US)
    val host = runCatching { URI(lowerUrl).host.orEmpty() }.getOrDefault("")

    if (host.contains("amazonaws.com") || lowerUrl.startsWith("bedrock://") || host.contains("bedrock")) {
      return ClaudeBackendKind.AMAZON_BEDROCK
    }
    if (host.endsWith("aiplatform.googleapis.com") || (host.contains("googleapis.com") && lowerUrl.contains("aiplatform"))) {
      return ClaudeBackendKind.GOOGLE_VERTEX
    }
    if (host.endsWith(".services.ai.azure.com") ||
      host.endsWith(".foundry.azure.com") ||
      host.endsWith(".cognitiveservices.azure.com") ||
      (host.endsWith(".openai.azure.com") && provider.protocol == LlmProviderType.ANTHROPIC)
    ) {
      return ClaudeBackendKind.MICROSOFT_FOUNDRY
    }

    if (provider.protocol != LlmProviderType.ANTHROPIC) {
      return null
    }

    val isOfficialAnthropic =
      host == "api.anthropic.com" || lowerUrl.isBlank()
    return if (isOfficialAnthropic) {
      ClaudeBackendKind.ANTHROPIC_API
    } else {
      ClaudeBackendKind.ANTHROPIC_GATEWAY
    }
  }

  private suspend fun readActiveSecretForProvider(provider: SavedProviderConfig): String? {
    val aliases =
      provider.apiKeys
        .map { it.alias }
        .ifEmpty { listOf(provider.keystoreAlias) }
    val secrets =
      aliases.mapNotNull { alias ->
        keyVault.readSecret(alias)?.trim()?.takeIf { it.isNotEmpty() }
      }
    if (secrets.isEmpty()) return null
    if (secrets.size == 1 || provider.keyRoutingMode != ProviderKeyRoutingMode.ROUND_ROBIN) {
      return secrets.first()
    }
    val cursor = roundRobinCursor.getOrPut(provider.providerId) { AtomicInteger(0) }
    val idx = (cursor.getAndIncrement() and Int.MAX_VALUE) % secrets.size
    return secrets[idx]
  }

  private fun buildResolvedConfig(
    provider: SavedProviderConfig,
    backendKind: ClaudeBackendKind,
    baseUrl: String,
    modelId: String,
    secret: String,
  ): Result<ClaudeResolvedProvider> {
    val env = linkedMapOf<String, String>()
    var gcpSaJson: String? = null

    when (backendKind) {
      ClaudeBackendKind.ANTHROPIC_API -> {
        env["ANTHROPIC_API_KEY"] = secret
      }

      ClaudeBackendKind.ANTHROPIC_GATEWAY -> {
        if (baseUrl.isNotBlank()) {
          env["ANTHROPIC_BASE_URL"] = baseUrl
        }
        val cleanLower = secret.lowercase(Locale.US)
        when {
          cleanLower.startsWith("bearer ") -> {
            env["ANTHROPIC_AUTH_TOKEN"] = secret.substring(7).trim()
          }
          cleanLower.startsWith("auth_token:") -> {
            env["ANTHROPIC_AUTH_TOKEN"] = secret.substringAfter(':').trim()
          }
          else -> {
            val host = runCatching { URI(baseUrl).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
            if (host == "openrouter.ai" || host.endsWith(".openrouter.ai") ||
              host == "z.ai" || host.endsWith(".z.ai")
            ) {
              env["ANTHROPIC_AUTH_TOKEN"] = secret
            } else {
              env["ANTHROPIC_API_KEY"] = secret
            }
          }
        }
      }

      ClaudeBackendKind.AMAZON_BEDROCK -> {
        env["CLAUDE_CODE_USE_BEDROCK"] = "1"
        val regionFromHost =
          Regex("bedrock-runtime\\.([a-z0-9-]+)\\.amazonaws\\.com", RegexOption.IGNORE_CASE)
            .find(baseUrl)
            ?.groupValues
            ?.getOrNull(1)
        val regionFromQuery = extractQueryParam(baseUrl, "region")
        val uriHost = runCatching { URI(baseUrl).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        if (uriHost.isNotBlank() && !uriHost.endsWith(".amazonaws.com") && !baseUrl.startsWith("bedrock://")) {
          env["ANTHROPIC_BEDROCK_BASE_URL"] = baseUrl
        }

        val parsedJson = runCatching { JSONObject(secret) }.getOrNull()
        if (parsedJson != null) {
          val accessKey =
            parsedJson.optString("accessKeyId").ifBlank { parsedJson.optString("aws_access_key_id") }.trim()
          val secretKey =
            parsedJson.optString("secretAccessKey").ifBlank { parsedJson.optString("aws_secret_access_key") }.trim()
          val sessionToken =
            parsedJson.optString("sessionToken").ifBlank { parsedJson.optString("aws_session_token") }.trim()
          val jsonRegion = parsedJson.optString("region").trim()
          env["AWS_REGION"] = jsonRegion.ifBlank { regionFromQuery ?: regionFromHost ?: "us-east-1" }
          if (accessKey.isNotEmpty() && secretKey.isNotEmpty()) {
            env["AWS_ACCESS_KEY_ID"] = accessKey
            env["AWS_SECRET_ACCESS_KEY"] = secretKey
            if (sessionToken.isNotEmpty()) env["AWS_SESSION_TOKEN"] = sessionToken
          } else {
            val bearer = parsedJson.optString("bearerToken").ifBlank { parsedJson.optString("token") }.trim()
            if (bearer.isNotEmpty()) {
              env["AWS_BEARER_TOKEN_BEDROCK"] = bearer
            } else {
              return Result.failure(
                ClaudeProviderConfigException(
                  kind = ProviderCompatibilityErrorKind.MISSING_AUTHENTICATION,
                  message =
                    "Missing authentication / invalid Amazon Bedrock JSON credentials. Provide accessKeyId + secretAccessKey, or bearerToken.",
                )
              )
            }
          }
        } else if (secret.contains(":")) {
          val parts = secret.split(":")
          if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            return Result.failure(
              ClaudeProviderConfigException(
                kind = ProviderCompatibilityErrorKind.MISSING_AUTHENTICATION,
                message =
                  "Missing authentication / invalid Amazon Bedrock credential format. Expected AWS_ACCESS_KEY_ID:AWS_SECRET_ACCESS_KEY[:AWS_SESSION_TOKEN] or a Bedrock bearer token.",
              )
            )
          }
          env["AWS_REGION"] = regionFromQuery ?: regionFromHost ?: "us-east-1"
          env["AWS_ACCESS_KEY_ID"] = parts[0].trim()
          env["AWS_SECRET_ACCESS_KEY"] = parts[1].trim()
          parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            env["AWS_SESSION_TOKEN"] = it
          }
        } else {
          env["AWS_REGION"] = regionFromQuery ?: regionFromHost ?: "us-east-1"
          env["AWS_BEARER_TOKEN_BEDROCK"] = secret
        }
      }

      ClaudeBackendKind.GOOGLE_VERTEX -> {
        env["CLAUDE_CODE_USE_VERTEX"] = "1"
        val regionFromHost =
          Regex("([a-z0-9-]+)-aiplatform\\.googleapis\\.com", RegexOption.IGNORE_CASE)
            .find(baseUrl)
            ?.groupValues
            ?.getOrNull(1)
        val regionFromPath =
          Regex("/locations/([a-z0-9-]+)", RegexOption.IGNORE_CASE)
            .find(baseUrl)
            ?.groupValues
            ?.getOrNull(1)
        val projectFromPath =
          Regex("/projects/([^/?#]+)", RegexOption.IGNORE_CASE)
            .find(baseUrl)
            ?.groupValues
            ?.getOrNull(1)
            ?: extractQueryParam(baseUrl, "project")

        val parsedJson = runCatching { JSONObject(secret) }.getOrNull()
        val projectFromJson = parsedJson?.optString("project_id")?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedProject = projectFromPath ?: projectFromJson
        val resolvedRegion = regionFromPath ?: regionFromHost ?: "global"
        env["CLOUD_ML_REGION"] = resolvedRegion
        if (!resolvedProject.isNullOrBlank()) {
          env["ANTHROPIC_VERTEX_PROJECT_ID"] = resolvedProject
        }

        if (parsedJson != null && parsedJson.optString("type") == "service_account") {
          gcpSaJson = secret
        } else if (parsedJson != null && parsedJson.optString("access_token").isNotBlank()) {
          env["GOOGLE_OAUTH_ACCESS_TOKEN"] = parsedJson.optString("access_token").trim()
        } else {
          env["GOOGLE_OAUTH_ACCESS_TOKEN"] = secret
        }
      }

      ClaudeBackendKind.MICROSOFT_FOUNDRY -> {
        env["CLAUDE_CODE_USE_FOUNDRY"] = "1"
        env["ANTHROPIC_FOUNDRY_API_KEY"] = secret
        val normalizedBase = baseUrl.trimEnd('/')
        if (normalizedBase.isNotBlank()) {
          env["ANTHROPIC_FOUNDRY_BASE_URL"] = normalizedBase
        }
        val resourceName =
          Regex("https://([a-z0-9-]+)\\.(?:services\\.ai|foundry|cognitiveservices|openai)\\.azure\\.com", RegexOption.IGNORE_CASE)
            .find(normalizedBase)
            ?.groupValues
            ?.getOrNull(1)
        if (!resourceName.isNullOrBlank()) {
          env["ANTHROPIC_FOUNDRY_RESOURCE"] = resourceName
        }
      }
    }

    return Result.success(
      ClaudeResolvedProvider(
        providerId = provider.providerId,
        displayName = provider.displayName,
        backendKind = backendKind,
        modelId = modelId,
        envVars = env,
        ephemeralGcpServiceAccountJson = gcpSaJson,
      )
    )
  }

  private fun extractQueryParam(url: String, key: String): String? {
    val query = runCatching { URI(url).rawQuery }.getOrNull() ?: return null
    return query.split('&')
      .mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) null
        else pair.substring(0, idx) to pair.substring(idx + 1)
      }
      .firstOrNull { (k, _) -> k == key }
      ?.second
      ?.trim()
      ?.takeIf { it.isNotEmpty() }
  }

  companion object {
    const val DEFAULT_CLAUDE_MODEL = "claude-sonnet-4-20250514"
    const val UNCONFIGURED_CLAUDE_MESSAGE =
      "No Claude Agent SDK compatible provider is configured. Add an Anthropic API key (or configure Bedrock, Vertex AI, Foundry, or an Anthropic-compatible gateway under Providers), or select an existing free/BYOK provider."
  }
}
