package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderFreeCategory
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun SavedApiKeyCard(
  entry: ProviderApiKeyEntry,
  revealedSecret: String?,
  isTesting: Boolean,
  isKeyActionLocked: Boolean,
  onToggleReveal: () -> Unit,
  onCopy: () -> Unit,
  onTest: () -> Unit,
  onRevoke: () -> Unit,
) {
  val isRevealed = !revealedSecret.isNullOrBlank() && !isKeyActionLocked
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        when (entry.lastTestSuccess) {
          true -> ShellTheme.colors.diffAddedText
          false -> ShellTheme.colors.dangerAccent
          null -> ShellTheme.colors.border
        },
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("provider_key_row_${entry.alias}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text(
            text = entry.label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (entry.isPrimary) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text = "PRIMARY",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
        }

        if (entry.lastTestSuccess != null) {
          Text(
            text = if (entry.lastTestSuccess) "HEALTHY" else "FAILED",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (entry.lastTestSuccess) ShellTheme.colors.diffAddedText
              else ShellTheme.colors.dangerAccent,
          )
        }
      }

      Text(
        text =
          if (isRevealed) revealedSecret
          else entry.maskedPreview ?: "LOCKED",
        style = ShellCodeTextStyles.codeSnippet,
        color =
          if (isRevealed) MaterialTheme.colorScheme.onSurface
          else ShellTheme.colors.secondaryText,
        maxLines = if (isRevealed) 3 else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("provider_key_secret_text_${entry.alias}"),
      )

      if (!entry.lastTestMessage.isNullOrBlank()) {
        Text(
          text = entry.lastTestMessage,
          style = MaterialTheme.typography.labelSmall,
          color =
            if (entry.lastTestSuccess == false) ShellTheme.colors.dangerAccent
            else ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = onToggleReveal,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_reveal_key_${entry.alias}"),
        ) {
          Icon(
            imageVector =
              if (isRevealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (isRevealed) "Hide saved API key" else "Reveal saved API key",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        IconButton(
          onClick = onCopy,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_copy_key_${entry.alias}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = "Copy saved API key",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        OutlinedButton(
          onClick = onTest,
          enabled = !isTesting,
          shape = MaterialTheme.shapes.extraSmall,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          modifier =
            Modifier.heightIn(min = 44.dp).testTag("provider_test_saved_key_${entry.alias}"),
        ) {
          if (isTesting) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
          } else {
            Text("Test", style = MaterialTheme.typography.labelSmall)
          }
        }

        Spacer(modifier = Modifier.width(6.dp))

        IconButton(
          onClick = onRevoke,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_revoke_key_${entry.alias}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = "Revoke API key",
            tint = ShellTheme.colors.dangerAccent,
          )
        }
      }
    }
  }
}

@Composable
internal fun BiometricGateBanner(onClick: () -> Unit) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .testTag("provider_biometric_gate_banner")
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.Fingerprint,
        contentDescription = null,
        tint = ShellTheme.colors.dangerAccent,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = "Vault locked · Authenticate to view, add, edit, or revoke API keys",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
internal fun ProviderCategoryBadge(
  category: ProviderFreeCategory,
  modifier: Modifier = Modifier,
) {
  val accentColor =
    when (category) {
      ProviderFreeCategory.PERMANENT_FREE -> ShellTheme.colors.diffAddedText
      ProviderFreeCategory.RENEWABLE_CREDITS -> MaterialTheme.colorScheme.primary
      ProviderFreeCategory.ONE_TIME_TRIAL -> MaterialTheme.colorScheme.tertiary
      ProviderFreeCategory.PAID_BYOK -> ShellTheme.colors.secondaryText
      ProviderFreeCategory.CUSTOM -> ShellTheme.colors.secondaryText
    }
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier,
  ) {
    Text(
      text = category.badgeLabel,
      style = ShellCodeTextStyles.toolBadge,
      color = accentColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
  }
}

@Composable
internal fun ProviderHowToGetKeyCard(
  provider: SavedProviderConfig,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth().testTag("provider_how_to_get_key_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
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
            imageVector = Icons.Outlined.Key,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = "HOW TO GET YOUR API KEY",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (!provider.requiresCreditCard && provider.freeCategory != ProviderFreeCategory.PAID_BYOK) {
            Icon(
              imageVector = Icons.Outlined.CheckCircle,
              contentDescription = "No credit card required",
              tint = ShellTheme.colors.diffAddedText,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = "NO CARD",
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.diffAddedText,
            )
          }
        }
      }

      if (provider.freeTierSummary.isNotBlank()) {
        Text(
          text = provider.freeTierSummary,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }

      if (provider.howToGetApiSteps.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          provider.howToGetApiSteps.forEachIndexed { index, step ->
            Text(
              text = "${index + 1}. $step",
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
          }
        }
      }

      val note = provider.endpointNote
      if (!note.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("provider_endpoint_note_banner"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Info,
              contentDescription = "Endpoint configuration note",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text = note,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}
