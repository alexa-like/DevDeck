package com.shellpilot.app.presentation.shell.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.PreviewLogEntry
import com.shellpilot.app.domain.model.PreviewLogLevel
import com.shellpilot.app.domain.model.PreviewOutputMode
import com.shellpilot.app.domain.model.PreviewViewportMode
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun LivePreviewModalDialog(
  previewState: LivePreviewState,
  onRefresh: () -> Unit,
  onNavigateRoute: (String) -> Unit,
  onSelectViewport: (PreviewViewportMode) -> Unit,
  onStopPreview: () -> Unit,
  onResumePreview: () -> Unit,
  onClearLogs: () -> Unit,
  onWebConsoleMessage: (Boolean, String) -> Unit,
  onAskAgentToFix: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties =
      DialogProperties(
        usePlatformDefaultWidth = false,
        dismissOnBackPress = true,
        dismissOnClickOutside = false,
      ),
  ) {
    Surface(
      color = MaterialTheme.colorScheme.background,
      contentColor = MaterialTheme.colorScheme.onBackground,
      modifier =
        Modifier.fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .testTag("live_preview_modal"),
    ) {
      LivePreviewPaneContent(
        previewState = previewState,
        onRefresh = onRefresh,
        onNavigateRoute = onNavigateRoute,
        onSelectViewport = onSelectViewport,
        onStopPreview = onStopPreview,
        onResumePreview = onResumePreview,
        onClearLogs = onClearLogs,
        onWebConsoleMessage = onWebConsoleMessage,
        onAskAgentToFix = onAskAgentToFix,
        onClose = onDismiss,
      )
    }
  }
}

@Composable
fun LivePreviewPaneContent(
  previewState: LivePreviewState,
  onRefresh: () -> Unit,
  onNavigateRoute: (String) -> Unit,
  onSelectViewport: (PreviewViewportMode) -> Unit,
  onStopPreview: () -> Unit,
  onResumePreview: () -> Unit,
  onClearLogs: () -> Unit,
  onWebConsoleMessage: (Boolean, String) -> Unit,
  onAskAgentToFix: (String) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var routeInput by remember(previewState.currentRoute, previewState.basePreviewUrl) {
    mutableStateOf(previewState.currentRoute.ifBlank { "/" })
  }
  var isConsoleExpanded by remember { mutableStateOf(false) }
  var showCliSnapshotWebView by remember(previewState.projectId) { mutableStateOf(false) }

  // Auto-open logs drawer on build/runtime error
  LaunchedEffect(previewState.status, previewState.errorCount) {
    if (previewState.status == LivePreviewStatus.ERROR) {
      isConsoleExpanded = true
    }
  }

  val openExternalBrowser = {
    val targetUrl = previewState.fullPreviewUrl
    if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
      runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
        context.startActivity(intent)
      }
    }
  }

  Column(modifier = modifier.fillMaxSize().testTag("live_preview_viewer")) {
    // 1. Top Header Bar
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
          ) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Text(
                text = previewState.detectedSpec?.runtimeKind?.badgeLabel ?: "PREVIEW",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }

            Column(modifier = Modifier.weight(1f, fill = false)) {
              Text(
                text = previewState.detectedSpec?.frameworkSummary ?: "Live Preview",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              val statusBadge =
                when (previewState.status) {
                  LivePreviewStatus.RUNNING ->
                    if (previewState.isRemoteForwarded) {
                      "● LIVE · ${previewState.sandboxProviderName} :${previewState.port}"
                    } else {
                      "● LIVE · :${previewState.port}"
                    }
                  LivePreviewStatus.PAUSED_IDLE -> "PAUSED · IDLE TIMEOUT"
                  LivePreviewStatus.INSTALLING -> "INSTALLING DEPS..."
                  LivePreviewStatus.STARTING -> "STARTING SERVER..."
                  LivePreviewStatus.DETECTING -> "DETECTING..."
                  LivePreviewStatus.ERROR -> "ERROR"
                  LivePreviewStatus.IDLE -> "IDLE"
                }
              Text(
                text = statusBadge,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  when (previewState.status) {
                    LivePreviewStatus.RUNNING -> ShellTheme.colors.diffAddedText
                    LivePreviewStatus.ERROR -> ShellTheme.colors.dangerAccent
                    else -> ShellTheme.colors.secondaryText
                  },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            // Viewport Switcher (Mobile vs Desktop)
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                  onClick = { onSelectViewport(PreviewViewportMode.MOBILE) },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("preview_viewport_mobile"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Smartphone,
                    contentDescription = stringResource(R.string.cd_viewport_mobile),
                    tint =
                      if (previewState.viewportMode == PreviewViewportMode.MOBILE) {
                        MaterialTheme.colorScheme.primary
                      } else {
                        ShellTheme.colors.secondaryText
                      },
                    modifier = Modifier.size(18.dp),
                  )
                }
                IconButton(
                  onClick = { onSelectViewport(PreviewViewportMode.DESKTOP) },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("preview_viewport_desktop"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Computer,
                    contentDescription = stringResource(R.string.cd_viewport_desktop),
                    tint =
                      if (previewState.viewportMode == PreviewViewportMode.DESKTOP) {
                        MaterialTheme.colorScheme.primary
                      } else {
                        ShellTheme.colors.secondaryText
                      },
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }

            IconButton(
              onClick = openExternalBrowser,
              enabled = previewState.fullPreviewUrl.isNotBlank(),
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .testTag("preview_external_browser_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = stringResource(R.string.cd_open_external_browser),
                tint =
                  if (previewState.fullPreviewUrl.isNotBlank()) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText,
              )
            }

            if (previewState.status == LivePreviewStatus.RUNNING ||
              previewState.status == LivePreviewStatus.STARTING ||
              previewState.status == LivePreviewStatus.INSTALLING
            ) {
              IconButton(
                onClick = onStopPreview,
                modifier =
                  Modifier.minimumInteractiveComponentSize().testTag("preview_stop_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Stop,
                  contentDescription = stringResource(R.string.action_stop_preview),
                  tint = ShellTheme.colors.dangerAccent,
                )
              }
            }

            IconButton(
              onClick = onClose,
              modifier =
                Modifier.minimumInteractiveComponentSize().testTag("preview_close_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cd_close_preview),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

        // 2. Browser Controls Bar (Refresh, Route/URL Bar, Go)
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          IconButton(
            onClick = onRefresh,
            enabled = previewState.status == LivePreviewStatus.RUNNING,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("preview_refresh_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = stringResource(R.string.cd_refresh_preview),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }

          OutlinedTextField(
            value = routeInput,
            onValueChange = { routeInput = it },
            singleLine = true,
            prefix = {
              val hostLabel =
                previewState.basePreviewUrl
                  .removePrefix("https://")
                  .removePrefix("http://")
                  .ifBlank { "sandbox" }
              Text(
                text = hostLabel,
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            },
            placeholder = {
              Text(
                text = "/route (e.g. /login, /dashboard)",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            },
            textStyle = ShellCodeTextStyles.codeSnippet,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onNavigateRoute(routeInput) }),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
                focusedContainerColor = ShellTheme.colors.surfaceSubtle,
                unfocusedContainerColor = ShellTheme.colors.surfaceSubtle,
              ),
            modifier = Modifier.weight(1f).testTag("preview_url_input"),
          )

          OutlinedButton(
            onClick = { onNavigateRoute(routeInput) },
            enabled = previewState.status == LivePreviewStatus.RUNNING,
            shape = MaterialTheme.shapes.extraSmall,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("preview_go_button"),
          ) {
            Text("Go", style = MaterialTheme.typography.labelMedium)
          }
        }

        // Detected Quick Route Pills
        val routes = previewState.detectedSpec?.detectedRoutes.orEmpty()
        if (routes.size > 1) {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            routes.forEach { route ->
              val isActive = route == previewState.currentRoute
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color =
                  if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                  else ShellTheme.colors.surfaceSubtle,
                border =
                  BorderStroke(
                    1.dp,
                    if (isActive) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                  ),
                modifier =
                  Modifier.testTag("preview_route_chip_${route.trim('/').ifEmpty { "root" }}")
                    .clickable {
                      routeInput = route
                      onNavigateRoute(route)
                    },
              ) {
                Text(
                  text = route,
                  style = ShellCodeTextStyles.toolBadge,
                  color =
                    if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
              }
            }
          }
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      }
    }

    // 3. Main Viewport Stage (Embedded WebView / CLI Stream / Paused / Loading / Error)
    Box(
      modifier =
        Modifier.weight(1f)
          .fillMaxWidth()
          .background(ShellTheme.colors.surfaceSubtle),
      contentAlignment = Alignment.Center,
    ) {
      when (previewState.status) {
        LivePreviewStatus.DETECTING,
        LivePreviewStatus.INSTALLING,
        LivePreviewStatus.STARTING -> {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(32.dp))
            Text(
              text = previewState.statusDetail.ifBlank { "Starting sandbox preview..." },
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            previewState.detectedSpec?.let { spec ->
              Text(
                text = spec.startCommand,
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }
        }

        LivePreviewStatus.PAUSED_IDLE -> {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.padding(24.dp).widthIn(max = 420.dp),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = "Preview Paused (Inactivity Cleanup)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Server paused automatically after inactivity to conserve sandbox credits and device memory.",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
              Button(
                onClick = onResumePreview,
                shape = MaterialTheme.shapes.extraSmall,
                modifier = Modifier.heightIn(min = 48.dp).testTag("preview_resume_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_resume_preview))
              }
            }
          }
        }

        LivePreviewStatus.ERROR -> {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            modifier = Modifier.padding(24.dp).widthIn(max = 460.dp),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "Preview Startup Failed",
                style = MaterialTheme.typography.titleSmall,
                color = ShellTheme.colors.dangerAccent,
              )
              Text(
                text = previewState.lastError ?: "Unknown preview error",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = onResumePreview,
                  shape = MaterialTheme.shapes.extraSmall,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("preview_retry_button"),
                ) {
                  Text("Retry")
                }
                OutlinedButton(
                  onClick = {
                    onAskAgentToFix(
                      previewState.lastError ?: "Build/preview error in workspace"
                    )
                  },
                  shape = MaterialTheme.shapes.extraSmall,
                  modifier = Modifier.heightIn(min = 48.dp),
                ) {
                  Text(stringResource(R.string.action_ask_agent_fix))
                }
              }
            }
          }
        }

        LivePreviewStatus.RUNNING -> {
          val detected = previewState.detectedSpec
          val isCliOnly =
            detected?.outputMode == PreviewOutputMode.CLI_STREAM &&
              !showCliSnapshotWebView

          if (isCliOnly) {
            Column(
              modifier =
                Modifier.fillMaxSize()
                  .padding(12.dp)
                  .testTag("preview_cli_stream_panel"),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "LIVE CLI / SCRIPT STREAM (${detected.entryFile})",
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.diffAddedText,
                )
                if (previewState.fullPreviewUrl.isNotBlank()) {
                  TextButton(
                    onClick = { showCliSnapshotWebView = true },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                  ) {
                    Text("View Web Snapshot", style = MaterialTheme.typography.labelSmall)
                  }
                }
              }
              Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.weight(1f).fillMaxWidth(),
              ) {
                val lines =
                  previewState.cliOutputLines.ifEmpty {
                    listOf(
                      "$ ${detected.startCommand}",
                      "[sandbox] running ${detected.frameworkSummary}...",
                    )
                  }
                SelectionContainer {
                  LazyColumn(
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                  ) {
                    items(lines, contentType = { "cli_output" }) { line ->
                      Text(
                        text = line,
                        style = ShellCodeTextStyles.terminalLine,
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                  }
                }
              }
            }
          } else {
            val frameModifier =
              when (previewState.viewportMode) {
                PreviewViewportMode.MOBILE ->
                  Modifier.widthIn(max = 375.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(vertical = 8.dp, horizontal = 10.dp)
                    .testTag("preview_mobile_frame")
                PreviewViewportMode.DESKTOP ->
                  Modifier.fillMaxSize()
                    .testTag("preview_desktop_frame")
              }

            Surface(
              shape =
                if (previewState.viewportMode == PreviewViewportMode.MOBILE) {
                  RoundedCornerShape(16.dp)
                } else {
                  RoundedCornerShape(0.dp)
                },
              color = MaterialTheme.colorScheme.surface,
              border =
                if (previewState.viewportMode == PreviewViewportMode.MOBILE) {
                  BorderStroke(2.dp, ShellTheme.colors.border)
                } else {
                  null
                },
              modifier = frameModifier,
            ) {
              Column(modifier = Modifier.fillMaxSize()) {
                if (previewState.detectedSpec?.outputMode == PreviewOutputMode.CLI_STREAM) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                  ) {
                    TextButton(
                      onClick = { showCliSnapshotWebView = false },
                      modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                      Text("Back to CLI Stream", style = MaterialTheme.typography.labelSmall)
                    }
                  }
                }

                if (previewState.fullPreviewUrl.isNotBlank()) {
                  PreviewWebViewHost(
                    url = previewState.fullPreviewUrl,
                    reloadToken = previewState.reloadToken,
                    viewportMode = previewState.viewportMode,
                    onWebConsoleMessage = onWebConsoleMessage,
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("preview_webview"),
                  )
                }
              }
            }
          }
        }

        LivePreviewStatus.IDLE -> {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(24.dp),
          ) {
            Text(
              text = "No preview server running",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Button(
              onClick = onResumePreview,
              shape = MaterialTheme.shapes.extraSmall,
              modifier = Modifier.heightIn(min = 48.dp).testTag("preview_start_button"),
            ) {
              Text("Start Live Preview")
            }
          }
        }
      }
    }

    // 4. Collapsible Bottom Console / Server Logs Drawer
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clickable { isConsoleExpanded = !isConsoleExpanded }
              .minimumInteractiveComponentSize()
              .padding(horizontal = 12.dp, vertical = 8.dp)
              .testTag("preview_console_toggle"),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Terminal,
              contentDescription = stringResource(R.string.cd_toggle_console_drawer),
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "CONSOLE & SERVER LOGS (${previewState.consoleLogs.size})",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            if (previewState.errorCount > 0) {
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = ShellTheme.colors.dangerAccent.copy(alpha = 0.14f),
              ) {
                Text(
                  text = "${previewState.errorCount} ERR",
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.dangerAccent,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
            }
          }

          Icon(
            imageVector =
              if (isConsoleExpanded) Icons.Outlined.KeyboardArrowDown
              else Icons.Outlined.KeyboardArrowUp,
            contentDescription = stringResource(R.string.cd_toggle_console_drawer),
            tint = ShellTheme.colors.secondaryText,
          )
        }

        AnimatedVisibility(visible = isConsoleExpanded) {
          Column(
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 140.dp, max = 230.dp)
                .background(ShellTheme.colors.surfaceSubtle)
                .testTag("preview_console_drawer"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              val latestError =
                previewState.consoleLogs.lastOrNull { it.level == PreviewLogLevel.STDERR }?.message
              if (latestError != null) {
                TextButton(
                  onClick = { onAskAgentToFix(latestError) },
                  modifier =
                    Modifier.minimumInteractiveComponentSize()
                      .testTag("preview_ask_agent_fix_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(
                    text = stringResource(R.string.action_ask_agent_fix),
                    style = MaterialTheme.typography.labelSmall,
                  )
                }
              } else {
                Spacer(modifier = Modifier.width(1.dp))
              }

              IconButton(
                onClick = onClearLogs,
                modifier =
                  Modifier.minimumInteractiveComponentSize().testTag("preview_clear_logs_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.DeleteOutline,
                  contentDescription = "Clear preview logs",
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
            HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

            if (previewState.consoleLogs.isEmpty()) {
              Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = "Waiting for server logs or browser console output...",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            } else {
              SelectionContainer {
                LazyColumn(
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  verticalArrangement = Arrangement.spacedBy(3.dp),
                  modifier = Modifier.fillMaxSize(),
                ) {
                  items(previewState.consoleLogs, key = { it.id }, contentType = { "console_log" }) { entry ->
                    PreviewConsoleLogRow(entry = entry)
                  }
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
private fun PreviewConsoleLogRow(entry: PreviewLogEntry) {
  val color =
    when (entry.level) {
      PreviewLogLevel.STDERR -> ShellTheme.colors.dangerAccent
      PreviewLogLevel.HOT_RELOAD -> ShellTheme.colors.diffAddedText
      PreviewLogLevel.INFO -> MaterialTheme.colorScheme.primary
      PreviewLogLevel.STDOUT -> MaterialTheme.colorScheme.onSurface
    }
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = entry.timestampLabel,
      style = ShellCodeTextStyles.codeSnippet,
      color = ShellTheme.colors.secondaryText,
    )
    Text(
      text = entry.message,
      style = ShellCodeTextStyles.terminalLine,
      color = color,
      modifier = Modifier.weight(1f),
    )
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewWebViewHost(
  url: String,
  reloadToken: Long,
  viewportMode: PreviewViewportMode,
  onWebConsoleMessage: (Boolean, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var lastLoadedKey by remember { mutableStateOf("") }

  DisposableEffect(Unit) {
    onDispose {
      webViewRef?.apply {
        stopLoading()
        loadUrl("about:blank")
        destroy()
      }
      webViewRef = null
    }
  }

  AndroidView(
    factory = { ctx ->
      com.shellpilot.app.data.browser.WebViewSanitizer.sanitize(ctx)
      runCatching { WebView.setWebContentsDebuggingEnabled(true) }
      WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.useWideViewPort = viewportMode == PreviewViewportMode.DESKTOP
        settings.loadWithOverviewMode = viewportMode == PreviewViewportMode.DESKTOP
        webChromeClient =
          object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
              if (consoleMessage != null) {
                val isErr = consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR
                onWebConsoleMessage(
                  isErr,
                  "[webview:${consoleMessage.lineNumber()}] ${consoleMessage.message()}",
                )
              }
              return true
            }
          }
        webViewClient =
          object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
              view: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val target = request?.url?.toString().orEmpty()
              val allowed =
                target.startsWith("https://") ||
                  target.startsWith("http://127.0.0.1") ||
                  target.startsWith("http://localhost")
              return !allowed
            }

            override fun onReceivedError(
              view: WebView?,
              request: WebResourceRequest?,
              error: WebResourceError?,
            ) {
              if (request?.isForMainFrame == true) {
                onWebConsoleMessage(
                  true,
                  "Preview load error: ${error?.description ?: "Failed to load $url"}",
                )
              }
            }

            override fun onRenderProcessGone(
              view: WebView?,
              detail: RenderProcessGoneDetail?,
            ): Boolean {
              onWebConsoleMessage(
                true,
                "Preview renderer stopped cleanly; tap Reload to restart.",
              )
              if (view === webViewRef) {
                webViewRef = null
              }
              runCatching {
                (view?.parent as? android.view.ViewGroup)?.removeView(view)
                view?.destroy()
              }
              return true
            }

            override fun onReceivedHttpError(
              view: WebView?,
              request: WebResourceRequest?,
              errorResponse: WebResourceResponse?,
            ) {
              if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                onWebConsoleMessage(
                  true,
                  "HTTP ${errorResponse?.statusCode} on ${request.url}",
                )
              }
            }
          }
        webViewRef = this
      }
    },
    update = { webView ->
      webView.settings.useWideViewPort = viewportMode == PreviewViewportMode.DESKTOP
      webView.settings.loadWithOverviewMode = viewportMode == PreviewViewportMode.DESKTOP
      webView.settings.userAgentString =
        if (viewportMode == PreviewViewportMode.DESKTOP) {
          "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        } else {
          null
        }
      val desiredKey = "$url#$reloadToken"
      if (desiredKey != lastLoadedKey &&
        (url.startsWith("https://") || url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost"))
      ) {
        lastLoadedKey = desiredKey
        webView.loadUrl(url)
      }
    },
    modifier = modifier,
  )
}
