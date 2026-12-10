package com.shellpilot.app.presentation.shell.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shellpilot.app.domain.model.JarvisMessage
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import kotlin.math.roundToInt

@Composable
fun JarvisFloatingHud(
  jarvisState: JarvisState,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  backgroundListeningEnabled: Boolean = false,
  hasAlertBadge: Boolean = false,
  enableInternalClick: Boolean = true,
) {
  val isActive = jarvisState != JarvisState.IDLE
  val infiniteTransition = rememberInfiniteTransition(label = "jarvis_hud_pulse")
  val pulseScale by infiniteTransition.animateFloat(
    initialValue = 1.0f,
    targetValue = if (isActive || hasAlertBadge) 1.08f else 1.0f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 700),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "jarvis_hud_scale",
  )

  val activityText =
    when (jarvisState) {
      JarvisState.IDLE -> if (backgroundListeningEnabled) "JARVIS · Always-On" else "JARVIS"
      JarvisState.LISTENING -> "Listening..."
      JarvisState.THINKING -> "Reasoning..."
      JarvisState.SPEAKING -> "Speaking..."
      JarvisState.EXECUTING -> "Executing plan..."
    }

  val borderColor =
    when {
      hasAlertBadge -> ShellTheme.colors.dangerAccent
      isActive -> MaterialTheme.colorScheme.primary
      else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    }

  Box(
    modifier = modifier.minimumInteractiveComponentSize(),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
      border = BorderStroke(1.5.dp, borderColor),
      shadowElevation = 8.dp,
      modifier =
        Modifier
          .size(50.dp)
          .scale(pulseScale)
          .clip(CircleShape)
          .then(if (enableInternalClick) Modifier.clickable(onClick = onClick) else Modifier)
          .semantics {
            contentDescription = activityText
            stateDescription = activityText
            role = Role.Button
          }
          .testTag("jarvis_floating_hud"),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .padding(4.dp)
            .clip(CircleShape)
            .background(
              Brush.linearGradient(
                if (isActive) {
                  listOf(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.secondary,
                  )
                } else {
                  listOf(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.tertiary,
                  )
                }
              )
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier.size(22.dp),
        )
      }
    }

    if (hasAlertBadge || isActive) {
      Box(
        modifier =
          Modifier
            .align(Alignment.TopEnd)
            .padding(2.dp)
            .size(12.dp)
            .clip(CircleShape)
            .background(
              if (hasAlertBadge) ShellTheme.colors.dangerAccent
              else MaterialTheme.colorScheme.tertiary
            )
            .testTag("jarvis_hud_status_dot"),
      )
    }
  }
}

@Composable
fun DraggableJarvisFloatingHud(
  jarvisState: JarvisState,
  xFraction: Float,
  yFraction: Float,
  containerWidthPx: Float,
  containerHeightPx: Float,
  onPositionCommitted: (xFraction: Float, yFraction: Float) -> Unit,
  onClick: () -> Unit,
  backgroundListeningEnabled: Boolean = false,
  hasAlertBadge: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val hudSizeDp = 50.dp
  val hudSizePx = with(density) { hudSizeDp.toPx() }
  val marginPx = with(density) { 12.dp.toPx() }
  val topInsetPx = WindowInsets.statusBars.getTop(density).toFloat()
  val bottomInsetPx = WindowInsets.navigationBars.getBottom(density).toFloat()

  val minX = marginPx
  val maxX = (containerWidthPx - hudSizePx - marginPx).coerceAtLeast(minX)
  val minY = topInsetPx + marginPx
  val maxY = (containerHeightPx - bottomInsetPx - hudSizePx - marginPx).coerceAtLeast(minY)

  var isDragging by remember { mutableStateOf(false) }
  var offsetX by remember { mutableFloatStateOf(minX + (maxX - minX) * xFraction.coerceIn(0f, 1f)) }
  var offsetY by remember { mutableFloatStateOf(minY + (maxY - minY) * yFraction.coerceIn(0f, 1f)) }

  LaunchedEffect(xFraction, yFraction, minX, maxX, minY, maxY) {
    if (!isDragging) {
      offsetX = (minX + (maxX - minX) * xFraction.coerceIn(0f, 1f)).coerceIn(minX, maxX)
      offsetY = (minY + (maxY - minY) * yFraction.coerceIn(0f, 1f)).coerceIn(minY, maxY)
    }
  }

  JarvisFloatingHud(
    jarvisState = jarvisState,
    onClick = onClick,
    backgroundListeningEnabled = backgroundListeningEnabled,
    hasAlertBadge = hasAlertBadge,
    enableInternalClick = false,
    modifier =
      modifier
        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
        .semantics {
          onClick {
            onClick()
            true
          }
        }
        .pointerInput(minX, maxX, minY, maxY) {
          val dragThresholdPx = 6f
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var dragged = false
            var accumDistance = 0f
            while (true) {
              val event = awaitPointerEvent()
              val change = event.changes.firstOrNull() ?: break
              if (!change.pressed) {
                change.consume()
                break
              }
              val delta = change.positionChange()
              accumDistance += delta.getDistance()
              if (!dragged && accumDistance > dragThresholdPx) {
                dragged = true
                isDragging = true
              }
              if (dragged) {
                change.consume()
                offsetX = (offsetX + delta.x).coerceIn(minX, maxX)
                offsetY = (offsetY + delta.y).coerceIn(minY, maxY)
              }
            }
            if (dragged) {
              isDragging = false
              val xFrac = if (maxX > minX) (offsetX - minX) / (maxX - minX) else 0.94f
              val yFrac = if (maxY > minY) (offsetY - minY) / (maxY - minY) else 0.16f
              onPositionCommitted(xFrac.coerceIn(0f, 1f), yFrac.coerceIn(0f, 1f))
            } else {
              onClick()
            }
          }
        },
  )
}

@Composable
fun JarvisChatOverlay(
  isOpen: Boolean,
  jarvisState: JarvisState,
  messages: List<JarvisMessage>,
  voiceOutputEnabled: Boolean,
  liveTranscript: String,
  voiceError: String?,
  onClose: () -> Unit,
  onSendQuery: (String) -> Unit,
  onToggleVoiceInput: () -> Unit,
  onToggleVoiceOutput: (Boolean) -> Unit,
  onReplayAudio: (String) -> Unit,
  onResolveApproval: (messageId: String, approve: Boolean) -> Unit,
  onPermissionDenied: () -> Unit,
  modifier: Modifier = Modifier,
  activeModelLabel: String = "Auto",
  backgroundListeningEnabled: Boolean = false,
) {
  var inputText by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val context = LocalContext.current

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        onToggleVoiceInput()
      } else {
        onPermissionDenied()
      }
    }

  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.size - 1)
    }
  }

  AnimatedVisibility(
    visible = isOpen,
    enter = fadeIn(),
    exit = fadeOut(),
    modifier = modifier.fillMaxSize().testTag("jarvis_chat_overlay"),
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f))
          .clickable(onClick = onClose)
          .navigationBarsPadding()
          .imePadding(),
      contentAlignment = Alignment.Center,
    ) {
      Card(
        modifier =
          Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = 560.dp)
            .fillMaxHeight(0.82f)
            .clickable(enabled = false) {},
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Column(
          modifier = Modifier.fillMaxSize().padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          // Header
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Box(
                modifier =
                  Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                      Brush.linearGradient(
                        listOf(
                          MaterialTheme.colorScheme.primary,
                          MaterialTheme.colorScheme.tertiary,
                        )
                      )
                    ),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Outlined.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimary,
                  modifier = Modifier.size(18.dp),
                )
              }
              Column {
                Text(
                  text = "JARVIS Assistant",
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text =
                    when (jarvisState) {
                      JarvisState.IDLE ->
                        if (backgroundListeningEnabled) "Always-On · Model: $activeModelLabel"
                        else "Standby · Model: $activeModelLabel"
                      JarvisState.LISTENING -> "Listening for voice command..."
                      JarvisState.THINKING -> "Reasoning via $activeModelLabel..."
                      JarvisState.SPEAKING -> "Speaking response..."
                      JarvisState.EXECUTING -> "Executing approved plan..."
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.testTag("jarvis_overlay_status"),
                )
              }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = { onToggleVoiceOutput(!voiceOutputEnabled) },
                modifier = Modifier.testTag("jarvis_voice_output_toggle"),
              ) {
                Icon(
                  imageVector =
                    if (voiceOutputEnabled) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
                  contentDescription =
                    if (voiceOutputEnabled) "Mute voice responses" else "Enable voice responses",
                  tint =
                    if (voiceOutputEnabled) MaterialTheme.colorScheme.primary
                    else ShellTheme.colors.secondaryText,
                )
              }
              IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("close_jarvis_overlay"),
              ) {
                Icon(imageVector = Icons.Outlined.Close, contentDescription = "Close JARVIS overlay")
              }
            }
          }

          if (liveTranscript.isNotBlank() || jarvisState == JarvisState.LISTENING) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth().testTag("jarvis_live_transcript"),
            ) {
              Text(
                text =
                  if (liveTranscript.isNotBlank()) "\"$liveTranscript\""
                  else "Listening... speak your command or say your wake word",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }

          if (!voiceError.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = ShellTheme.colors.dangerAccent.copy(alpha = 0.12f),
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent.copy(alpha = 0.4f)),
              modifier = Modifier.fillMaxWidth().testTag("jarvis_voice_error"),
            ) {
              Text(
                text = voiceError,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.dangerAccent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              )
            }
          }

          // Messages list (Gemini-style alternating bubbles)
          LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("jarvis_messages_list"),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            items(messages, key = { it.id }) { msg ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
              ) {
                Surface(
                  shape =
                    RoundedCornerShape(
                      topStart = 18.dp,
                      topEnd = 18.dp,
                      bottomStart = if (msg.isUser) 18.dp else 4.dp,
                      bottomEnd = if (msg.isUser) 4.dp else 18.dp,
                    ),
                  color =
                    if (msg.isUser) MaterialTheme.colorScheme.primaryContainer
                    else ShellTheme.colors.surfaceSubtle,
                  border =
                    BorderStroke(
                      1.dp,
                      if (msg.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                      else ShellTheme.colors.border,
                    ),
                  modifier = Modifier.widthIn(max = 320.dp),
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = msg.text,
                      style = MaterialTheme.typography.bodyMedium,
                      color =
                        if (msg.isUser) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    if (!msg.isUser) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        if (!msg.activityLabel.isNullOrBlank()) {
                          Text(
                            text = msg.activityLabel,
                            style = ShellCodeTextStyles.codeSnippet,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                          )
                        } else {
                          Spacer(modifier = Modifier.weight(1f))
                        }
                        IconButton(
                          onClick = { onReplayAudio(msg.id) },
                          modifier = Modifier.testTag("jarvis_replay_audio_${msg.id}"),
                        ) {
                          Icon(
                            imageVector = Icons.Outlined.VolumeUp,
                            contentDescription = "Play message audio",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                          )
                        }
                      }
                      if (msg.requiresApproval && !msg.approvalResolved) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                          Button(
                            onClick = { onResolveApproval(msg.id, true) },
                            modifier = Modifier.weight(1f).testTag("jarvis_approve_${msg.id}"),
                          ) {
                            Text("Approve & Run")
                          }
                          OutlinedButton(
                            onClick = { onResolveApproval(msg.id, false) },
                            modifier = Modifier.weight(1f).testTag("jarvis_decline_${msg.id}"),
                          ) {
                            Text("Decline")
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          // Input bar with Voice toggle + text field + send
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(
              onClick = {
                if (jarvisState == JarvisState.LISTENING) {
                  onToggleVoiceInput()
                } else {
                  val hasPermission =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                      PackageManager.PERMISSION_GRANTED
                  if (hasPermission) {
                    onToggleVoiceInput()
                  } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                  }
                }
              },
              modifier = Modifier.testTag("jarvis_mic_btn"),
            ) {
              Icon(
                imageVector =
                  if (jarvisState == JarvisState.LISTENING) Icons.Outlined.MicOff
                  else Icons.Outlined.Mic,
                contentDescription =
                  if (jarvisState == JarvisState.LISTENING) "Stop voice input"
                  else "Start voice input",
                tint =
                  if (jarvisState == JarvisState.LISTENING) ShellTheme.colors.dangerAccent
                  else MaterialTheme.colorScheme.primary,
              )
            }
            OutlinedTextField(
              value = inputText,
              onValueChange = { inputText = it },
              placeholder = { Text("Ask JARVIS to plan, configure, or run...") },
              modifier = Modifier.weight(1f).testTag("jarvis_input_field"),
              singleLine = true,
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = MaterialTheme.colorScheme.primary,
                  unfocusedBorderColor = ShellTheme.colors.border,
                ),
            )
            Spacer(modifier = Modifier.width(2.dp))
            IconButton(
              onClick = {
                if (inputText.isNotBlank()) {
                  onSendQuery(inputText)
                  inputText = ""
                }
              },
              modifier = Modifier.testTag("jarvis_send_btn"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.Send,
                contentDescription = "Send to JARVIS",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }
  }
}
