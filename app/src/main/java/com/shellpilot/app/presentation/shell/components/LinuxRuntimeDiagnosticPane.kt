package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun LinuxRuntimeDiagnosticPane(
  environment: ProotEnvironmentSnapshot,
  setupProgress: ProotSetupProgress,
  diagnosticReport: ProotDiagnosticReport,
  onRefreshEnvironment: () -> Unit,
  onStartProvisioning: (forceReinstall: Boolean) -> Unit,
  onRunDiagnostic: () -> Unit,
  modifier: Modifier = Modifier,
) {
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
            label = "AI Coding CLIs",
            value = if (environment.isCliProvisioned) "INSTALLED" else "PENDING",
            isHealthy = environment.isCliProvisioned,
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

    // 2. Ubuntu Rootfs & AI CLI Provisioner Card
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("cli_provisioner_card"),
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
              text = "UBUNTU ROOTFS & AI CLI PROVISIONER",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "${(setupProgress.progressFraction * 100).toInt()}%",
              style = ShellCodeTextStyles.toolBadge,
              color =
                when (setupProgress.stage) {
                  ProotProvisionStage.READY -> ShellTheme.colors.diffAddedText
                  ProotProvisionStage.ERROR -> ShellTheme.colors.dangerAccent
                  else -> ShellTheme.colors.secondaryText
                },
            )
          }

          Text(
            text = setupProgress.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )

          LinearProgressIndicator(
            progress = { setupProgress.progressFraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().testTag("proot_setup_progress_bar"),
            color =
              if (setupProgress.stage == ProotProvisionStage.ERROR) ShellTheme.colors.dangerAccent
              else MaterialTheme.colorScheme.primary,
            trackColor = ShellTheme.colors.surfaceSubtle,
          )

          Text(
            text =
              "Installs: curl, git, ca-certificates, build-essential, python3, python3-pip, nodejs, npm, @anthropic-ai/claude-code, @openai/codex -> /root/projects",
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.secondaryText,
          )

          if (!setupProgress.errorMessage.isNullOrBlank()) {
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
            Button(
              onClick = { onStartProvisioning(false) },
              enabled = !setupProgress.isRunning,
              shape = MaterialTheme.shapes.small,
              elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.primary,
                  contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
              modifier =
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_ubuntu_clis_button"),
            ) {
              if (setupProgress.isRunning) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(setupProgress.stage.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
              } else {
                Icon(
                  imageVector = Icons.Outlined.Download,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  if (environment.isCliProvisioned) stringResource(R.string.action_reinstall_ubuntu_clis)
                  else stringResource(R.string.action_install_ubuntu_clis)
                )
              }
            }

            if (environment.isRootfsReady && !setupProgress.isRunning) {
              OutlinedButton(
                onClick = { onStartProvisioning(true) },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.heightIn(min = 48.dp).testTag("force_reinstall_proot_button"),
              ) {
                Text("Clean Reinstall")
              }
            }
          }

          if (setupProgress.logLines.isNotEmpty()) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
            ) {
              LazyColumn(
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                items(setupProgress.logLines.takeLast(40)) { line ->
                  Text(
                    text = line,
                    style = ShellCodeTextStyles.terminalLine,
                    color =
                      if (line.contains("[error]") || line.contains(":err]")) {
                        ShellTheme.colors.dangerAccent
                      } else {
                        MaterialTheme.colorScheme.onSurface
                      },
                  )
                }
              }
            }
          }
        }
      }
    }

    // 3. SDK 36 Physical Device Diagnostic Verification Card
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
private fun DiagnosticKeyValueRow(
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
