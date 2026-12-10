package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.presentation.shell.FloatingNotification
import com.shellpilot.app.presentation.shell.NotificationTone
import kotlinx.coroutines.delay

const val FLOATING_NOTIFICATION_DURATION_MS = 5_000L

@Composable
fun FloatingNotificationHost(
  notification: FloatingNotification?,
  onDismiss: (Long) -> Unit,
  modifier: Modifier = Modifier,
) {
  LaunchedEffect(notification?.id) {
    val active = notification ?: return@LaunchedEffect
    delay(FLOATING_NOTIFICATION_DURATION_MS)
    onDismiss(active.id)
  }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    AnimatedVisibility(
      visible = notification != null,
      enter = slideInVertically(initialOffsetY = { -it / 2 }) + fadeIn(tween(200)),
      exit = slideOutVertically(targetOffsetY = { -it / 2 }) + fadeOut(tween(180)),
    ) {
      val current = notification ?: return@AnimatedVisibility
      val progress = remember(current.id) { Animatable(1f) }
      LaunchedEffect(current.id) {
        progress.snapTo(1f)
        progress.animateTo(
          targetValue = 0f,
          animationSpec =
            tween(
              durationMillis = FLOATING_NOTIFICATION_DURATION_MS.toInt(),
              easing = LinearEasing,
            ),
        )
      }

      val accentColor: Color =
        when (current.tone) {
          NotificationTone.SUCCESS -> MaterialTheme.colorScheme.primary
          NotificationTone.ERROR -> MaterialTheme.colorScheme.error
          NotificationTone.INFO -> MaterialTheme.colorScheme.secondary
        }
      val icon: ImageVector =
        when (current.tone) {
          NotificationTone.SUCCESS -> Icons.Outlined.CheckCircle
          NotificationTone.ERROR -> Icons.Outlined.ErrorOutline
          NotificationTone.INFO -> Icons.Outlined.AutoAwesome
        }
      val containerColor: Color = MaterialTheme.colorScheme.surface

      Surface(
        onClick = { onDismiss(current.id) },
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        shadowElevation = 8.dp,
        tonalElevation = 2.dp,
        modifier =
          Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .testTag("floating_notification_banner"),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = accentColor.copy(alpha = 0.14f),
              modifier = Modifier.size(34.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = icon,
                  contentDescription = null,
                  tint = accentColor,
                  modifier = Modifier.size(18.dp),
                )
              }
            }

            Text(
              text = current.message,
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 3,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )

            IconButton(
              onClick = { onDismiss(current.id) },
              modifier =
                Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("floating_notification_dismiss"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss notification",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
              )
            }
          }

          LinearProgressIndicator(
            progress = { progress.value },
            color = accentColor,
            trackColor = accentColor.copy(alpha = 0.12f),
            modifier = Modifier.fillMaxWidth().height(2.5.dp),
          )
        }
      }
    }
  }
}
