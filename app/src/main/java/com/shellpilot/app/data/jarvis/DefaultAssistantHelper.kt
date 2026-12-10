package com.shellpilot.app.data.jarvis

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Helpers for checking and requesting Android Default Digital Assistant status and
 * system-wide Draw Over Other Apps overlay permissions for JARVIS.
 */
object DefaultAssistantHelper {

  fun isDefaultAssistant(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val roleHeld =
        runCatching {
          val roleManager = context.getSystemService(RoleManager::class.java)
          roleManager != null &&
            roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
            roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)
        }.getOrDefault(false)
      if (roleHeld) return true
    }

    val secureAssistant =
      runCatching { Settings.Secure.getString(context.contentResolver, "assistant") }.getOrNull()
    val flattened = secureAssistant?.trim().orEmpty()
    if (flattened.isEmpty()) return false
    val component = ComponentName.unflattenFromString(flattened)
    return component?.packageName == context.packageName || flattened.startsWith(context.packageName)
  }

  fun createRequestDefaultAssistantIntent(context: Context): Intent {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val roleManager = context.getSystemService(RoleManager::class.java)
      if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
        return roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
      }
    }
    return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  fun createVoiceInputSettingsIntent(): Intent =
    Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun canDrawOverlays(context: Context): Boolean =
    runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

  fun createOverlayPermissionIntent(context: Context): Intent =
    Intent(
      Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
      Uri.fromParts("package", context.packageName, null),
    )
}
