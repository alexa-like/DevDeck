package com.shellpilot.app.presentation.shell.components

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import com.shellpilot.app.presentation.shell.NotificationTone
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.shellpilot.app.R
import com.shellpilot.app.data.security.BiometricUnlockHelper
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun SettingsScreen(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val activity = remember(context) { context.findFragmentActivity() }
  val isKeyActionLocked = uiState.isBiometricLockEnabled && !uiState.isVaultUnlocked
  LaunchedEffect(uiState.openRouterAuthorizationUrl) {
    val authorizationUrl = uiState.openRouterAuthorizationUrl ?: return@LaunchedEffect
    try {
      CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(authorizationUrl))
    } catch (_: ActivityNotFoundException) {
      onEvent(
        MainUiEvent.SetVaultStatusMessage(
          "No browser is available to complete OpenRouter sign-in."
        )
      )
    } finally {
      onEvent(MainUiEvent.ClearOpenRouterAuthorizationUrl)
    }
  }

  val requestBiometricUnlock: (() -> Unit) -> Unit = { onUnlocked ->
    if (!uiState.isBiometricLockEnabled || uiState.isVaultUnlocked) {
      onUnlocked()
    } else if (activity != null) {
      BiometricUnlockHelper.promptUnlock(
        activity = activity,
        title = "Authenticate for Key Vault",
        subtitle = "Verify identity (Face / Fingerprint / PIN) to view, add, edit, or revoke API keys",
        onSuccess = {
          onEvent(MainUiEvent.SetVaultUnlocked(true))
          onUnlocked()
        },
        onError = { msg -> onEvent(MainUiEvent.SetVaultStatusMessage(msg)) },
      )
    } else {
      onEvent(
        MainUiEvent.SetVaultStatusMessage(
          "Biometric prompt requires an active FragmentActivity."
        )
      )
    }
  }

  var pendingFallbackRevealAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val requestSecretRevealAuth: (() -> Unit) -> Unit = { onVerified ->
    if (activity != null && BiometricUnlockHelper.canAuthenticate(context)) {
      BiometricUnlockHelper.promptUnlock(
        activity = activity,
        title = "Verify Identity to Reveal Key",
        subtitle = "Confirm using fingerprint, face, or device password",
        onSuccess = {
          onEvent(MainUiEvent.SetVaultUnlocked(true))
          onVerified()
        },
        onError = { msg -> onEvent(MainUiEvent.SetVaultStatusMessage(msg)) },
      )
    } else if (uiState.isBiometricLockEnabled) {
      onEvent(
        MainUiEvent.SetVaultStatusMessage(
          "Enroll fingerprint or device lock screen in Android Settings to reveal saved keys."
        )
      )
    } else {
      pendingFallbackRevealAction = onVerified
    }
  }

  val activeProviderDetailTitle: String? =
    if (uiState.activeSettingsSection == SettingsSection.PROVIDERS && uiState.isProviderDetailOpen) {
      if (uiState.selectedProviderIdForConfig == CUSTOM_PROVIDER_SELECTION_ID) {
        stringResource(R.string.label_custom_provider)
      } else {
        uiState.providerConfigs
          .firstOrNull { it.providerId == uiState.selectedProviderIdForConfig }
          ?.displayName ?: SettingsSection.PROVIDERS.title
      }
    } else {
      null
    }

  if (pendingFallbackRevealAction != null) {
    AlertDialog(
      onDismissRequest = { pendingFallbackRevealAction = null },
      title = { Text("Confirm API Key Reveal") },
      text = {
        Text(
          "No biometric or device PIN is configured on this device. Reveal this saved API key temporarily?"
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            val action = pendingFallbackRevealAction
            pendingFallbackRevealAction = null
            action?.invoke()
          }
        ) {
          Text("Reveal Key")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingFallbackRevealAction = null }) {
          Text("Cancel")
        }
      },
    )
  }

  BackHandler {
    when {
      uiState.activeSettingsSection == SettingsSection.PROVIDERS && uiState.isProviderDetailOpen -> {
        onEvent(MainUiEvent.CloseProviderDetail)
      }
      uiState.activeSettingsSection != null -> {
        onEvent(MainUiEvent.SelectSettingsSection(null))
      }
      else -> {
        onEvent(MainUiEvent.CloseSettings)
      }
    }
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize().testTag("settings_screen")) {
    val isWide = maxWidth >= 640.dp
    val selectedSectionForWide = uiState.activeSettingsSection ?: SettingsSection.ACCOUNT

    Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
      SettingsTopBar(
        activeSection = if (isWide) null else uiState.activeSettingsSection,
        titleOverride = activeProviderDetailTitle,
        isBiometricLockEnabled = uiState.isBiometricLockEnabled,
        isVaultUnlocked = uiState.isVaultUnlocked,
        onBack = {
          when {
            uiState.activeSettingsSection == SettingsSection.PROVIDERS && uiState.isProviderDetailOpen -> {
              onEvent(MainUiEvent.CloseProviderDetail)
            }
            !isWide && uiState.activeSettingsSection != null -> {
              onEvent(MainUiEvent.SelectSettingsSection(null))
            }
            else -> {
              onEvent(MainUiEvent.CloseSettings)
            }
          }
        },
        onToggleLock = {
          if (uiState.isVaultUnlocked) {
            onEvent(MainUiEvent.SetVaultUnlocked(false))
          } else {
            requestBiometricUnlock {}
          }
        },
      )
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)


      if (isWide) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
          SettingsMenuList(
            uiState = uiState,
            selectedSection = selectedSectionForWide,
            onSelectSection = { section -> onEvent(MainUiEvent.SelectSettingsSection(section)) },
            modifier = Modifier.width(300.dp).fillMaxHeight(),
          )
          VerticalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            SettingsSectionContent(
              section = selectedSectionForWide,
              uiState = uiState,
              activity = activity,
              isKeyActionLocked = isKeyActionLocked,
              requestBiometricUnlock = requestBiometricUnlock,
              requestSecretRevealAuth = requestSecretRevealAuth,
              onEvent = onEvent,
            )
          }
        }
      } else {
        val currentSection = uiState.activeSettingsSection
        if (currentSection == null) {
          SettingsMenuList(
            uiState = uiState,
            selectedSection = null,
            onSelectSection = { section -> onEvent(MainUiEvent.SelectSettingsSection(section)) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
          )
        } else {
          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            SettingsSectionContent(
              section = currentSection,
              uiState = uiState,
              activity = activity,
              isKeyActionLocked = isKeyActionLocked,
              requestBiometricUnlock = requestBiometricUnlock,
              requestSecretRevealAuth = requestSecretRevealAuth,
              onEvent = onEvent,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsTopBar(
  activeSection: SettingsSection?,
  titleOverride: String? = null,
  isBiometricLockEnabled: Boolean,
  isVaultUnlocked: Boolean,
  onBack: () -> Unit,
  onToggleLock: () -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .statusBarsPadding()
          .heightIn(min = 50.dp)
          .padding(horizontal = 6.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f),
      ) {
        IconButton(
          onClick = onBack,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.cd_navigate_back),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = titleOverride ?: activeSection?.title ?: stringResource(R.string.action_settings),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("settings_top_bar_title"),
        )
      }

      if (isBiometricLockEnabled) {
        OutlinedButton(
          onClick = onToggleLock,
          shape = MaterialTheme.shapes.extraSmall,
          border =
            BorderStroke(
              1.dp,
              if (isVaultUnlocked) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
            ),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("settings_vault_lock_badge"),
        ) {
          Icon(
            imageVector = if (isVaultUnlocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
            contentDescription = stringResource(R.string.action_unlock_vault),
            tint =
              if (isVaultUnlocked) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
            modifier = Modifier.size(15.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (isVaultUnlocked) "UNLOCKED" else "LOCKED",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (isVaultUnlocked) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
          )
        }
      }
    }
  }
}

@Composable
private fun SettingsMenuList(
  uiState: MainUiState,
  selectedSection: SettingsSection?,
  onSelectSection: (SettingsSection) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.testTag("settings_menu_list"),
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(SettingsSection.entries, key = { it.name }, contentType = { "settings_section" }) { section ->
      val isSelected = section == selectedSection
      val badgeText =
        when (section) {
          SettingsSection.ACCOUNT -> uiState.accountProfile.username
          SettingsSection.APPEARANCE -> uiState.themeMode.name
          SettingsSection.PROVIDERS ->
            "${uiState.providerConfigs.count { it.protocol != LlmProviderType.CLI_BACKED && (!it.requiresApiKey || it.isKeyConfigured) }} READY"
          SettingsSection.LLM_USAGE ->
            "${uiState.providerConfigs.count { it.protocol != LlmProviderType.CLI_BACKED && it.isKeyConfigured }} KEYS"
          SettingsSection.CLI_PROVIDERS -> {
            val ready = uiState.cliProviderStates.values.count { it.isReady }
            val total = uiState.cliProviderStates.size.coerceAtLeast(CliProviderCatalog.PHASE_2A_DEFINITIONS.size)
            "$ready/$total READY"
          }
          SettingsSection.JARVIS ->
            if (uiState.jarvisConfig.isEnabled) "ACTIVE" else "OFF"
          SettingsSection.SANDBOX ->
            uiState.sandboxProviders
              .firstOrNull { it.providerId == uiState.activeSandboxProviderId }
              ?.displayName ?: "Local"
          SettingsSection.ENVIRONMENT_VARIABLES -> "COMING SOON"
          SettingsSection.CONNECTORS -> {
            val gh = if (uiState.gitHubAuthState is GitHubAuthState.Connected) 1 else 0
            val others = uiState.externalConnectors.count { it.isConfigured }
            val installedConnectors = uiState.connectors.count { it.isInstalled && it.isEnabled }
            "${gh + others + installedConnectors} ACTIVE"
          }
          SettingsSection.SECURITY ->
            if (uiState.isBiometricLockEnabled) {
              if (uiState.isVaultUnlocked) "BIOMETRIC ON" else "LOCKED"
            } else {
              "STANDARD"
            }
          SettingsSection.UPDATES ->
            if (uiState.appUpdateState.isUpdateAvailable) "UPDATE READY"
            else "v${uiState.appUpdateState.currentVersionName}"
        }

      Surface(
        shape = MaterialTheme.shapes.small,
        color =
          if (isSelected) ShellTheme.colors.surfaceSubtle
          else MaterialTheme.colorScheme.surface,
        border =
          BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
          ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("settings_section_card_${section.name.lowercase()}")
            .clickable { onSelectSection(section) },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = sectionIcon(section),
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(18.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = section.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = section.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = badgeText,
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.secondaryText,
            )
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
              contentDescription = null,
              tint = ShellTheme.colors.secondaryText,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }
  }
}

private fun sectionIcon(section: SettingsSection): ImageVector =
  when (section) {
    SettingsSection.ACCOUNT -> Icons.Outlined.AccountCircle
    SettingsSection.APPEARANCE -> Icons.Outlined.Palette
    SettingsSection.PROVIDERS -> Icons.Outlined.Hub
    SettingsSection.LLM_USAGE -> Icons.Outlined.Tune
    SettingsSection.CLI_PROVIDERS -> Icons.Outlined.Terminal
    SettingsSection.JARVIS -> Icons.Outlined.AutoAwesome
    SettingsSection.SANDBOX -> Icons.Outlined.Dns
    SettingsSection.ENVIRONMENT_VARIABLES -> Icons.Outlined.Tune
    SettingsSection.CONNECTORS -> Icons.Outlined.Extension
    SettingsSection.SECURITY -> Icons.Outlined.Security
    SettingsSection.UPDATES -> Icons.Outlined.SystemUpdate
  }

@Composable
private fun OpenRouterConnectionCard(
  isConnected: Boolean,
  isConnecting: Boolean,
  isLocked: Boolean,
  onConnect: () -> Unit,
  onDisconnect: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("openrouter_sign_in_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text("OpenRouter 1-Click Connect", style = MaterialTheme.typography.titleSmall)
      Text(
        "Sign in directly with OpenRouter. The account key stays in this device's encrypted vault; inference requests go directly to OpenRouter and may use your account credits.",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )
      if (isConnected) {
        Text(
          "Connected · key stored on this device",
          style = MaterialTheme.typography.labelMedium,
          color = ShellTheme.colors.diffAddedText,
        )
        OutlinedButton(
          onClick = onDisconnect,
          enabled = !isLocked && !isConnecting,
          modifier = Modifier.fillMaxWidth().testTag("openrouter_disconnect"),
        ) {
          Text("Remove OpenRouter key from this device")
        }
      } else {
        Button(
          onClick = onConnect,
          enabled = !isLocked && !isConnecting,
          modifier = Modifier.fillMaxWidth().testTag("openrouter_connect"),
        ) {
          Text(if (isConnecting) "Completing sign-in..." else "Sign in with OpenRouter")
        }
      }
    }
  }
}

@Composable
private fun SettingsSectionContent(
  section: SettingsSection,
  uiState: MainUiState,
  activity: FragmentActivity?,
  isKeyActionLocked: Boolean,
  requestBiometricUnlock: (() -> Unit) -> Unit,
  requestSecretRevealAuth: (() -> Unit) -> Unit,
  onEvent: (MainUiEvent) -> Unit,
) {
  when (section) {
    SettingsSection.ACCOUNT ->
      AccountSettingsPane(
        profile = uiState.accountProfile,
        gitHubAuthState = uiState.gitHubAuthState,
        onSaveProfile = { profile -> onEvent(MainUiEvent.UpdateAccountProfile(profile)) },
      )

    SettingsSection.APPEARANCE ->
      AppearanceSettingsPane(
        themeMode = uiState.themeMode,
        accentPreset = uiState.accentPreset,
        fontScale = uiState.fontScale,
        chatBubbleStyle = uiState.chatBubbleStyle,
        isMarketTelemetryEnabled = uiState.isMarketTelemetryEnabled,
        onSelectThemeMode = { mode -> onEvent(MainUiEvent.SetThemeMode(mode)) },
        onSelectAccentPreset = { preset -> onEvent(MainUiEvent.SetAccentPreset(preset)) },
        onSelectFontScale = { scale -> onEvent(MainUiEvent.SetFontScale(scale)) },
        onSelectChatBubbleStyle = { style -> onEvent(MainUiEvent.SetChatBubbleStyle(style)) },
        onSetMarketTelemetryEnabled = { enabled ->
          onEvent(MainUiEvent.SetMarketTelemetryEnabled(enabled))
        },
      )

    SettingsSection.JARVIS ->
      JarvisSettingsPane(
        config = uiState.jarvisConfig,
        onUpdateConfig = { config -> onEvent(MainUiEvent.UpdateJarvisConfig(config)) },
        providerConfigs = uiState.providerConfigs,
        onPermissionDenied = { msg ->
          onEvent(MainUiEvent.SetJarvisVoiceError(msg))
          onEvent(MainUiEvent.ShowNotification(msg, NotificationTone.ERROR))
        },
      )

    SettingsSection.CLI_PROVIDERS ->
      CliProvidersPane(
        uiState = uiState,
        onEvent = onEvent,
      )

    SettingsSection.LLM_USAGE ->
      LlmProvidersAndUsagePane(
        providerConfigs = uiState.providerConfigs,
        isTestingKey = uiState.isTestingProviderKey,
        keyValidationMessage = uiState.keyValidationMessage,
        keyValidationSuccess = uiState.keyValidationSuccess,
        revealedKeySecretsByAlias = uiState.revealedKeySecretsByAlias,
        onTestProviderKey = { protocol, baseUrl, keyInput, existingAlias, fallbackModel ->
          onEvent(
            MainUiEvent.TestProviderKey(
              protocol = protocol,
              baseUrl = baseUrl,
              apiKeyInput = keyInput,
              existingAlias = existingAlias,
              fallbackModel = fallbackModel,
            )
          )
        },
        onSavePreconfiguredKey = { providerId, apiKey ->
          onEvent(MainUiEvent.SaveProviderKey(providerId, apiKey))
        },
        onRevokeApiKey = { alias ->
          onEvent(MainUiEvent.RevokeByokKey(alias))
        },
        onSetKeyRoutingMode = { providerId, mode ->
          onEvent(MainUiEvent.SetProviderKeyRoutingMode(providerId, mode))
        },
        onRequestSecretRevealAuth = requestSecretRevealAuth,
        onRevealProviderKey = { alias -> onEvent(MainUiEvent.RevealProviderKey(alias)) },
        onHideProviderKey = { alias -> onEvent(MainUiEvent.HideProviderKey(alias)) },
        onStatusMessage = { msg -> onEvent(MainUiEvent.SetVaultStatusMessage(msg)) },
        providerUsageSnapshots = uiState.providerUsageSnapshots,
        sharedBackendUrl = uiState.sharedBackendUrl,
        effectiveBackendUrl =
          com.shellpilot.app.BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/').ifBlank {
            uiState.sharedBackendUrl
          },
        backendCapabilities = uiState.backendCapabilities,
        backendSyncStatus = uiState.backendSyncStatus,
        isSyncingBackend = uiState.isSyncingBackend,
        isTestingBackend = uiState.isTestingBackend,
        backendHealthPing = uiState.backendHealthPing,
        onSetSharedBackendUrl = { url -> onEvent(MainUiEvent.SetSharedBackendUrl(url)) },
        onSyncSharedBackend = { onEvent(MainUiEvent.SyncSharedBackend) },
        onTestSharedBackendConnection = { urlOverride ->
          onEvent(MainUiEvent.TestSharedBackendConnection(urlOverride))
        },
        routingPreference = uiState.routingPreference,
        chatModelSelection = uiState.chatModelSelection,
        isAutoPingingModels = uiState.isAutoPingingModels,
        lastAutoPingSummary = uiState.lastAutoPingSummary,
        onSelectRoutingPreference = { pref ->
          onEvent(MainUiEvent.SetRoutingPreference(pref))
        },
        onSelectChatModel = { sel ->
          onEvent(MainUiEvent.SelectChatModel(sel))
        },
        onPingAllReadyModels = { alwaysFreeOnly ->
          onEvent(MainUiEvent.PingAllReadyModels(alwaysFreeOnly = alwaysFreeOnly, forceAll = true))
        },
        onSwitchToFastestFreeModel = {
          onEvent(MainUiEvent.SwitchToFastestFreeModel(alwaysFreeOnly = true))
        },
      )

    SettingsSection.PROVIDERS ->
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("settings_providers_pane"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          OpenRouterConnectionCard(
            isConnected =
              uiState.providerConfigs
                .firstOrNull { it.providerId == "openrouter" }
                ?.apiKeys
                ?.any { it.label == "OpenRouter sign-in" } == true,
            isConnecting = uiState.isOpenRouterConnecting,
            isLocked = isKeyActionLocked,
            onConnect = { onEvent(MainUiEvent.StartOpenRouterSignIn) },
            onDisconnect = { onEvent(MainUiEvent.DisconnectOpenRouter) },
          )
        }
        item {
          ProviderConfigSection(
            providers = uiState.providerConfigs,
            selectedProviderId = uiState.selectedProviderIdForConfig,
            isDetailOpen = uiState.isProviderDetailOpen,
            viewMode = uiState.providerViewMode,
            isTestingKey = uiState.isTestingProviderKey,
            keyValidationMessage = uiState.keyValidationMessage,
            keyValidationSuccess = uiState.keyValidationSuccess,
            isFetchingModels = uiState.isFetchingModels,
            isBatchTestingModels = uiState.isBatchTestingModels,
            testingModelIds = uiState.testingModelIds,
            testingKeyAliases = uiState.testingKeyAliases,
            revealedKeySecretsByAlias = uiState.revealedKeySecretsByAlias,
            onChangeViewMode = { mode -> onEvent(MainUiEvent.SetProviderViewMode(mode)) },
            onOpenProviderDetail = { id -> onEvent(MainUiEvent.OpenProviderDetail(id)) },
            onSelectProvider = { id -> onEvent(MainUiEvent.SelectConfigProvider(id)) },
            onTestProviderKey = { protocol, baseUrl, keyInput, existingAlias, fallbackModel ->
              onEvent(
                MainUiEvent.TestProviderKey(
                  protocol = protocol,
                  baseUrl = baseUrl,
                  apiKeyInput = keyInput,
                  existingAlias = existingAlias,
                  fallbackModel = fallbackModel,
                )
              )
            },
            onSavePreconfiguredKey = { providerId, apiKey ->
              onEvent(MainUiEvent.SaveProviderKey(providerId, apiKey))
            },
            onAddProviderApiKey = { providerId, label, apiKey ->
              onEvent(MainUiEvent.AddProviderApiKey(providerId, label, apiKey))
            },
            onRevokeProviderApiKey = { providerId, alias ->
              onEvent(MainUiEvent.RevokeProviderApiKey(providerId, alias))
            },
            onTestSavedProviderKey = { providerId, alias ->
              onEvent(MainUiEvent.TestSavedProviderKey(providerId, alias))
            },
            onTestAllProviderKeys = { providerId ->
              onEvent(MainUiEvent.TestAllProviderKeys(providerId))
            },
            onSetKeyRoutingMode = { providerId, mode ->
              onEvent(MainUiEvent.SetProviderKeyRoutingMode(providerId, mode))
            },
            onRequestSecretRevealAuth = requestSecretRevealAuth,
            onRevealProviderKey = { alias -> onEvent(MainUiEvent.RevealProviderKey(alias)) },
            onHideProviderKey = { alias -> onEvent(MainUiEvent.HideProviderKey(alias)) },
            onSaveCustomProvider = { providerId, name, baseUrl, protocol, apiKey ->
              onEvent(
                MainUiEvent.SaveCustomProvider(
                  providerId = providerId,
                  displayName = name,
                  baseUrl = baseUrl,
                  protocol = protocol,
                  apiKey = apiKey,
                )
              )
            },
            onRevokeProviderKey = { alias -> onEvent(MainUiEvent.RevokeByokKey(alias)) },
            onDeleteCustomProvider = { providerId ->
              onEvent(MainUiEvent.DeleteCustomProvider(providerId))
            },
            onFetchModels = { providerId -> onEvent(MainUiEvent.FetchProviderModels(providerId)) },
            onTestSingleModel = { providerId, modelId ->
              onEvent(MainUiEvent.TestSingleModel(providerId, modelId))
            },
            onTestAllModels = { providerId, modelIds ->
              onEvent(MainUiEvent.TestAllProviderModels(providerId, modelIds))
            },
            onStopBatchModelTesting = { onEvent(MainUiEvent.StopBatchModelTesting) },
            onSaveEnabledModels = { providerId, enabledModelIds ->
              onEvent(MainUiEvent.SaveProviderEnabledModels(providerId, enabledModelIds))
            },
            onAddManualModel = { providerId, modelId, displayName ->
              onEvent(MainUiEvent.AddManualProviderModel(providerId, modelId, displayName))
            },
            onRemoveManualModel = { providerId, modelId ->
              onEvent(MainUiEvent.RemoveManualProviderModel(providerId, modelId))
            },
            onStatusMessage = { msg -> onEvent(MainUiEvent.SetVaultStatusMessage(msg)) },
            isKeyActionLocked = isKeyActionLocked,
            onRequestBiometricUnlock = requestBiometricUnlock,
          )
        }
      }

    SettingsSection.SANDBOX ->
      SandboxSettingsDetailPane(
        sandboxProviders = uiState.sandboxProviders,
        activeSandboxProviderId = uiState.activeSandboxProviderId,
        selectedSandboxProviderId = uiState.selectedSandboxProviderIdForConfig,
        isTestingSandboxConnection = uiState.isTestingSandboxConnection,
        sandboxValidationMessage = uiState.sandboxValidationMessage,
        sandboxValidationSuccess = uiState.sandboxValidationSuccess,
        sandboxConnectionState = uiState.sandboxConnectionState,
        sandboxEndpointUrl = uiState.sandboxEndpointUrl,
        sandboxUsage = uiState.sandboxUsage,
        isKeyActionLocked = isKeyActionLocked,
        onRequestBiometricUnlock = requestBiometricUnlock,
        onSelectProvider = { id -> onEvent(MainUiEvent.SelectSandboxConfigProvider(id)) },
        onTestConnection = { providerId, primaryKey, secondaryKey, customName, customUrl ->
          onEvent(
            MainUiEvent.TestSandboxProviderConnection(
              providerId = providerId,
              primaryKeyInput = primaryKey,
              secondaryKeyInput = secondaryKey,
              customName = customName,
              customBaseUrl = customUrl,
            )
          )
        },
        onSaveAndActivatePreconfigured = { providerId, primaryKey, secondaryKey ->
          onEvent(
            MainUiEvent.SaveAndActivatePreconfiguredSandbox(
              providerId = providerId,
              primaryKey = primaryKey,
              secondaryKey = secondaryKey,
            )
          )
        },
        onSaveAndActivateCustom = { providerId, name, baseUrl, apiKey ->
          onEvent(
            MainUiEvent.SaveAndActivateCustomSandbox(
              providerId = providerId,
              displayName = name,
              baseUrl = baseUrl,
              apiKey = apiKey,
            )
          )
        },
        onActivateProvider = { providerId ->
          onEvent(MainUiEvent.ActivateSandboxProvider(providerId))
        },
        onRevokeSandboxKey = { provider ->
          onEvent(MainUiEvent.RevokeSandboxProviderKey(provider))
        },
        onDeleteCustomSandbox = { providerId ->
          onEvent(MainUiEvent.DeleteCustomSandboxProvider(providerId))
        },
        onDisconnectActiveSandbox = { onEvent(MainUiEvent.DisconnectActiveSandbox) },
        onRefreshUsage = { onEvent(MainUiEvent.RefreshSandboxUsage) },
        onOpenWssBridgeSheet = { onEvent(MainUiEvent.SetSandboxConfigOpen(true)) },
        prootEnvironment = uiState.prootEnvironment,
        prootSetupProgress = uiState.prootSetupProgress,
        prootPackageUpdateState = uiState.prootPackageUpdateState,
        prootDiagnosticReport = uiState.prootDiagnosticReport,
        isRuntimeDiagnosticOpen = uiState.isRuntimeDiagnosticOpen,
        onRuntimeDiagnosticsOpenChanged = { open ->
          onEvent(MainUiEvent.SetRuntimeDiagnosticOpen(open))
        },
        onRefreshProotEnvironment = { onEvent(MainUiEvent.RefreshProotEnvironment) },
        onStartProotProvisioning = { force ->
          onEvent(MainUiEvent.StartProotProvisioning(force))
        },
        onCheckProotPackageUpdates = { onEvent(MainUiEvent.CheckProotPackageUpdates) },
        onUpdateProotPackages = { onEvent(MainUiEvent.UpdateProotPackages) },
        onPauseProotSetup = { onEvent(MainUiEvent.PauseProotProvisioning) },
        onResumeProotSetup = { onEvent(MainUiEvent.ResumeProotProvisioning) },
        onRunProotDiagnostic = { onEvent(MainUiEvent.RunProotDiagnostic()) },
      )

    SettingsSection.ENVIRONMENT_VARIABLES -> EnvVarsPlaceholderPane()

    SettingsSection.CONNECTORS ->
      ConnectorsScreen(
        uiState = uiState,
        isKeyActionLocked = isKeyActionLocked,
        onRequestBiometricUnlock = requestBiometricUnlock,
        onEvent = onEvent,
      )

    SettingsSection.SECURITY ->
      SecuritySettingsPane(
        uiState = uiState,
        activity = activity,
        isKeyActionLocked = isKeyActionLocked,
        requestBiometricUnlock = requestBiometricUnlock,
        onEvent = onEvent,
      )

    SettingsSection.UPDATES ->
      AppUpdatesPane(
        state = uiState.appUpdateState,
        onCheckForUpdates = { onEvent(MainUiEvent.CheckForAppUpdates) },
        onDownloadUpdate = { onEvent(MainUiEvent.DownloadAppUpdate) },
      )
  }
}

@Composable
private fun AccountSettingsPane(
  profile: AccountProfile,
  gitHubAuthState: GitHubAuthState,
  onSaveProfile: (AccountProfile) -> Unit,
) {
  var usernameDraft by remember(profile.username) { mutableStateOf(profile.username) }
  var bioDraft by remember(profile.bio) { mutableStateOf(profile.bio) }
  var avatarPresetDraft by remember(profile.avatarPreset) { mutableIntStateOf(profile.avatarPreset) }
  val avatarLabels = listOf("OP", "DV", "SH", "AI", "HX", "NX")

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_account_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary,
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.size(56.dp).testTag("account_avatar_preview"),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = avatarLabels.getOrElse(avatarPresetDraft) { "OP" },
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = usernameDraft.ifBlank { "Operator" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (gitHubAuthState is GitHubAuthState.Connected) {
                    "Linked GitHub: @${gitHubAuthState.profile.username}"
                  } else {
                    "Local Operator Profile"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            avatarLabels.forEachIndexed { idx, tag ->
              val selected = idx == avatarPresetDraft
              Surface(
                shape = CircleShape,
                color =
                  if (selected) MaterialTheme.colorScheme.primary
                  else ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier =
                  Modifier.size(48.dp)
                    .testTag("account_avatar_option_$idx")
                    .clickable { avatarPresetDraft = idx },
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.Center,
                ) {
                  Text(
                    text = tag,
                    style = ShellCodeTextStyles.toolBadge,
                    color =
                      if (selected) MaterialTheme.colorScheme.onPrimary
                      else MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }

          OutlinedTextField(
            value = usernameDraft,
            onValueChange = { usernameDraft = it },
            label = { Text("Username") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("account_username_input"),
          )

          OutlinedTextField(
            value = bioDraft,
            onValueChange = { bioDraft = it },
            label = { Text("Bio") },
            minLines = 2,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodySmall,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("account_bio_input"),
          )

          Button(
            onClick = {
              onSaveProfile(
                AccountProfile(
                  username = usernameDraft.trim().ifBlank { "Operator" },
                  bio = bioDraft.trim(),
                  avatarPreset = avatarPresetDraft,
                )
              )
            },
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save_account_button"),
          ) {
            Text("Save Profile")
          }
        }
      }
    }
  }
}

@Composable
private fun AppearanceSettingsPane(
  themeMode: ThemeMode,
  accentPreset: UiAccentPreset,
  fontScale: UiFontScale,
  chatBubbleStyle: ChatBubbleStyle,
  isMarketTelemetryEnabled: Boolean,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onSelectAccentPreset: (UiAccentPreset) -> Unit,
  onSelectFontScale: (UiFontScale) -> Unit,
  onSelectChatBubbleStyle: (ChatBubbleStyle) -> Unit,
  onSetMarketTelemetryEnabled: (Boolean) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_appearance_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      AppearanceOptionGroup(
        title = "THEME MODE",
        options = ThemeMode.entries.map { it to when (it) {
          ThemeMode.SYSTEM -> "System Default"
          ThemeMode.LIGHT -> "Light"
          ThemeMode.DARK -> "Dark"
        } },
        selected = themeMode,
        tagPrefix = "appearance_theme",
        onSelect = onSelectThemeMode,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "ACCENT COLOR",
        options = UiAccentPreset.entries.map { it to it.label },
        selected = accentPreset,
        tagPrefix = "appearance_accent",
        onSelect = onSelectAccentPreset,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "FONT SIZE",
        options = UiFontScale.entries.map { it to it.label },
        selected = fontScale,
        tagPrefix = "appearance_font",
        onSelect = onSelectFontScale,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "CHAT BUBBLE STYLE",
        options = ChatBubbleStyle.entries.map { it to it.label },
        selected = chatBubbleStyle,
        tagPrefix = "appearance_bubble",
        onSelect = onSelectChatBubbleStyle,
      )
    }

    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ShowChart,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(
                text = "Developer Telemetry Strip",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Show experimental market stream monitor in top bar",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }
          Switch(
            checked = isMarketTelemetryEnabled,
            onCheckedChange = onSetMarketTelemetryEnabled,
            colors =
              SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
              ),
            modifier = Modifier.testTag("market_telemetry_toggle"),
          )
        }
      }
    }
  }
}

@Composable
private fun <T : Enum<T>> AppearanceOptionGroup(
  title: String,
  options: List<Pair<T, String>>,
  selected: T,
  tagPrefix: String,
  onSelect: (T) -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = title,
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        options.forEach { (value, label) ->
          val isSelected = value == selected
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color =
              if (isSelected) MaterialTheme.colorScheme.primary
              else ShellTheme.colors.surfaceSubtle,
            border =
              BorderStroke(
                1.dp,
                if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("${tagPrefix}_${value.name.lowercase()}")
                .clickable { onSelect(value) },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = label,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (isSelected) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EnvVarsPlaceholderPane() {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_env_vars_pane"),
    contentPadding = PaddingValues(16.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("env_vars_coming_soon_card"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(32.dp),
          )
          Text(
            text = stringResource(R.string.env_vars_coming_soon_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.env_vars_coming_soon_body),
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}

@Composable
private fun SecuritySettingsPane(
  uiState: MainUiState,
  activity: FragmentActivity?,
  isKeyActionLocked: Boolean,
  requestBiometricUnlock: (() -> Unit) -> Unit,
  onEvent: (MainUiEvent) -> Unit,
) {
  val context = LocalContext.current
  val canAuthenticateHardware = remember(context) { BiometricUnlockHelper.canAuthenticate(context) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_security_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Biometric Lock Gate Card
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Outlined.Fingerprint,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Biometric Authentication Gate",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text =
                    "Require Face / Fingerprint / Device PIN before viewing, adding, editing, or revoking API keys",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
            Switch(
              checked = uiState.isBiometricLockEnabled,
              onCheckedChange = { enable ->
                if (!enable) {
                  if (isKeyActionLocked) {
                    requestBiometricUnlock {
                      onEvent(MainUiEvent.SetBiometricLockEnabled(false))
                    }
                  } else {
                    onEvent(MainUiEvent.SetBiometricLockEnabled(false))
                  }
                } else if (canAuthenticateHardware) {
                  onEvent(MainUiEvent.SetBiometricLockEnabled(true))
                } else {
                  onEvent(
                    MainUiEvent.SetVaultStatusMessage(
                      "Enroll biometric or device lock screen in Android Settings first."
                    )
                  )
                }
              },
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                  checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
              modifier = Modifier.testTag("biometric_lock_toggle"),
            )
          }

          if (uiState.isBiometricLockEnabled) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedButton(
                onClick = {
                  if (uiState.isVaultUnlocked) {
                    onEvent(MainUiEvent.SetVaultUnlocked(false))
                  } else {
                    requestBiometricUnlock {}
                  }
                },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_lock_toggle_btn"),
              ) {
                Icon(
                  imageVector =
                    if (uiState.isVaultUnlocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  if (uiState.isVaultUnlocked) "Lock Key Vault Now"
                  else "Unlock with Biometrics / PIN"
                )
              }
            }
          }
        }
      }
    }

    // 2. Always Allow Agent Changes Toggle
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Outlined.Security,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
              Text(
                text = "Always Allow Agent Changes",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Automatically approve agent tool actions across sessions",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }
          Switch(
            checked = uiState.isAlwaysAllowEnabled,
            onCheckedChange = { enabled -> onEvent(MainUiEvent.SetAlwaysAllow(enabled)) },
            colors =
              SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
              ),
            modifier = Modifier.testTag("always_allow_toggle"),
          )
        }
      }
    }

    // 3. Hardware Keystore Vault Slots (Biometric gated when locked)
    items(uiState.keySlots, key = { it.id }, contentType = { "key_slot" }) { slot ->
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
          Modifier.fillMaxWidth()
            .testTag("key_slot_${slot.id}")
            .clickable {
              if (isKeyActionLocked) {
                requestBiometricUnlock { onEvent(MainUiEvent.SelectKeySlot(slot)) }
              } else {
                onEvent(MainUiEvent.SelectKeySlot(slot))
              }
            },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = slot.providerName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (isKeyActionLocked && slot.isConfigured) {
                    "${slot.alias} · LOCKED (Biometric Required)"
                  } else if (slot.maskedPreview != null) {
                    "${slot.alias} · ${slot.maskedPreview}"
                  } else {
                    "${slot.alias} · ${slot.storageBackend}"
                  },
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (slot.isConfigured) "BOUND" else "UNSET",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (slot.isConfigured) ShellTheme.colors.diffAddedText
              else ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}
