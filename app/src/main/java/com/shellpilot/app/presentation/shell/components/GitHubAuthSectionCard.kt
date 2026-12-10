package com.shellpilot.app.presentation.shell.components

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun GitHubAuthSectionCard(
  authState: GitHubAuthState,
  gitSyncState: GitWorkspaceSyncState,
  commitMessage: String,
  onCommitMessageChange: (String) -> Unit,
  onSignInGitHub: () -> Unit,
  onCancelSignIn: () -> Unit,
  onSignOutGitHub: () -> Unit,
  onOpenRepoPicker: () -> Unit,
  onRequestGitPush: () -> Unit,
  onOpenBranchPrSheet: () -> Unit,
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
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "GITHUB OAUTH & REPO SYNC",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "DIRECT GITHUB",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
      }

      when (authState) {
        is GitHubAuthState.AwaitingDeviceAuthorization -> {
          Text(
            text = "Enter this one-time code on GitHub to authorize ShellPilot:",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
          ) {
            Text(
              text = authState.userCode,
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth().padding(14.dp).testTag("github_device_user_code"),
            )
          }
          Text(
            text = "The code expires in about ${((authState.expiresInSeconds + 59) / 60)} minutes. GitHub OAuth grants the requested repo scope to repositories available to your account.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          val context = LocalContext.current
          Button(
            onClick = {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(authState.verificationUri))
              )
            },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Open GitHub to authorize")
          }
          OutlinedButton(
            onClick = onCancelSignIn,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Cancel sign-in")
          }
        }

        is GitHubAuthState.Connected -> {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              if (!authState.profile.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                  model = authState.profile.avatarUrl,
                  contentDescription = "GitHub avatar for ${authState.profile.username}",
                  contentScale = ContentScale.Crop,
                  modifier =
                    Modifier.size(38.dp)
                      .clip(CircleShape)
                      .border(1.dp, ShellTheme.colors.border, CircleShape),
                )
              } else {
                Surface(
                  shape = CircleShape,
                  color = ShellTheme.colors.surfaceSubtle,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier = Modifier.size(38.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    modifier = Modifier.padding(8.dp),
                  )
                }
              }
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "@${authState.profile.username}",
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Scopes: ${authState.profile.scopes.joinToString(", ")}",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }

            OutlinedButton(
              onClick = onSignOutGitHub,
              shape = MaterialTheme.shapes.extraSmall,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              colors =
                ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
              modifier = Modifier.heightIn(min = 48.dp).testTag("github_signout_button"),
            ) {
              Text(stringResource(R.string.action_sign_out_github), style = MaterialTheme.typography.labelSmall)
            }
          }

          if (gitSyncState.boundRepoFullName != null) {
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text =
                    "${gitSyncState.boundRepoFullName}@${gitSyncState.branch} · ${gitSyncState.modifiedFiles.size}M / ${gitSyncState.addedFiles.size}A",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                  value = commitMessage,
                  onValueChange = onCommitMessageChange,
                  label = { Text("Commit message (HITL gated push)") },
                  singleLine = true,
                  textStyle = MaterialTheme.typography.bodySmall,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                    ),
                  modifier = Modifier.fillMaxWidth().testTag("git_commit_message_input"),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onOpenRepoPicker,
              shape = MaterialTheme.shapes.small,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_repo_picker_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Pull")
            }

            if (gitSyncState.boundRepoFullName != null) {
              OutlinedButton(
                onClick = onOpenBranchPrSheet,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("open_branches_pr_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.CallSplit,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Branches & PRs")
              }

              Button(
                onClick = onRequestGitPush,
                shape = MaterialTheme.shapes.small,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("git_push_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.CloudUpload,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Push")
              }
            }
          }
        }

        else -> {
          val notice =
            when (authState) {
              is GitHubAuthState.Unavailable -> authState.reason
              is GitHubAuthState.Error -> authState.message
              GitHubAuthState.Authenticating -> "Starting direct GitHub device sign-in..."
              GitHubAuthState.SignedOut ->
                "Sign in directly with GitHub. You will approve ShellPilot using a one-time device code."
              is GitHubAuthState.AwaitingDeviceAuthorization -> ""
              is GitHubAuthState.Connected -> ""
            }
          Text(
            text = notice,
            style = MaterialTheme.typography.bodySmall,
            color =
              if (authState is GitHubAuthState.Error) ShellTheme.colors.dangerAccent
              else ShellTheme.colors.secondaryText,
          )
          Button(
            onClick = onSignInGitHub,
            enabled =
              authState !is GitHubAuthState.Authenticating &&
                authState !is GitHubAuthState.Unavailable,
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("github_signin_button"),
          ) {
            Text(stringResource(R.string.action_continue_github))
          }
        }
      }
    }
  }
}

internal tailrec fun Context.findFragmentActivity(): FragmentActivity? =
  when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
  }
