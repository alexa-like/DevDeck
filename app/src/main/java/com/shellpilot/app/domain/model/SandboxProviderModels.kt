package com.shellpilot.app.domain.model

enum class SandboxAuthScheme {
  BEARER,
  X_API_KEY,
  DUAL_TOKEN_HEADER,
  NONE_LOCAL,
}

enum class SandboxAdapterKind {
  E2B,
  DAYTONA,
  MODAL,
  CODESANDBOX,
  GITPOD,
  FLY_MACHINES,
  RUNLOOP,
  CODESPACES,
  NORTHFLANK,
  DOCKER_LOCAL,
  CUSTOM_REST,
}

data class SandboxProviderCatalogEntry(
  val id: String,
  val displayName: String,
  val slug: String,
  val subtitle: String,
  val adapterKind: SandboxAdapterKind,
  val authScheme: SandboxAuthScheme,
  val defaultBaseUrl: String,
  val testEndpointPath: String,
  val keystoreAlias: String,
  val secondaryKeystoreAlias: String? = null,
  val primaryKeyLabel: String = "API Key",
  val secondaryKeyLabel: String? = null,
  val requiresSecondarySecret: Boolean = false,
  val isLocalFallback: Boolean = false,
)

data class SavedSandboxProviderConfig(
  val providerId: String,
  val displayName: String,
  val slug: String,
  val subtitle: String,
  val adapterKind: SandboxAdapterKind,
  val authScheme: SandboxAuthScheme,
  val baseUrl: String,
  val testEndpointPath: String,
  val keystoreAlias: String,
  val secondaryKeystoreAlias: String? = null,
  val primaryKeyLabel: String = "API Key",
  val secondaryKeyLabel: String? = null,
  val requiresSecondarySecret: Boolean = false,
  val isCustom: Boolean = false,
  val isLocalFallback: Boolean = false,
  val isConfigured: Boolean = false,
  val maskedPrimaryPreview: String? = null,
  val maskedSecondaryPreview: String? = null,
) {
  val isReadyToActivate: Boolean
    get() = isLocalFallback || isConfigured

  val endpointTargetLabel: String
    get() {
      if (isLocalFallback) return "local://ubuntu-proot"
      val host =
        baseUrl
          .removePrefix("https://")
          .removePrefix("http://")
          .removePrefix("wss://")
          .removePrefix("ws://")
          .substringBefore("/")
          .ifBlank { slug }
      return "$slug://$host"
    }
}

data class SandboxUsageSnapshot(
  val providerId: String,
  val providerName: String,
  val isSupportedByApi: Boolean = false,
  val remainingCreditsLabel: String? = null,
  val rateLimitLabel: String? = null,
  val activeSandboxesCount: Int? = null,
  val activeSessionCommands: Int = 0,
  val sessionDurationMs: Long = 0L,
  val lastCheckedStatus: String = "Session telemetry active",
  val isLoading: Boolean = false,
)

val PRECONFIGURED_SANDBOX_PROVIDERS: List<SandboxProviderCatalogEntry> =
  listOf(
    SandboxProviderCatalogEntry(
      id = "e2b",
      displayName = "E2B",
      slug = "e2b",
      subtitle = "Code Interpreter / Cloud Sandboxes",
      adapterKind = SandboxAdapterKind.E2B,
      authScheme = SandboxAuthScheme.X_API_KEY,
      defaultBaseUrl = "https://api.e2b.app",
      testEndpointPath = "/sandboxes",
      keystoreAlias = "byok_sandbox_e2b",
      primaryKeyLabel = "E2B API Key",
    ),
    SandboxProviderCatalogEntry(
      id = "daytona",
      displayName = "Daytona",
      slug = "daytona",
      subtitle = "Cloud Development Environments",
      adapterKind = SandboxAdapterKind.DAYTONA,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://app.daytona.io/api",
      testEndpointPath = "/sandbox",
      keystoreAlias = "byok_sandbox_daytona",
      primaryKeyLabel = "Daytona API Key",
    ),
    SandboxProviderCatalogEntry(
      id = "modal",
      displayName = "Modal",
      slug = "modal",
      subtitle = "Serverless Cloud Containers",
      adapterKind = SandboxAdapterKind.MODAL,
      authScheme = SandboxAuthScheme.DUAL_TOKEN_HEADER,
      defaultBaseUrl = "https://api.modal.com",
      testEndpointPath = "/v1/apps",
      keystoreAlias = "byok_sandbox_modal",
      secondaryKeystoreAlias = "byok_sandbox_sec_modal",
      primaryKeyLabel = "Token ID",
      secondaryKeyLabel = "Token Secret",
      requiresSecondarySecret = true,
    ),
    SandboxProviderCatalogEntry(
      id = "codesandbox",
      displayName = "CodeSandbox",
      slug = "codesandbox",
      subtitle = "Cloud Devboxes & SDK VMs",
      adapterKind = SandboxAdapterKind.CODESANDBOX,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.codesandbox.io",
      testEndpointPath = "/v1/vm/sandboxes",
      keystoreAlias = "byok_sandbox_codesandbox",
      primaryKeyLabel = "CodeSandbox API Token",
    ),
    SandboxProviderCatalogEntry(
      id = "gitpod",
      displayName = "Gitpod",
      slug = "gitpod",
      subtitle = "Cloud Dev Workspaces",
      adapterKind = SandboxAdapterKind.GITPOD,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.gitpod.io",
      testEndpointPath = "/v1/environments",
      keystoreAlias = "byok_sandbox_gitpod",
      primaryKeyLabel = "Gitpod Access Token",
    ),
    SandboxProviderCatalogEntry(
      id = "fly",
      displayName = "Fly.io Machines",
      slug = "fly",
      subtitle = "Firecracker MicroVMs",
      adapterKind = SandboxAdapterKind.FLY_MACHINES,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.machines.dev",
      testEndpointPath = "/v1/apps",
      keystoreAlias = "byok_sandbox_fly",
      primaryKeyLabel = "Fly API Token",
    ),
    SandboxProviderCatalogEntry(
      id = "runloop",
      displayName = "Runloop",
      slug = "runloop",
      subtitle = "AI Agent Devboxes",
      adapterKind = SandboxAdapterKind.RUNLOOP,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.runloop.ai",
      testEndpointPath = "/v1/devboxes",
      keystoreAlias = "byok_sandbox_runloop",
      primaryKeyLabel = "Runloop Bearer Key",
    ),
    SandboxProviderCatalogEntry(
      id = "codespaces",
      displayName = "GitHub Codespaces",
      slug = "codespaces",
      subtitle = "Cloud Dev Containers",
      adapterKind = SandboxAdapterKind.CODESPACES,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.github.com",
      testEndpointPath = "/user/codespaces",
      keystoreAlias = "byok_sandbox_codespaces",
      primaryKeyLabel = "GitHub Token (codespace scope)",
    ),
    SandboxProviderCatalogEntry(
      id = "northflank",
      displayName = "Northflank",
      slug = "northflank",
      subtitle = "Cloud Containers & Jobs",
      adapterKind = SandboxAdapterKind.NORTHFLANK,
      authScheme = SandboxAuthScheme.BEARER,
      defaultBaseUrl = "https://api.northflank.com",
      testEndpointPath = "/v1/projects",
      keystoreAlias = "byok_sandbox_northflank",
      primaryKeyLabel = "Northflank API Token",
    ),
    SandboxProviderCatalogEntry(
      id = "docker_local",
      displayName = "Ubuntu on device (PRoot)",
      slug = "local",
      subtitle = "On-device Linux runtime; no cloud account required",
      adapterKind = SandboxAdapterKind.DOCKER_LOCAL,
      authScheme = SandboxAuthScheme.NONE_LOCAL,
      defaultBaseUrl = "wss://localhost:8080/sandbox",
      testEndpointPath = "/health",
      keystoreAlias = "byok_sandbox_wss_bearer",
      primaryKeyLabel = "Optional Bridge Token",
      isLocalFallback = true,
    ),
  )
