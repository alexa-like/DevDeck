package com.shellpilot.app.data.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Coordinates optional Android BiometricPrompt authentication before unlocking
 * or modifying BYOK secrets in [SecureKeyVault].
 */
object BiometricUnlockHelper {
  private const val ALLOWED_AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_STRONG or
      BiometricManager.Authenticators.BIOMETRIC_WEAK or
      BiometricManager.Authenticators.DEVICE_CREDENTIAL

  fun canAuthenticate(context: Context): Boolean {
    val manager = BiometricManager.from(context)
    return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
  }

  fun promptUnlock(
    activity: FragmentActivity,
    title: String = "Unlock ShellPilot Key Vault",
    subtitle: String = "Authenticate to reveal or modify hardware-backed BYOK secrets",
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
  ) {
    if (!canAuthenticate(activity)) {
      onError("No biometric or device lock credential enrolled on this device.")
      return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt =
      BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            onSuccess()
          }

          override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
              errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
            ) {
              onError(errString.toString())
            }
          }
        },
      )

    val info =
      BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
        .build()
    prompt.authenticate(info)
  }
}
