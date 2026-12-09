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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Bookmarks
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
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.domain.model.BrowserBookmark
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun BrowserPane(
  browserState: BrowserState,
  activePreviewUrl: String?,
  onOpenDrawer: () -> Unit,
  onNavigate: (String) -> Unit,
  onReload: () -> Unit,
  onToggleDesktopMode: (Boolean) -> Unit,
  onToggleBookmarksHome: (Boolean) -> Unit,
  onNavigationMetaChanged: (
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  ) -> Unit,
  onSecurityWarning: (String?) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val focusManager = LocalFocusManager.current
  val activeTheme = ShellTheme.appTheme

  var urlInput by remember(browserState.pendingUrlInput) {
    mutableStateOf(browserState.pendingUrlInput)
  }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var showMoreMenu by remember { mutableStateOf(false) }

  LaunchedEffect(browserState.currentUrl) {
    urlInput = browserState.currentUrl
  }

  BackHandler(enabled = browserState.showBookmarksHome || browserState.canGoBack) {
    if (browserState.showBookmarksHome) {
      onToggleBookmarksHome(false)
    } else if (webViewRef?.canGoBack() == true) {
      webViewRef?.goBack()
    }
  }

  val submitAddress = {
    focusManager.clearFocus()
    onNavigate(urlInput)
  }

  val allBookmarks =
    remember(browserState.bookmarks, activePreviewUrl) {
      val preview = activePreviewUrl?.takeIf { it.isNotBlank() }
      if (preview != null && browserState.bookmarks.none { it.url == preview }) {
        listOf(
          BrowserBookmark(
            id = "active_preview",
            title = "Active Workspace Preview",
            url = preview,
            subtitle = "Running project server",
          )
        ) + browserState.bookmarks
      } else {
        browserState.bookmarks
      }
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
      // Top Navigation & Address Chrome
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
                val isLocal = BrowserUrlValidator.isLocalHostUrl(browserState.currentUrl)
                val isHttps = browserState.currentUrl.startsWith("https://")
                Icon(
                  imageVector =
                    when {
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
                      text = "Enter URL or search (e.g. aistudio.google.com)",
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

            IconButton(
              onClick = {
                if (browserState.isLoading) {
                  webViewRef?.stopLoading()
                } else {
                  onReload()
                  webViewRef?.reload()
                }
              },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("browser_reload_button"),
            ) {
              Icon(
                imageVector =
                  if (browserState.isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                contentDescription = if (browserState.isLoading) "Stop loading" else "Reload page",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }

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
                  text = {
                    Text(
                      if (browserState.isDesktopMode) "Switch to Mobile Site"
                      else "Request Desktop Site",
                    )
                  },
                  leadingIcon = {
                    Icon(
                      imageVector =
                        if (browserState.isDesktopMode) Icons.Outlined.Smartphone
                        else Icons.Outlined.Computer,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    onToggleDesktopMode(!browserState.isDesktopMode)
                  },
                  modifier = Modifier.testTag("browser_desktop_toggle"),
                )

                DropdownMenuItem(
                  text = { Text("Bookmarks & Quick Launch") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.Bookmarks,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    onToggleBookmarksHome(!browserState.showBookmarksHome)
                  },
                )

                DropdownMenuItem(
                  text = { Text("Open in External Browser") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    val validated = BrowserUrlValidator.validateNavigationUrl(browserState.currentUrl)
                    if (validated is ValidatedBrowserTarget.Allowed && validated.url != "about:blank") {
                      runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(validated.url)))
                      }
                    }
                  },
                )

                DropdownMenuItem(
                  text = { Text("Clear Cookies & Sign-In Sessions") },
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
                    onReload()
                  },
                )
              }
            }
          }

          // Secondary Quick Nav + Bookmarks Strip
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .padding(horizontal = 8.dp)
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            IconButton(
              onClick = { webViewRef?.goBack() },
              enabled = browserState.canGoBack && !browserState.showBookmarksHome,
              modifier = Modifier.size(36.dp).testTag("browser_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back",
                tint =
                  if (browserState.canGoBack) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
              )
            }

            IconButton(
              onClick = { webViewRef?.goForward() },
              enabled = browserState.canGoForward && !browserState.showBookmarksHome,
              modifier = Modifier.size(36.dp).testTag("browser_forward_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = "Forward",
                tint =
                  if (browserState.canGoForward) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
              )
            }

            IconButton(
              onClick = { onToggleBookmarksHome(!browserState.showBookmarksHome) },
              modifier = Modifier.size(36.dp).testTag("browser_home_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Bookmarks,
                contentDescription = "Bookmarks",
                tint =
                  if (browserState.showBookmarksHome) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
              )
            }

            Row(
              modifier =
                Modifier.weight(1f)
                  .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              allBookmarks.forEach { bookmark ->
                val active =
                  !browserState.showBookmarksHome &&
                    browserState.currentUrl.startsWith(bookmark.url)
                Surface(
                  onClick = { onNavigate(bookmark.url) },
                  shape = CircleShape,
                  color =
                    if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    else ShellTheme.colors.surfaceSubtle,
                  border =
                    BorderStroke(
                      1.dp,
                      if (active) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                    ),
                  modifier = Modifier.testTag("browser_bookmark_chip_${bookmark.id}"),
                ) {
                  Text(
                    text = bookmark.title,
                    style = ShellCodeTextStyles.toolBadge,
                    color =
                      if (active) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                  )
                }
              }
            }
          }

          if (browserState.isLoading) {
            LinearProgressIndicator(
              progress = { (browserState.progress / 100f).coerceIn(0.05f, 1f) },
              modifier = Modifier.fillMaxWidth().height(2.dp),
            )
          }
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        }
      }

      if (browserState.securityWarning != null) {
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
              text = browserState.securityWarning,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.dangerAccent,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onSecurityWarning(null) }) {
              Text("Dismiss")
            }
          }
        }
      }

      // Main Content Area: Bookmarks Hub or Embedded WebView
      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (browserState.showBookmarksHome) {
          BrowserBookmarksHome(
            bookmarks = allBookmarks,
            onSelectBookmark = { onNavigate(it.url) },
            onCloseHome = { onToggleBookmarksHome(false) },
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          RealEmbeddedBrowserWebView(
            targetUrl = browserState.currentUrl,
            reloadToken = browserState.reloadToken,
            isDesktopMode = browserState.isDesktopMode,
            onWebViewReady = { webViewRef = it },
            onNavigationMetaChanged = onNavigationMetaChanged,
            onSecurityWarning = onSecurityWarning,
            modifier = Modifier.fillMaxSize().testTag("browser_webview"),
          )

          val navErr = browserState.navigationError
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
                    onReload()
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

@Composable
private fun BrowserBookmarksHome(
  bookmarks: List<BrowserBookmark>,
  onSelectBookmark: (BrowserBookmark) -> Unit,
  onCloseHome: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(16.dp).testTag("browser_bookmarks_home"),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(
          text = "Workspace Browser",
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "Sign in to external platforms or test local servers directly",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
      }
      Button(
        onClick = onCloseHome,
        shape = CircleShape,
      ) {
        Text("Return")
      }
    }

    LazyVerticalGrid(
      columns = GridCells.Adaptive(minSize = 160.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.weight(1f).fillMaxWidth(),
    ) {
      items(items = bookmarks, key = { it.id }) { bookmark ->
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier =
            Modifier.fillMaxWidth()
              .clickable { onSelectBookmark(bookmark) }
              .testTag("browser_home_card_${bookmark.id}"),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = bookmark.title,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = bookmark.subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
              text = bookmark.url,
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RealEmbeddedBrowserWebView(
  targetUrl: String,
  reloadToken: Long,
  isDesktopMode: Boolean,
  onWebViewReady: (WebView?) -> Unit,
  onNavigationMetaChanged: (
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  ) -> Unit,
  onSecurityWarning: (String?) -> Unit,
  modifier: Modifier = Modifier,
) {
  var webViewInstance by remember { mutableStateOf<WebView?>(null) }
  var lastLoadedKey by remember { mutableStateOf("") }
  var lastDesktopMode by remember { mutableStateOf(isDesktopMode) }

  DisposableEffect(Unit) {
    onDispose {
      onWebViewReady(null)
      webViewInstance?.apply {
        stopLoading()
        destroy()
      }
      webViewInstance = null
    }
  }

  AndroidView(
    factory = { ctx ->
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
          userAgentString = buildBrowserUserAgent(isDesktopMode)
        }

        runCatching {
          val cookies = CookieManager.getInstance()
          cookies.setAcceptCookie(true)
          cookies.setAcceptThirdPartyCookies(this, true)
        }

        webChromeClient =
          object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
              onNavigationMetaChanged(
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
              val parentWebView = view ?: return false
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
                          is ValidatedBrowserTarget.Allowed -> {
                            parentWebView.loadUrl(validated.url)
                          }
                          is ValidatedBrowserTarget.Blocked -> {
                            onSecurityWarning(validated.reason)
                          }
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
                  onSecurityWarning(null)
                  false
                }
                is ValidatedBrowserTarget.Blocked -> {
                  onSecurityWarning(validated.reason)
                  true
                }
              }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
              onNavigationMetaChanged(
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
              runCatching { CookieManager.getInstance().flush() }
              onNavigationMetaChanged(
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
              onSecurityWarning("Browser renderer restarted after memory pressure; reload page.")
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

        webViewInstance = this
        onWebViewReady(this)
      }
    },
    update = { webView ->
      onWebViewReady(webView)
      if (lastDesktopMode != isDesktopMode) {
        lastDesktopMode = isDesktopMode
        webView.settings.useWideViewPort = isDesktopMode
        webView.settings.loadWithOverviewMode = isDesktopMode
        webView.settings.userAgentString = buildBrowserUserAgent(isDesktopMode)
      }
      val desiredKey = "$targetUrl#$reloadToken"
      if (desiredKey != lastLoadedKey) {
        when (val validated = BrowserUrlValidator.validateNavigationUrl(targetUrl)) {
          is ValidatedBrowserTarget.Allowed -> {
            lastLoadedKey = desiredKey
            webView.loadUrl(validated.url)
          }
          is ValidatedBrowserTarget.Blocked -> {
            onSecurityWarning(validated.reason)
          }
        }
      }
    },
    modifier = modifier,
  )
}

private fun buildBrowserUserAgent(isDesktopMode: Boolean): String =
  if (isDesktopMode) {
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
  } else {
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
  }
