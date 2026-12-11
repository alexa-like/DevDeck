package com.shellpilot.app.presentation.shell.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProotSetupTarget
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinuxRuntimeDiagnosticPane(
  environment: ProotEnvironmentSnapshot,
  setupProgress: ProotSetupProgress,
  packageUpdateState: ProotPackageUpdateState = ProotPackageUpdateState(),
  diagnosticReport: ProotDiagnosticReport,
  onRefreshEnvironment: () -> Unit,
  onStartProvisioning: (forceReinstall: Boolean) -> Unit,
  onStartUbuntuInstall: (forceReinstall: Boolean) -> Unit = { onStartProvisioning(it) },
  onStartPackageInstall: (forceReinstall: Boolean) -> Unit = { onStartProvisioning(it) },
  onCheckPackageUpdates: () -> Unit = {},
  onUpdatePackages: () -> Unit = {},
  onPauseSetup: () -> Unit = {},
  onResumeSetup: () -> Unit = {},
  onRunDiagnostic: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val registryOwner = LocalActivityResultRegistryOwner.current
  val notificationPermissionLauncher =
    if (registryOwner != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    } else {
      null
    }

  fun requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && notificationPermissionLauncher != null) {
      val granted =
        runCatching {
          ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        }.getOrDefault(true)
      if (!granted) {
        runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
      }
    }
  }

  val isUbuntuActive =
    setupProgress.activeTarget == ProotSetupTarget.UBUNTU ||
      setupProgress.activeTarget == ProotSetupTarget.NONE
  val isUbuntuRunning = setupProgress.isRunning && isUbuntuActive
  val isUbuntuError =
    setupProgress.stage == ProotProvisionStage.ERROR &&
      isUbuntuActive &&
      packageUpdateState.errorMessage == null
  val ubuntuFraction =
    when {
      isUbuntuRunning -> setupProgress.progressFraction.coerceIn(0f, 1f)
      isUbuntuError -> setupProgress.progressFraction.coerceIn(0f, 1f)
      environment.isRootfsReady -> 1f
      else -> 0f
    }
  val ubuntuStatusMessage =
    when {
      isUbuntuRunning -> setupProgress.statusMessage
      isUbuntuError -> setupProgress.statusMessage
      setupProgress.activeTarget == ProotSetupTarget.UBUNTU &&
        setupProgress.stage == ProotProvisionStage.READY ->
        setupProgress.statusMessage
      environment.isRootfsReady ->
        "Ubuntu 24.04 ARM64 is installed (${environment.rootfsSizeMb} MB). Projects stay safe in /root/projects."
      else -> "Download and set up the Ubuntu 24.04 ARM64 Linux system."
    }

  val isPackagesActive = setupProgress.activeTarget == ProotSetupTarget.PACKAGES
  val isUpdatesActive = setupProgress.activeTarget == ProotSetupTarget.UPDATES
  val isPackagesRunning = setupProgress.isRunning && isPackagesActive
  val isPackagesError =
    setupProgress.stage == ProotProvisionStage.ERROR &&
      (isPackagesActive || isUpdatesActive)
  val packagesFraction =
    when {
      (isPackagesActive || isUpdatesActive) && setupProgress.isRunning ->
        setupProgress.progressFraction.coerceIn(0f, 1f)
      isPackagesError -> setupProgress.progressFraction.coerceIn(0f, 1f)
      (isPackagesActive || isUpdatesActive) && setupProgress.stage == ProotProvisionStage.READY -> 1f
      environment.areDevPackagesReady -> 1f
      else -> 0f
    }
  val packagesStatusMessage =
    when {
      (isPackagesActive || isUpdatesActive) &&
        (setupProgress.isRunning ||
          setupProgress.stage == ProotProvisionStage.READY ||
          setupProgress.stage == ProotProvisionStage.ERROR) -> setupProgress.statusMessage
      !environment.isRootfsReady ->
        "Install Ubuntu 24.04 first before downloading developer packages."
      environment.areDevPackagesReady ->
        "Developer packages are installed and ready."
      else ->
        "Tap Install Packages to download Node.js, npm, Python 3, Git, cURL, and build tools."
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("linux_runtime_diagnostic_pane"),
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Native Binaries & PRoot Environment Check
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("proot_env_status_card"),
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
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
              )
              Column {
                Text(
                  text = stringResource(R.string.runtime_diag_title),
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "On-Device Ubuntu 24.04 ARM64 PRoot Container",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }

            IconButton(
              onClick = onRefreshEnvironment,
              modifier =
                Modifier.minimumInteractiveComponentSize().testTag("refresh_proot_env_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = stringResource(R.string.cd_refresh_runtime),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

          DiagnosticKeyValueRow(
            label = "libproot.so",
            value = if (environment.hasProotBinary) "PRESENT" else "MISSING",
            isHealthy = environment.hasProotBinary,
          )
          DiagnosticKeyValueRow(
            label = "libproot-loader.so",
            value = if (environment.hasProotLoaderBinary) "PRESENT" else "MISSING",
            isHealthy = environment.hasProotLoaderBinary,
          )
          DiagnosticKeyValueRow(
            label = "Ubuntu 24.04 Rootfs",
            value =
              if (environment.isRootfsReady) "READY (${environment.rootfsSizeMb} MB)"
              else "NOT INSTALLED",
            isHealthy = environment.isRootfsReady,
          )
          DiagnosticKeyValueRow(
            label = "Developer Packages",
            value = if (environment.areDevPackagesReady) "READY" else "NOT INSTALLED",
            isHealthy = environment.areDevPackagesReady,
          )

          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "ABIs: ${environment.supportedAbis}",
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "PROOT_LOADER=${environment.prootLoaderPath}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "PROOT_TMP_DIR=${environment.prootTmpDirPath}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "WORKSPACE=${environment.projectsDirPath}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }

          if (!environment.areNativeBinariesPresent) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth().testTag("missing_jni_libs_banner"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Icon(
                  imageVector = Icons.Outlined.WarningAmber,
                  contentDescription = null,
                  tint = ShellTheme.colors.dangerAccent,
                  modifier = Modifier.size(18.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "ARM64 Native Binaries Required for Device Execution",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text =
                      "Place compiled ARM64 ELF binaries libproot.so and libproot-loader.so in app/src/main/jniLibs/arm64-v8a/ before building for a physical ARM64 phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
              }
            }
          }
        }
      }
    }

    // 2. Separated Ubuntu Base Setup + Developer Packages Setup & Updates
    item {
      Column(
        modifier = Modifier.fillMaxWidth().testTag("ubuntu_provisioner_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // 2A. Ubuntu 24.04 Base System Card
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("ubuntu_base_card"),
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
              Text(
                text = "UBUNTU 24.04 BASE SYSTEM",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${(ubuntuFraction * 100).toInt()}%",
                style = ShellCodeTextStyles.toolBadge,
                color =
                  when {
                    isUbuntuError -> ShellTheme.colors.dangerAccent
                    environment.isRootfsReady && !isUbuntuRunning -> ShellTheme.colors.diffAddedText
                    else -> ShellTheme.colors.secondaryText
                  },
              )
            }

            Text(
              text = ubuntuStatusMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.testTag("ubuntu_setup_status"),
            )

            LinearProgressIndicator(
              progress = { ubuntuFraction },
              modifier = Modifier.fillMaxWidth().testTag("proot_setup_progress_bar"),
              color =
                if (isUbuntuError) ShellTheme.colors.dangerAccent
                else MaterialTheme.colorScheme.primary,
              trackColor = ShellTheme.colors.surfaceSubtle,
            )

            if (isUbuntuError && !setupProgress.errorMessage.isNullOrBlank()) {
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = ShellTheme.colors.diffRemovedBg,
                border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth().testTag("proot_setup_error_box"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = ShellTheme.colors.dangerAccent,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = setupProgress.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (!environment.isRootfsReady || isUbuntuError || isUbuntuRunning) {
                Button(
                  onClick = {
                    requestNotificationPermissionIfNeeded()
                    onStartUbuntuInstall(false)
                  },
                  enabled = !setupProgress.isRunning,
                  shape = MaterialTheme.shapes.small,
                  elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.primary,
                      contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                  modifier =
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_ubuntu_button"),
                ) {
                  if (isUbuntuRunning) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(16.dp),
                      strokeWidth = 2.dp,
                      color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Installing Ubuntu...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                  } else {
                    Icon(
                      imageVector = Icons.Outlined.Download,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                      if (isUbuntuError && environment.isRootfsReady) "Retry Ubuntu Setup"
                      else stringResource(R.string.action_install_ubuntu),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              } else {
                OutlinedButton(
                  onClick = {},
                  enabled = false,
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier =
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_ubuntu_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Ubuntu already installed", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
              }

              if (isUbuntuRunning) {
                OutlinedButton(
                  onClick = if (setupProgress.isPaused) onResumeSetup else onPauseSetup,
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("pause_resume_proot_setup_button"),
                ) {
                  Icon(
                    imageVector =
                      if (setupProgress.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (setupProgress.isPaused) "Resume" else "Pause")
                }
              }

              if (environment.isRootfsReady && !setupProgress.isRunning && !isUbuntuError) {
                OutlinedButton(
                  onClick = {
                    requestNotificationPermissionIfNeeded()
                    onStartUbuntuInstall(true)
                  },
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("force_reinstall_proot_button"),
                ) {
                  Text("Clean Reinstall")
                }
              }
            }
          }
        }

        // 2B. Developer Packages & Updates Card
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("ubuntu_packages_card"),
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
              Text(
                text = "DEVELOPER PACKAGES",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${(packagesFraction * 100).toInt()}%",
                style = ShellCodeTextStyles.toolBadge,
                color =
                  when {
                    isPackagesError -> ShellTheme.colors.dangerAccent
                    environment.areDevPackagesReady && !isPackagesRunning && !packageUpdateState.isUpdating ->
                      ShellTheme.colors.diffAddedText
                    else -> ShellTheme.colors.secondaryText
                  },
              )
            }

            Text(
              text = packagesStatusMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.testTag("packages_setup_status"),
            )

            LinearProgressIndicator(
              progress = { packagesFraction },
              modifier = Modifier.fillMaxWidth().testTag("packages_setup_progress_bar"),
              color =
                if (isPackagesError) ShellTheme.colors.dangerAccent
                else MaterialTheme.colorScheme.primary,
              trackColor = ShellTheme.colors.surfaceSubtle,
            )

            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              PackageStatusChip(label = "Node.js", installed = environment.hasNode)
              PackageStatusChip(label = "npm", installed = environment.hasNpm)
              PackageStatusChip(label = "Python 3", installed = environment.hasPython3)
              PackageStatusChip(label = "Git", installed = environment.hasGit)
              PackageStatusChip(label = "cURL", installed = environment.hasCurl)
              PackageStatusChip(label = "Build Tools", installed = environment.hasBuildTools)
            }

            if (setupProgress.packageDownloadBytes != null &&
              (isPackagesActive || isUpdatesActive)
            ) {
              val mb = setupProgress.packageDownloadBytes.toDouble() / (1024.0 * 1024.0)
              val fetchedMb = setupProgress.packageDownloadedBytes.toDouble() / (1024.0 * 1024.0)
              Text(
                text = "Downloaded ${"%.1f".format(fetchedMb)} / ${"%.1f".format(mb)} MB",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            }

            if (isPackagesError && !setupProgress.errorMessage.isNullOrBlank()) {
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = ShellTheme.colors.diffRemovedBg,
                border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth().testTag("packages_setup_error_box"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(10.dp),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = ShellTheme.colors.dangerAccent,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = setupProgress.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (!environment.areDevPackagesReady || isPackagesError || isPackagesRunning) {
                Button(
                  onClick = {
                    requestNotificationPermissionIfNeeded()
                    onStartPackageInstall(false)
                  },
                  enabled =
                    environment.isRootfsReady &&
                      !setupProgress.isRunning &&
                      !packageUpdateState.isChecking &&
                      !packageUpdateState.isUpdating,
                  shape = MaterialTheme.shapes.small,
                  elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.primary,
                      contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                  modifier =
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_packages_button"),
                ) {
                  if (isPackagesRunning) {
                    CircularProgressIndicator(
                      modifier = Modifier.size(16.dp),
                      strokeWidth = 2.dp,
                      color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Installing Packages...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                  } else {
                    Icon(
                      imageVector = Icons.Outlined.Download,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                      if (isPackagesError) "Retry Packages" else "Install Packages",
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              } else {
                OutlinedButton(
                  onClick = {},
                  enabled = false,
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier =
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_packages_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Packages installed", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
              }

              if (isPackagesRunning) {
                OutlinedButton(
                  onClick = if (setupProgress.isPaused) onResumeSetup else onPauseSetup,
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier =
                    Modifier.heightIn(min = 48.dp).testTag("pause_resume_packages_setup_button"),
                ) {
                  Icon(
                    imageVector =
                      if (setupProgress.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (setupProgress.isPaused) "Resume" else "Pause")
                }
              }

              if (environment.isRootfsReady &&
                environment.areDevPackagesReady &&
                !setupProgress.isRunning &&
                !packageUpdateState.isChecking &&
                !packageUpdateState.isUpdating
              ) {
                OutlinedButton(
                  onClick = {
                    requestNotificationPermissionIfNeeded()
                    onStartPackageInstall(true)
                  },
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("reinstall_packages_button"),
                ) {
                  Text("Reinstall")
                }
              }
            }

            HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

            Text(
              text = "Ubuntu package updates",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                when {
                  !environment.isRootfsReady -> "Install Ubuntu first to check for package updates."
                  packageUpdateState.isChecking -> "Checking for Ubuntu package updates..."
                  packageUpdateState.isUpdating -> "Installing package updates..."
                  packageUpdateState.checkedAtMs == null ->
                    "Check for newer package versions before downloading updates."
                  packageUpdateState.packages.isEmpty() -> "Ubuntu is up to date."
                  else ->
                    "${packageUpdateState.packages.size} package update${if (packageUpdateState.packages.size == 1) "" else "s"} available."
                },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.testTag("ubuntu_update_status"),
            )
            if (packageUpdateState.packages.isNotEmpty()) {
              Text(
                text =
                  packageUpdateState.packages.take(8).joinToString(", ") +
                    if (packageUpdateState.packages.size > 8) {
                      " +${packageUpdateState.packages.size - 8} more"
                    } else {
                      ""
                    },
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                modifier = Modifier.testTag("ubuntu_update_package_list"),
              )
              Text(
                text =
                  packageUpdateState.downloadBytes?.let { bytes ->
                    val sizeMb = bytes.toDouble() / (1024.0 * 1024.0)
                    val archiveLabel =
                      packageUpdateState.archiveCount?.let { " across $it archives" }.orEmpty()
                    "Estimated download: ${"%.1f".format(sizeMb)} MB$archiveLabel."
                  } ?: "Download size unavailable.",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                modifier = Modifier.testTag("ubuntu_update_download_estimate"),
              )
            }
            if (!packageUpdateState.errorMessage.isNullOrBlank()) {
              Text(
                text = packageUpdateState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.dangerAccent,
                modifier = Modifier.testTag("ubuntu_update_error"),
              )
            }
            val updateOperationBusy =
              setupProgress.isRunning ||
                packageUpdateState.isChecking ||
                packageUpdateState.isUpdating
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onCheckPackageUpdates,
                enabled = environment.isRootfsReady && !updateOperationBusy,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("check_ubuntu_updates_button"),
              ) {
                if (packageUpdateState.isChecking) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(6.dp))
                } else {
                  Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Check for updates", maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
              Button(
                onClick = {
                  requestNotificationPermissionIfNeeded()
                  onUpdatePackages()
                },
                enabled =
                  environment.isRootfsReady &&
                    packageUpdateState.packages.isNotEmpty() &&
                    !updateOperationBusy,
                shape = MaterialTheme.shapes.small,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("install_ubuntu_updates_button"),
              ) {
                if (packageUpdateState.isUpdating) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                } else {
                  Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Install updates", maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }
      }
    }

    // 3. Physical Device Diagnostic Verification Card
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("proot_diagnostic_card"),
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
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "DEVICE DIAGNOSTIC CHECK",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            diagnosticReport.exitCode?.let { code ->
              Text(
                text = "EXIT $code (${diagnosticReport.durationMs ?: 0L}ms)",
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (code == 0) ShellTheme.colors.diffAddedText
                  else ShellTheme.colors.dangerAccent,
              )
            }
          }

          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "$ ${diagnosticReport.command}",
              style = ShellCodeTextStyles.codeSnippet,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(10.dp),
            )
          }

          OutlinedButton(
            onClick = onRunDiagnostic,
            enabled = !diagnosticReport.isRunning,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            modifier =
              Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_runtime_diagnostic_button"),
          ) {
            if (diagnosticReport.isRunning) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text("Running PRoot Diagnostic...")
            } else {
              Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.action_run_diagnostic))
            }
          }

          if (diagnosticReport.stdout.isNotBlank() || diagnosticReport.stderr.isNotBlank()) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth().testTag("diagnostic_output_box"),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                if (diagnosticReport.stdout.isNotBlank()) {
                  Text(
                    text = diagnosticReport.stdout,
                    style = ShellCodeTextStyles.terminalLine,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
                if (diagnosticReport.stderr.isNotBlank()) {
                  Text(
                    text = diagnosticReport.stderr,
                    style = ShellCodeTextStyles.terminalLine,
                    color = ShellTheme.colors.dangerAccent,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PackageStatusChip(
  label: String,
  installed: Boolean,
) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border =
      BorderStroke(
        1.dp,
        if (installed) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = if (installed) Icons.Outlined.CheckCircle else Icons.Outlined.Download,
        contentDescription = null,
        tint = if (installed) ShellTheme.colors.diffAddedText else ShellTheme.colors.secondaryText,
        modifier = Modifier.size(12.dp),
      )
      Text(
        text = label,
        style = ShellCodeTextStyles.codeSnippet,
        color = if (installed) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.secondaryText,
      )
    }
  }
}

@Composable
fun DiagnosticKeyValueRow(
  label: String,
  value: String,
  isHealthy: Boolean,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = ShellTheme.colors.secondaryText,
    )
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = if (isHealthy) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
        contentDescription = null,
        tint = if (isHealthy) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = value,
        style = ShellCodeTextStyles.toolBadge,
        color = if (isHealthy) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
      )
    }
  }
}
