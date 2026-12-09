package com.shellpilot.app.presentation.shell.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.shellpilot.app.R
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.BrowserTabState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun BrowserPane(
  browserState: BrowserState,
  activePreviewUrl: String?,
  onOpenDrawer: () -> Unit,
  onNavigate: (urlOrQuery: String, tabId: String?) -> Unit,
  onReload: (tabId: String?) -> Unit,
  onToggleDesktopMode: (enabled: Boolean, tabId: String?) -> Unit,
  onNewTab: (initialUrl: String?, switchToTab: Boolean) -> Unit,
  onSelectTab: (tabId: String) -> Unit,
  onCloseTab: (tabId: String) -> Unit,
  onCloseAllTabs: () -> Unit,
  onSetTabSwitcherOpen: (Boolean) -> Unit,
  onNavigationMetaChanged: (
    tabId: String,
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  ) -> Unit,
  onSecurityWarning: (message: String?, tabId: String?) -> Unit,
  browserController: BrowserControllerService? = null,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val focusManager = LocalFocusManager.current
  val activeTheme = ShellTheme.appTheme
  val activeTab = browserState.activeTab

  var urlInput by remember(activeTab.id, activeTab.pendingUrlInput) {
    mutableStateOf(if (activeTab.isNewTabPage) "" else activeTab.pendingUrlInput)
  }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var showMoreMenu by remember { mutableStateOf(false) }
  val loadedKeysByTab = remember { mutableStateMapOf<String, String>() }

  LaunchedEffect(activeTab.id, activeTab.currentUrl, activeTab.isNewTabPage) {
    urlInput = if (activeTab.isNewTabPage) "" else activeTab.currentUrl
  }

  LaunchedEffect(activeTab.id, browserController) {
    browserController?.setActiveTab(activeTab.id)
  }

  BackHandler(enabled = browserState.isTabSwitcherOpen || (!activeTab.isNewTabPage && activeTab.canGoBack)) {
    if (browserState.isTabSwitcherOpen) {
      onSetTabSwitcherOpen(false)
    } else if (webViewRef?.canGoBack() == true) {
      webViewRef?.goBack()
    }
  }

  val submitAddress = {
    focusManager.clearFocus()
    onNavigate(urlInput, activeTab.id)
  }

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier =
      modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .imePadding()
        .testTag("browser_pane"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Chrome-style Top Omnibox + Tab Switcher Badge + New Tab + Menu
      Surface(
        color = activeTheme.surfaceSolid,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            IconButton(
              onClick = onOpenDrawer,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_drawer_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Menu,
                contentDescription = stringResource(R.string.cd_open_drawer),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }

            // Address / Search Omnibox
            Surface(
              shape = CircleShape,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.weight(1f).heightIn(min = 42.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                val isLocal =
                  !activeTab.isNewTabPage && BrowserUrlValidator.isLocalHostUrl(activeTab.currentUrl)
                val isHttps =
                  !activeTab.isNewTabPage && activeTab.currentUrl.startsWith("https://")
                Icon(
                  imageVector =
                    when {
                      activeTab.isNewTabPage -> Icons.Outlined.Search
                      isLocal -> Icons.Outlined.Dns
                      isHttps -> Icons.Outlined.Lock
                      else -> Icons.Outlined.Public
                    },
                  contentDescription = null,
                  tint =
                    if (isHttps) ShellTheme.colors.diffAddedText
                    else ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(16.dp),
                )

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                  if (urlInput.isEmpty()) {
                    Text(
                      text = "Search or type web address",
                      style = ShellCodeTextStyles.codeSnippet,
                      color = ShellTheme.colors.secondaryText,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  BasicTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    textStyle =
                      ShellCodeTextStyles.codeSnippet.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                      ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions =
                      KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                      ),
                    keyboardActions = KeyboardActions(onGo = { submitAddress() }),
                    modifier = Modifier.fillMaxWidth().testTag("browser_url_input"),
                  )
                }

                if (urlInput.isNotEmpty()) {
                  IconButton(
                    onClick = { urlInput = "" },
                    modifier = Modifier.size(24.dp).testTag("browser_clear_url_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.Close,
                      contentDescription = "Clear URL",
                      tint = ShellTheme.colors.secondaryText,
                      modifier = Modifier.size(15.dp),
                    )
                  }
                }
              }
            }

            // New Tab (+) button
            IconButton(
              onClick = { onNewTab(null, true) },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_new_tab_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = "New tab",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }

            // Chrome-style Tab Switcher [N] rounded square badge
            Box(
              contentAlignment = Alignment.Center,
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .clickable { onSetTabSwitcherOpen(!browserState.isTabSwitcherOpen) }
                  .testTag("browser_tab_switcher_button"),
            ) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color =
                  if (browserState.isTabSwitcherOpen) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                  else ShellTheme.colors.surfaceSubtle,
                border =
                  BorderStroke(
                    width = 1.6.dp,
                    color =
                      if (browserState.isTabSwitcherOpen) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.size(22.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = if (browserState.tabs.size > 99) ":D" else browserState.tabs.size.toString(),
                    style = ShellCodeTextStyles.toolBadge.copy(fontWeight = FontWeight.Bold),
                    color =
                      if (browserState.isTabSwitcherOpen) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }

            // Overflow Menu (⋮)
            Box {
              IconButton(
                onClick = { showMoreMenu = true },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_more_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.MoreVert,
                  contentDescription = "Browser options",
                  tint = MaterialTheme.colorScheme.onSurface,
                )
              }

              DropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false },
              ) {
                DropdownMenuItem(
                  text = { Text("New Tab") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.Add,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    onNewTab(null, true)
                  },
                  modifier = Modifier.testTag("browser_menu_new_tab"),
                )

                DropdownMenuItem(
                  text = { Text("Back") },
                  enabled = !activeTab.isNewTabPage && activeTab.canGoBack,
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    webViewRef?.goBack()
                  },
                  modifier = Modifier.testTag("browser_menu_back"),
                )

                DropdownMenuItem(
                  text = { Text("Forward") },
                  enabled = !activeTab.isNewTabPage && activeTab.canGoForward,
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    webViewRef?.goForward()
                  },
                  modifier = Modifier.testTag("browser_menu_forward"),
                )

                DropdownMenuItem(
                  text = { Text(if (activeTab.isLoading) "Stop Loading" else "Reload Page") },
                  enabled = !activeTab.isNewTabPage,
                  leadingIcon = {
                    Icon(
                      imageVector = if (activeTab.isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    if (activeTab.isLoading) {
                      webViewRef?.stopLoading()
                    } else {
                      onReload(activeTab.id)
                      webViewRef?.reload()
                    }
                  },
                  modifier = Modifier.testTag("browser_menu_reload"),
                )

                DropdownMenuItem(
                  text = {
                    Text(
                      if (activeTab.isDesktopMode) "Switch to Mobile Site"
                      else "Request Desktop Site",
                    )
                  },
                  leadingIcon = {
                    Icon(
                      imageVector =
                        if (activeTab.isDesktopMode) Icons.Outlined.Smartphone
                        else Icons.Outlined.Computer,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    onToggleDesktopMode(!activeTab.isDesktopMode, activeTab.id)
                  },
                  modifier = Modifier.testTag("browser_desktop_toggle"),
                )

                DropdownMenuItem(
                  text = { Text("Open in External Browser") },
                  enabled = !activeTab.isNewTabPage,
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    val validated = BrowserUrlValidator.validateNavigationUrl(activeTab.currentUrl)
                    if (validated is ValidatedBrowserTarget.Allowed && validated.url != BrowserState.NEW_TAB_URL) {
                      runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(validated.url)))
                      }
                    }
                  },
                )

                DropdownMenuItem(
                  text = { Text("Clear Cookies & Cache") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.DeleteSweep,
                      contentDescription = null,
                      tint = ShellTheme.colors.dangerAccent,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    runCatching {
                      CookieManager.getInstance().removeAllCookies(null)
                      CookieManager.getInstance().flush()
                    }
                    webViewRef?.clearCache(true)
                    onReload(activeTab.id)
                  },
                )

                DropdownMenuItem(
                  text = { Text("Close Current Tab") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.Close,
                      contentDescription = null,
                      tint = ShellTheme.colors.dangerAccent,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    onCloseTab(activeTab.id)
                  },
                  modifier = Modifier.testTag("browser_menu_close_tab"),
                )
              }
            }
          }

          // Chrome Tab Strip + Back / Forward / Refresh controls
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = 4.dp)
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            IconButton(
              onClick = { webViewRef?.goBack() },
              enabled = !activeTab.isNewTabPage && activeTab.canGoBack,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint =
                  if (!activeTab.isNewTabPage && activeTab.canGoBack) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
              )
            }

            IconButton(
              onClick = { webViewRef?.goForward() },
              enabled = !activeTab.isNewTabPage && activeTab.canGoForward,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_forward_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = "Forward",
                tint =
                  if (!activeTab.isNewTabPage && activeTab.canGoForward) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
              )
            }

            IconButton(
              onClick = {
                if (activeTab.isLoading) {
                  webViewRef?.stopLoading()
                } else if (!activeTab.isNewTabPage) {
                  onReload(activeTab.id)
                  webViewRef?.reload()
                }
              },
              enabled = !activeTab.isNewTabPage,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_reload_button"),
            ) {
              Icon(
                imageVector = if (activeTab.isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                contentDescription = if (activeTab.isLoading) "Stop loading" else "Reload page",
                tint =
                  if (!activeTab.isNewTabPage) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
              )
            }

            LazyRow(
              modifier = Modifier.weight(1f).testTag("browser_tab_strip"),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              items(items = browserState.tabs, key = { it.id }) { tab ->
                val isSelected = tab.id == activeTab.id
                Surface(
                  onClick = { onSelectTab(tab.id) },
                  shape = RoundedCornerShape(10.dp),
                  color =
                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    else ShellTheme.colors.surfaceSubtle,
                  border =
                    BorderStroke(
                      width = 1.dp,
                      color = if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                    ),
                  modifier =
                    Modifier.widthIn(min = 112.dp, max = 186.dp)
                      .heightIn(min = 36.dp)
                      .testTag("browser_tab_${tab.id}"),
                ) {
                  Row(
                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Icon(
                      imageVector = if (tab.isNewTabPage) Icons.Outlined.Add else Icons.Outlined.Public,
                      contentDescription = null,
                      tint =
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else ShellTheme.colors.secondaryText,
                      modifier = Modifier.size(14.dp),
                    )
                    Text(
                      text = tab.title.ifBlank { "New Tab" },
                      style = ShellCodeTextStyles.toolBadge,
                      color =
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                      contentAlignment = Alignment.Center,
                      modifier =
                        Modifier.size(26.dp)
                          .clickable { onCloseTab(tab.id) }
                          .testTag("browser_tab_close_${tab.id}"),
                    ) {
                      Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close tab ${tab.title}",
                        tint =
                          if (isSelected) MaterialTheme.colorScheme.primary
                          else ShellTheme.colors.secondaryText,
                        modifier = Modifier.size(14.dp),
                      )
                    }
                  }
                }
              }
            }
          }

          if (activeTab.isLoading && !activeTab.isNewTabPage) {
            LinearProgressIndicator(
              progress = { (activeTab.progress / 100f).coerceIn(0.05f, 1f) },
              modifier = Modifier.fillMaxWidth().height(2.dp),
            )
          }
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        }
      }

      if (activeTab.securityWarning != null) {
        Surface(
          color = ShellTheme.colors.diffRemovedBg,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 6.dp)
              .testTag("browser_security_banner"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.WarningAmber,
              contentDescription = null,
              tint = ShellTheme.colors.dangerAccent,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = activeTab.securityWarning,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.dangerAccent,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onSecurityWarning(null, activeTab.id) }) {
              Text("Dismiss")
            }
          }
        }
      }

      // Main Content Area: Tab Switcher Grid, Clean New Tab Page, or Embedded Chromium WebView
      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when {
          browserState.isTabSwitcherOpen -> {
            ChromeTabSwitcherOverlay(
              tabs = browserState.tabs,
              activeTabId = activeTab.id,
              onSelectTab = onSelectTab,
              onCloseTab = onCloseTab,
              onNewTab = { onNewTab(null, true) },
              onCloseAllTabs = onCloseAllTabs,
              onCloseSwitcher = { onSetTabSwitcherOpen(false) },
              modifier = Modifier.fillMaxSize(),
            )
          }

          activeTab.isNewTabPage -> {
            ChromeNewTabPage(
              activePreviewUrl = activePreviewUrl,
              onSearchOrNavigate = { query -> onNavigate(query, activeTab.id) },
              modifier = Modifier.fillMaxSize(),
            )
          }

          else -> {
            key(activeTab.id) {
              ManagedBrowserTabWebView(
                tab = activeTab,
                browserController = browserController,
                loadedKeysByTab = loadedKeysByTab,
                onWebViewReady = { webViewRef = it },
                onNavigationMetaChanged = onNavigationMetaChanged,
                onSecurityWarning = onSecurityWarning,
                onOpenUrlInNewTab = { url -> onNewTab(url, true) },
                modifier = Modifier.fillMaxSize().testTag("browser_webview"),
              )
            }

            val navErr = activeTab.navigationError
            if (!navErr.isNullOrBlank()) {
              Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .fillMaxWidth()
                    .testTag("browser_error_card"),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(14.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Language,
                    contentDescription = null,
                    tint = ShellTheme.colors.dangerAccent,
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Page could not be reached",
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = navErr,
                      style = MaterialTheme.typography.bodySmall,
                      color = ShellTheme.colors.secondaryText,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  OutlinedButton(
                    onClick = {
                      onReload(activeTab.id)
                      webViewRef?.reload()
                    },
                  ) {
                    Text("Retry")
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
private fun ChromeNewTabPage(
  activePreviewUrl: String?,
  onSearchOrNavigate: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val focusManager = LocalFocusManager.current
  var queryInput by remember { mutableStateOf("") }

  Box(
    modifier = modifier.padding(horizontal = 24.dp, vertical = 20.dp).testTag("browser_new_tab_page"),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
      modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
    ) {
      Surface(
        shape = CircleShape,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.size(64.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.Language,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(30.dp),
          )
        }
      }

      Text(
        text = "New Tab",
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onBackground,
      )

      Text(
        text = "Enter a website address, localhost port, or search query",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )

      Surface(
        shape = CircleShape,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = ShellTheme.colors.secondaryText,
            modifier = Modifier.size(20.dp),
          )
          Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (queryInput.isEmpty()) {
              Text(
                text = "Search or type URL",
                style = MaterialTheme.typography.bodyMedium,
                color = ShellTheme.colors.secondaryText,
              )
            }
            BasicTextField(
              value = queryInput,
              onValueChange = { queryInput = it },
              singleLine = true,
              textStyle =
                MaterialTheme.typography.bodyMedium.copy(
                  color = MaterialTheme.colorScheme.onSurface,
                ),
              cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.Uri,
                  imeAction = ImeAction.Go,
                ),
              keyboardActions =
                KeyboardActions(
                  onGo = {
                    val trimmed = queryInput.trim()
                    if (trimmed.isNotEmpty()) {
                      focusManager.clearFocus()
                      onSearchOrNavigate(trimmed)
                    }
                  }
                ),
              modifier = Modifier.fillMaxWidth().testTag("browser_new_tab_search_input"),
            )
          }
          if (queryInput.isNotBlank()) {
            Button(
              onClick = {
                val trimmed = queryInput.trim()
                if (trimmed.isNotEmpty()) {
                  focusManager.clearFocus()
                  onSearchOrNavigate(trimmed)
                }
              },
              shape = CircleShape,
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
              modifier = Modifier.heightIn(min = 38.dp).testTag("browser_new_tab_go_button"),
            ) {
              Text("Go")
            }
          }
        }
      }

      val preview = activePreviewUrl?.takeIf { it.isNotBlank() }
      if (preview != null) {
        Surface(
          onClick = { onSearchOrNavigate(preview) },
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.fillMaxWidth().testTag("browser_active_preview_shortcut"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Dns,
              contentDescription = null,
              tint = ShellTheme.colors.diffAddedText,
              modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Open Running Workspace Preview",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = preview,
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ChromeTabSwitcherOverlay(
  tabs: List<BrowserTabState>,
  activeTabId: String,
  onSelectTab: (String) -> Unit,
  onCloseTab: (String) -> Unit,
  onNewTab: () -> Unit,
  onCloseAllTabs: () -> Unit,
  onCloseSwitcher: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(16.dp).testTag("browser_tab_switcher_overlay"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "${tabs.size} ${if (tabs.size == 1) "Tab" else "Tabs"}",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "Tap a tab to switch, or create a new tab",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = onCloseAllTabs,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_switcher_close_all_button"),
        ) {
          Text("Close all", color = ShellTheme.colors.dangerAccent)
        }
        Button(
          onClick = onNewTab,
          shape = CircleShape,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_switcher_new_tab_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text("New Tab")
        }
        IconButton(
          onClick = onCloseSwitcher,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_switcher_close_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "Close tab switcher",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }

    LazyVerticalGrid(
      columns = GridCells.Adaptive(minSize = 156.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("browser_tab_switcher_grid"),
    ) {
      items(items = tabs, key = { it.id }) { tab ->
        val isActive = tab.id == activeTabId
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surface,
          border =
            BorderStroke(
              width = if (isActive) 2.dp else 1.dp,
              color = if (isActive) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
            ),
          modifier =
            Modifier.fillMaxWidth()
              .clickable { onSelectTab(tab.id) }
              .testTag("browser_switcher_card_${tab.id}"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
              ) {
                Icon(
                  imageVector = if (tab.isNewTabPage) Icons.Outlined.Add else Icons.Outlined.Public,
                  contentDescription = null,
                  tint = if (isActive) MaterialTheme.colorScheme.primary else ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = tab.title.ifBlank { "New Tab" },
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(
                onClick = { onCloseTab(tab.id) },
                modifier = Modifier.size(32.dp).testTag("browser_switcher_close_${tab.id}"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Close,
                  contentDescription = "Close tab ${tab.title}",
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(16.dp),
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(10.dp),
              color = ShellTheme.colors.surfaceSubtle,
              modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = if (tab.isNewTabPage) "New Tab Page" else tab.currentUrl,
                  style = ShellCodeTextStyles.codeSnippet,
                  color = if (tab.isNewTabPage) ShellTheme.colors.secondaryText else MaterialTheme.colorScheme.primary,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
                if (isActive) {
                  Spacer(modifier = Modifier.height(6.dp))
                  Text(
                    text = "ACTIVE",
                    style = ShellCodeTextStyles.toolBadge,
                    color = MaterialTheme.colorScheme.primary,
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ManagedBrowserTabWebView(
  tab: BrowserTabState,
  browserController: BrowserControllerService?,
  loadedKeysByTab: MutableMap<String, String>,
  onWebViewReady: (WebView?) -> Unit,
  onNavigationMetaChanged: (
    tabId: String,
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  ) -> Unit,
  onSecurityWarning: (message: String?, tabId: String?) -> Unit,
  onOpenUrlInNewTab: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var webViewInstance by remember(tab.id) { mutableStateOf<WebView?>(null) }

  DisposableEffect(tab.id, browserController) {
    onDispose {
      onWebViewReady(null)
      if (browserController != null) {
        browserController.releaseAttachedUiContext(tab.id, webViewInstance)
      } else {
        webViewInstance?.apply {
          stopLoading()
          destroy()
        }
      }
      webViewInstance = null
    }
  }

  AndroidView(
    factory = { ctx ->
      val created =
        if (browserController != null) {
          browserController.obtainWebViewForTab(
            tabId = tab.id,
            hostContext = ctx,
            desktopMode = tab.isDesktopMode,
          )
        } else {
          createStandalonePreviewWebView(
            ctx = ctx,
            tabId = tab.id,
            isDesktopMode = tab.isDesktopMode,
            onNavigationMetaChanged = onNavigationMetaChanged,
            onSecurityWarning = onSecurityWarning,
            onOpenUrlInNewTab = onOpenUrlInNewTab,
          )
        }
      webViewInstance = created
      onWebViewReady(created)
      created
    },
    update = { webView ->
      onWebViewReady(webView)
      if (browserController == null) {
        val desiredUa = BrowserControllerService.buildBrowserUserAgent(tab.isDesktopMode)
        if (webView.settings.useWideViewPort != tab.isDesktopMode || webView.settings.userAgentString != desiredUa) {
          webView.settings.useWideViewPort = tab.isDesktopMode
          webView.settings.loadWithOverviewMode = tab.isDesktopMode
          webView.settings.userAgentString = desiredUa
        }
      } else {
        browserController.updateTabDesktopMode(
          tabId = tab.id,
          desktopMode = tab.isDesktopMode,
        )
      }
      val desiredKey = "${tab.currentUrl}#${tab.reloadToken}"
      val currentLoadedKey = loadedKeysByTab[tab.id]
      val needsInitialLoad = currentLoadedKey == null && webView.url.isNullOrBlank()
      if (desiredKey != currentLoadedKey || needsInitialLoad) {
        when (val validated = BrowserUrlValidator.validateNavigationUrl(tab.currentUrl)) {
          is ValidatedBrowserTarget.Allowed -> {
            loadedKeysByTab[tab.id] = desiredKey
            if (webView.url != validated.url || currentLoadedKey != desiredKey) {
              webView.loadUrl(validated.url)
            }
          }
          is ValidatedBrowserTarget.Blocked -> {
            onSecurityWarning(validated.reason, tab.id)
          }
        }
      }
    },
    modifier = modifier,
  )
}

@SuppressLint("SetJavaScriptEnabled")
private fun createStandalonePreviewWebView(
  ctx: android.content.Context,
  tabId: String,
  isDesktopMode: Boolean,
  onNavigationMetaChanged: (
    tabId: String,
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  ) -> Unit,
  onSecurityWarning: (message: String?, tabId: String?) -> Unit,
  onOpenUrlInNewTab: (String) -> Unit,
): WebView =
  WebView(ctx).apply {
    settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      databaseEnabled = true
      allowFileAccess = false
      allowContentAccess = false
      @Suppress("DEPRECATION")
      allowFileAccessFromFileURLs = false
      @Suppress("DEPRECATION")
      allowUniversalAccessFromFileURLs = false
      mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        safeBrowsingEnabled = true
      }
      setSupportZoom(true)
      builtInZoomControls = true
      displayZoomControls = false
      setSupportMultipleWindows(true)
      javaScriptCanOpenWindowsAutomatically = true
      useWideViewPort = isDesktopMode
      loadWithOverviewMode = isDesktopMode
      userAgentString = BrowserControllerService.buildBrowserUserAgent(isDesktopMode)
    }

    webChromeClient =
      object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
          onNavigationMetaChanged(
            tabId,
            view?.url.orEmpty(),
            view?.title.orEmpty(),
            newProgress < 100,
            newProgress,
            view?.canGoBack() == true,
            view?.canGoForward() == true,
            null,
          )
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
          onNavigationMetaChanged(
            tabId,
            view?.url.orEmpty(),
            title.orEmpty(),
            false,
            view?.progress ?: 100,
            view?.canGoBack() == true,
            view?.canGoForward() == true,
            null,
          )
        }

        override fun onCreateWindow(
          view: WebView?,
          isDialog: Boolean,
          isUserGesture: Boolean,
          resultMsg: Message?,
        ): Boolean {
          val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
          val popupHelper =
            WebView(ctx).apply {
              webViewClient =
                object : WebViewClient() {
                  override fun shouldOverrideUrlLoading(
                    popup: WebView?,
                    request: WebResourceRequest?,
                  ): Boolean {
                    val candidate = request?.url?.toString().orEmpty()
                    when (val validated = BrowserUrlValidator.validateNavigationUrl(candidate)) {
                      is ValidatedBrowserTarget.Allowed -> onOpenUrlInNewTab(validated.url)
                      is ValidatedBrowserTarget.Blocked -> onSecurityWarning(validated.reason, tabId)
                    }
                    popup?.destroy()
                    return true
                  }
                }
            }
          transport.webView = popupHelper
          resultMsg.sendToTarget()
          return true
        }
      }

    webViewClient =
      object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?,
        ): Boolean {
          val candidate = request?.url?.toString().orEmpty()
          return when (val validated = BrowserUrlValidator.validateNavigationUrl(candidate)) {
            is ValidatedBrowserTarget.Allowed -> {
              onSecurityWarning(null, tabId)
              false
            }
            is ValidatedBrowserTarget.Blocked -> {
              onSecurityWarning(validated.reason, tabId)
              true
            }
          }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
          onNavigationMetaChanged(
            tabId,
            url.orEmpty(),
            view?.title.orEmpty(),
            true,
            15,
            view?.canGoBack() == true,
            view?.canGoForward() == true,
            null,
          )
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          onNavigationMetaChanged(
            tabId,
            url.orEmpty(),
            view?.title.orEmpty(),
            false,
            100,
            view?.canGoBack() == true,
            view?.canGoForward() == true,
            null,
          )
        }

        override fun onRenderProcessGone(
          view: WebView?,
          detail: RenderProcessGoneDetail?,
        ): Boolean {
          onSecurityWarning("Browser renderer restarted after memory pressure; reload page.", tabId)
          runCatching {
            (view?.parent as? android.view.ViewGroup)?.removeView(view)
            view?.destroy()
          }
          return true
        }

        override fun onReceivedError(
          view: WebView?,
          request: WebResourceRequest?,
          error: WebResourceError?,
        ) {
          if (request?.isForMainFrame == true) {
            onNavigationMetaChanged(
              tabId,
              view?.url.orEmpty(),
              view?.title.orEmpty(),
              false,
              100,
              view?.canGoBack() == true,
              view?.canGoForward() == true,
              error?.description?.toString() ?: "Unable to connect to ${request.url}",
            )
          }
        }
      }
  }
