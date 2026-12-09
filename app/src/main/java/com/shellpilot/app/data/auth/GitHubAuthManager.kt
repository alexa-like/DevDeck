package com.shellpilot.app.data.auth

import com.shellpilot.app.BuildConfig
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitHubProfile
import com.shellpilot.app.domain.repository.GitHubAuthPort
import com.shellpilot.app.domain.repository.KeyVaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class GitHubAuthManager internal constructor(
  private val keyVault: KeyVaultRepository,
  private val gitHubClient: GitHubRepositoryClient,
  dispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val oauthClientId: String = BuildConfig.SHELLPILOT_GITHUB_OAUTH_CLIENT_ID,
  private val deviceFlow: GitHubOAuthDeviceFlow = GitHubOAuthDeviceFlow(oauthClientId),
) : GitHubAuthPort {

  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val refreshMutex = Mutex()
  private var signInJob: Job? = null

  private val _authState = MutableStateFlow<GitHubAuthState>(GitHubAuthState.SignedOut)
  override val authState: StateFlow<GitHubAuthState> = _authState.asStateFlow()

  init {
    gitHubClient.setAccessTokenRefreshHandler(::ensureFreshAccessToken)
    scope.launch { refreshSession() }
  }

  override suspend fun refreshSession() {
    val existingToken = keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)
    if (!existingToken.isNullOrBlank()) {
      gitHubClient.fetchAuthenticatedProfile().fold(
        onSuccess = { profile -> _authState.value = GitHubAuthState.Connected(profile) },
        onFailure = { error ->
          _authState.value =
            GitHubAuthState.Error(
              "Stored GitHub token check failed: ${error.message ?: "Network error"}"
            )
        },
      )
    } else if (oauthClientId.isBlank()) {
      _authState.value =
        GitHubAuthState.Unavailable(
          "Direct GitHub sign-in is not configured. Add SHELLPILOT_GITHUB_OAUTH_CLIENT_ID to the app build."
        )
    } else {
      _authState.value = GitHubAuthState.SignedOut
    }
  }

  override fun signInWithGitHub() {
    if (oauthClientId.isBlank()) {
      _authState.value =
        GitHubAuthState.Unavailable(
          "Direct GitHub sign-in is not configured. Add SHELLPILOT_GITHUB_OAUTH_CLIENT_ID to the app build."
        )
      return
    }

    signInJob?.cancel()
    signInJob =
      scope.launch {
        _authState.value = GitHubAuthState.Authenticating
        try {
          val tokens =
            deviceFlow.authorize { authorization ->
              _authState.value =
                GitHubAuthState.AwaitingDeviceAuthorization(
                  userCode = authorization.userCode,
                  verificationUri = authorization.verificationUri,
                  expiresInSeconds = authorization.expiresInSeconds,
                )
            }
          currentCoroutineContext().ensureActive()
          keyVault.revokeKey(SecureKeyVault.ALIAS_GITHUB_REFRESH_TOKEN).getOrThrow()
          keyVault.revokeKey(SecureKeyVault.ALIAS_GITHUB_TOKEN_EXPIRES_AT).getOrThrow()
          saveTokens(tokens)
          val profile =
            gitHubClient.fetchAuthenticatedProfile().getOrThrow().copy(
              scopes = GitHubOAuthDeviceFlow.REQUESTED_SCOPES.split(' '),
            )
          _authState.value = GitHubAuthState.Connected(profile)
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _authState.value = GitHubAuthState.Error(error.message ?: "GitHub sign-in failed.")
        }
      }
  }

  override fun cancelSignIn() {
    signInJob?.cancel()
    signInJob = null
    if (_authState.value is GitHubAuthState.Authenticating ||
      _authState.value is GitHubAuthState.AwaitingDeviceAuthorization
    ) {
      _authState.value = GitHubAuthState.SignedOut
    }
  }

  override suspend fun signOut() {
    cancelSignIn()
    val revocations =
      listOf(
        SecureKeyVault.ALIAS_GITHUB_PAT,
        SecureKeyVault.ALIAS_GITHUB_REFRESH_TOKEN,
        SecureKeyVault.ALIAS_GITHUB_TOKEN_EXPIRES_AT,
      ).map { alias -> keyVault.revokeKey(alias) }
    revocations.firstOrNull { it.isFailure }?.getOrThrow()
    _authState.value = GitHubAuthState.SignedOut
  }

  private suspend fun ensureFreshAccessToken() {
    refreshMutex.withLock {
      val refreshToken = keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_REFRESH_TOKEN)
        ?: return
      val expiresAt =
        keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_TOKEN_EXPIRES_AT)?.toLongOrNull()
          ?: return
      if (System.currentTimeMillis() < expiresAt - TOKEN_REFRESH_EARLY_WINDOW_MS) return

      try {
        val refreshed = deviceFlow.refreshAccessToken(refreshToken)
        saveTokens(refreshed, previousRefreshToken = refreshToken)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _authState.value =
          GitHubAuthState.Error(error.message ?: "GitHub authorization expired. Sign in again.")
        throw error
      }
    }
  }

  private suspend fun saveTokens(
    tokens: GitHubOAuthTokens,
    previousRefreshToken: String? = null,
  ) {
    val refreshToken = tokens.refreshToken ?: previousRefreshToken
    if (refreshToken != null) {
      storeSecret(SecureKeyVault.ALIAS_GITHUB_REFRESH_TOKEN, refreshToken)
    }

    val expiresAt =
      tokens.expiresInSeconds?.let { System.currentTimeMillis() + it * 1_000L }
    if (expiresAt != null) {
      storeSecret(SecureKeyVault.ALIAS_GITHUB_TOKEN_EXPIRES_AT, expiresAt.toString())
    } else {
      keyVault.revokeKey(SecureKeyVault.ALIAS_GITHUB_TOKEN_EXPIRES_AT).getOrThrow()
    }
    storeSecret(SecureKeyVault.ALIAS_GITHUB_PAT, tokens.accessToken)
  }

  private suspend fun storeSecret(alias: String, value: String) {
    val secret = value.toCharArray()
    try {
      keyVault.storeKey(alias, secret).getOrThrow()
    } finally {
      secret.fill('\u0000')
    }
  }

  private companion object {
    const val TOKEN_REFRESH_EARLY_WINDOW_MS = 5 * 60 * 1_000L
  }
}
