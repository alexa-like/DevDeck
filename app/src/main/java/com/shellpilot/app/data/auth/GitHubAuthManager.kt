package com.shellpilot.app.data.auth

import android.app.Activity
import android.content.Context
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitHubProfile
import com.shellpilot.app.domain.repository.GitHubAuthPort
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.OAuthCredential
import com.google.firebase.auth.OAuthProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Manages GitHub OAuth sign-in exclusively via Firebase Authentication (`github.com` provider)
 * requesting `repo` and `read:user` scopes.
 *
 * Extracts the OAuth access token into [SecureKeyVault] and provides a graceful
 * [GitHubAuthState.Unavailable] fallback when `app/google-services.json` is absent.
 */
class GitHubAuthManager(
  context: Context,
  private val keyVault: KeyVaultRepository,
  private val gitHubClient: GitHubRepositoryClient,
  dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : GitHubAuthPort {

  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + dispatcher)

  private val _authState = MutableStateFlow<GitHubAuthState>(GitHubAuthState.SignedOut)
  override val authState: StateFlow<GitHubAuthState> = _authState.asStateFlow()

  override val isFirebaseConfigured: Boolean
    get() = ensureFirebaseInitialized()

  init {
    scope.launch {
      refreshSession()
    }
  }

  override suspend fun refreshSession() {
    val existingToken = keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)
    if (!existingToken.isNullOrBlank()) {
      gitHubClient.fetchAuthenticatedProfile().fold(
        onSuccess = { profile ->
          _authState.value = GitHubAuthState.Connected(profile)
        },
        onFailure = { err ->
          val firebaseUser = currentFirebaseUserOrNull()
          if (firebaseUser != null) {
            _authState.value =
              GitHubAuthState.Connected(
                GitHubProfile(
                  username = firebaseUser.displayName ?: firebaseUser.email ?: "github-user",
                  displayName = firebaseUser.displayName,
                  avatarUrl = firebaseUser.photoUrl?.toString(),
                  isConnected = true,
                )
              )
          } else {
            _authState.value =
              GitHubAuthState.Error("Stored GitHub token check failed: ${err.message ?: "Network error"}")
          }
        },
      )
      return
    }

    if (!isFirebaseConfigured) {
      _authState.value =
        GitHubAuthState.Unavailable(
          "Firebase not initialized (missing app/google-services.json). Add google-services.json and enable GitHub OAuth in Firebase Console, or bind a GitHub PAT below."
        )
      return
    }

    val user = currentFirebaseUserOrNull()
    _authState.value =
      if (user != null) {
        GitHubAuthState.Connected(
          GitHubProfile(
            username = user.displayName ?: user.email ?: "github-operator",
            displayName = user.displayName,
            avatarUrl = user.photoUrl?.toString(),
            isConnected = true,
          )
        )
      } else {
        GitHubAuthState.SignedOut
      }
  }

  /**
   * Launches Firebase's federated OAuth sign-in flow configured exclusively for GitHub (`github.com`).
   */
  fun signInWithGitHub(activity: Activity) {
    if (!isFirebaseConfigured) {
      _authState.value =
        GitHubAuthState.Unavailable(
          "Add app/google-services.json and enable only the GitHub provider in Firebase Authentication to use 1-tap OAuth."
        )
      return
    }

    val auth =
      runCatching { FirebaseAuth.getInstance() }.getOrElse { err ->
        _authState.value =
          GitHubAuthState.Unavailable(err.message ?: "FirebaseAuth unavailable.")
        return
      }

    _authState.value = GitHubAuthState.Authenticating

    val provider =
      OAuthProvider.newBuilder(GITHUB_PROVIDER_ID)
        .setScopes(listOf("repo", "read:user"))
        .build()

    val pendingTask = auth.pendingAuthResult
    val authTask =
      pendingTask ?: auth.startActivityForSignInWithProvider(activity, provider)

    authTask
      .addOnSuccessListener { result ->
        scope.launch {
          handleAuthResult(result)
        }
      }
      .addOnFailureListener { error ->
        _authState.value =
          GitHubAuthState.Error(error.message ?: "GitHub OAuth sign-in failed.")
      }
  }

  private suspend fun handleAuthResult(result: AuthResult) {
    val oauthCredential = result.credential as? OAuthCredential
    val accessToken = oauthCredential?.accessToken
    if (!accessToken.isNullOrBlank()) {
      keyVault.storeKey(SecureKeyVault.ALIAS_GITHUB_PAT, accessToken.toCharArray())
    }

    val additionalProfile = result.additionalUserInfo?.profile
    val loginFromAdditional = additionalProfile?.get("login") as? String
    val avatarFromAdditional = additionalProfile?.get("avatar_url") as? String
    val user = result.user

    val hydratedProfile =
      if (!accessToken.isNullOrBlank()) {
        gitHubClient.fetchAuthenticatedProfile().getOrNull()
      } else {
        null
      }

    val profile =
      hydratedProfile
        ?: GitHubProfile(
          username = loginFromAdditional ?: user?.displayName ?: "github-user",
          displayName = user?.displayName ?: (additionalProfile?.get("name") as? String),
          avatarUrl = avatarFromAdditional ?: user?.photoUrl?.toString(),
          scopes = listOf("repo", "read:user"),
          isConnected = true,
        )

    _authState.value = GitHubAuthState.Connected(profile)
  }

  override suspend fun signOut() {
    runCatching {
      if (isFirebaseConfigured) {
        FirebaseAuth.getInstance().signOut()
      }
    }
    keyVault.revokeKey(SecureKeyVault.ALIAS_GITHUB_PAT)
    _authState.value =
      if (isFirebaseConfigured) {
        GitHubAuthState.SignedOut
      } else {
        GitHubAuthState.Unavailable(
          "Signed out. Add app/google-services.json + enable GitHub in Firebase Console for 1-tap OAuth, or bind a PAT below."
        )
      }
  }

  private fun ensureFirebaseInitialized(): Boolean {
    return runCatching {
      if (FirebaseApp.getApps(appContext).isNotEmpty()) {
        true
      } else {
        FirebaseApp.initializeApp(appContext) != null
      }
    }.getOrDefault(false)
  }

  private fun currentFirebaseUserOrNull() =
    if (isFirebaseConfigured) {
      runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    } else {
      null
    }

  companion object {
    const val GITHUB_PROVIDER_ID = "github.com"
  }
}
