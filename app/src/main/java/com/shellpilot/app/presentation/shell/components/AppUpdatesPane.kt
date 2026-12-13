package com.shellpilot.app.presentation.shell.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.shellpilot.app.data.update.AppUpdateClient
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.io.File

@Composable
fun AppUpdatesPane(
  state: AppUpdateState,
  onCheckForUpdates: () -> Unit,
  onDownloadUpdate: () -> Unit,
) {
  val context = LocalContext.current

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_updates_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.fillMaxWidth().testTag("app_updates_card"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "DEVDECK BETA UPDATES",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              "Installed version: ${state.currentVersionName} " +
                "(build ${state.currentVersionCode})",
            style = MaterialTheme.typography.bodyMedium,
            color = ShellTheme.colors.secondaryText,
          )

          state.latestRelease?.let { release ->
            Text(
              text =
                if (state.isUpdateAvailable) {
                  "DevDeck Beta ${release.versionName} (build ${release.buildNumber}) is available."
                } else {
                  "You are using the latest version: DevDeck Beta ${release.versionName}."
                },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (release.releaseNotes.isNotBlank()) {
              Text(
                text = "What changed",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = release.releaseNotes,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
                maxLines = 16,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("app_update_release_notes"),
              )
            }
          }

          state.message?.let { message ->
            Text(
              text = message,
              style = MaterialTheme.typography.bodySmall,
              color =
                if (state.isUpdateAvailable) MaterialTheme.colorScheme.primary
                else ShellTheme.colors.secondaryText,
              modifier = Modifier.testTag("app_update_status"),
            )
          }

          if (state.isDownloading) {
            LinearProgressIndicator(
              progress = { state.downloadProgress.coerceIn(0f, 1f) },
              modifier = Modifier.fillMaxWidth().testTag("app_update_download_progress"),
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = onCheckForUpdates,
              enabled = !state.isChecking && !state.isDownloading,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("check_app_updates"),
            ) {
              Text(if (state.isChecking) "Checking…" else "Check for updates")
            }
            if (state.downloadedApkPath != null) {
              Button(
                onClick = { launchApkInstaller(context, state.downloadedApkPath) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("install_app_update"),
              ) {
                Text("Install update")
              }
            } else if (state.isUpdateAvailable) {
              Button(
                onClick = onDownloadUpdate,
                enabled = !state.isDownloading && !state.isChecking,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("download_app_update"),
              ) {
                Text(if (state.isDownloading) "Downloading…" else "Download DevDeck Beta")
              }
            }
          }

          Text(
            text =
              "The APK is checked against its checksum, app ID, build number, and signing key " +
                "before Android is asked to install it. Android will ask you to confirm installation.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}

private fun launchApkInstaller(context: Context, apkPath: String) {
  try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
      !context.packageManager.canRequestPackageInstalls()
    ) {
      context.startActivity(
        Intent(
          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
      Toast.makeText(
        context,
        "Allow installs from DevDeck, return here, and tap Install update again.",
        Toast.LENGTH_LONG,
      ).show()
      return
    }

    val apk = File(apkPath)
    check(apk.isFile) { "Downloaded update APK is no longer available. Download it again." }
    val apkUri =
      FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apk,
      )
    context.startActivity(
      Intent(Intent.ACTION_VIEW)
        .setDataAndType(apkUri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  } catch (error: Exception) {
    Toast.makeText(
      context,
      error.message ?: "Could not open the Android package installer.",
      Toast.LENGTH_LONG,
    ).show()
  }
}
