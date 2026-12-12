package com.shellpilot.app.data.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Message
import android.os.Process
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.shellpilot.app.domain.browser.BrowserAutomationPort
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.domain.model.AccessibilityElementRef
import com.shellpilot.app.domain.model.BrowserAssertCleanResult
import com.shellpilot.app.domain.model.BrowserConsoleEntry
import com.shellpilot.app.domain.model.BrowserDiagnosticsBundle
import com.shellpilot.app.domain.model.BrowserNetworkErrorEntry
import com.shellpilot.app.domain.model.BrowserPageErrorEntry
import com.shellpilot.app.domain.model.BrowserState
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

interface BrowserTabUiCallbacks {
  fun onNavigationMetaChanged(
    tabId: String,
    currentUrl: String,
    pageTitle: String,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    navigationError: String?,
  )

  fun onSecurityWarning(tabId: String, message: String?)
  fun onOpenUrlInNewTab(url: String)
}

/**
 * Abstraction over a live browser page session.
 * Production uses [AndroidWebViewDriver] attached to ShellPilot's embedded Chromium WebView;
 * JVM unit tests can plug in a deterministic test driver.
 */
interface BrowserPageDriver {
  val cdpEndpointHint: String
  suspend fun navigate(tabId: String, url: String): Result<Unit>
  suspend fun evaluateJavascript(tabId: String, script: String): Result<String>
  suspend fun captureScreenshotBase64(tabId: String, fullPage: Boolean): Result<Pair<String, String>>
  suspend fun currentMeta(tabId: String): Pair<String, String>
}

/**
 * Persistent CDP-bridged Browser Controller Service attached directly to ShellPilot's
 * embedded Chromium WebView engine. Manages multi-tab WebView sessions, console/page/network
 * telemetry listeners, Accessibility Tree [ref=eN] snapshots, visual screenshots, and
 * Observe -> Act -> Verify actions.
 */
class BrowserControllerService(
  private val appContext: Context? = null,
  private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  private val customDriver: BrowserPageDriver? = null,
  private val settleDelayMs: Long = DEFAULT_SETTLE_DELAY_MS,
  private val onAgentNavigatedActiveTab: ((tabId: String, url: String, title: String) -> Unit)? = null,
) : BrowserAutomationPort {

  private val idGen = AtomicLong(1L)
  private val debuggingEnabledOnce = AtomicBoolean(false)
  private val sessionsByTab = ConcurrentHashMap<String, TabTelemetryState>()
  private val webViewsByTab = ConcurrentHashMap<String, ManagedTabWebView>()

  @Volatile
  var activeTabId: String = BrowserState.DEFAULT_TAB_ID
    private set

  @Volatile
  private var uiCallbacks: BrowserTabUiCallbacks? = null

  @Volatile
  private var agentNavigationListener: ((tabId: String, url: String, title: String) -> Unit)? =
    onAgentNavigatedActiveTab

  private val defaultDriver = AndroidWebViewDriver()
  private val driver: BrowserPageDriver
    get() = customDriver ?: defaultDriver

  fun setUiCallbacks(callbacks: BrowserTabUiCallbacks?) {
    uiCallbacks = callbacks
  }

  fun setAgentNavigationListener(listener: ((tabId: String, url: String, title: String) -> Unit)?) {
    agentNavigationListener = listener
  }

  fun setActiveTab(tabId: String) {
    if (tabId.isNotBlank()) {
      activeTabId = tabId
      ensureTelemetrySession(tabId)
    }
  }

  override fun currentActiveUrl(): String {
    val tabId = activeTabId
    val sessionUrl = sessionsByTab[tabId]?.lastUrl.orEmpty()
    if (sessionUrl.isNotBlank()) return sessionUrl
    return webViewsByTab[tabId]?.webView?.url.orEmpty()
  }

  fun updateTabDesktopMode(tabId: String, desktopMode: Boolean) {
    val existing = webViewsByTab[tabId] ?: return
    applyDesktopModeIfChanged(existing.webView, desktopMode)
  }

  fun ensureWebContentsDebuggingEnabled() {
    if (debuggingEnabledOnce.compareAndSet(false, true)) {
      runCatching {
        WebView.setWebContentsDebuggingEnabled(true)
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  fun obtainWebViewForTab(
    tabId: String,
    hostContext: Context,
    desktopMode: Boolean,
  ): WebView {
    WebViewSanitizer.sanitize(hostContext)
    ensureWebContentsDebuggingEnabled()
    ensureTelemetrySession(tabId)

    val existing = webViewsByTab[tabId]
    if (existing != null) {
      existing.contextWrapper.baseContext = hostContext
      detachFromParent(existing.webView)
      applyDesktopModeIfChanged(existing.webView, desktopMode)
      return existing.webView
    }

    val contextWrapper = MutableContextWrapper(hostContext)
    val webView =
      WebView(contextWrapper).apply {
        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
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
          useWideViewPort = desktopMode
          loadWithOverviewMode = desktopMode
          userAgentString = buildBrowserUserAgent(desktopMode)
        }

        runCatching {
          val cookies = CookieManager.getInstance()
          cookies.setAcceptCookie(true)
          cookies.setAcceptThirdPartyCookies(this, true)
        }

        addJavascriptInterface(TabJsBridge(tabId), JS_BRIDGE_NAME)

        webChromeClient =
          object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
              if (consoleMessage != null) {
                val level = consoleMessage.messageLevel()
                if (level == ConsoleMessage.MessageLevel.ERROR ||
                  level == ConsoleMessage.MessageLevel.WARNING
                ) {
                  recordConsoleEvent(
                    tabId = tabId,
                    level = level.name.lowercase(),
                    message = consoleMessage.message().orEmpty(),
                    source = consoleMessage.sourceId().orEmpty(),
                    lineNumber = consoleMessage.lineNumber(),
                  )
                }
              }
              return true
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
              val url = view?.url.orEmpty()
              val title = view?.title.orEmpty()
              if (url.isNotBlank()) {
                val session = ensureTelemetrySession(tabId)
                session.lastUrl = url
                if (title.isNotBlank()) session.lastTitle = title
              }
              uiCallbacks?.onNavigationMetaChanged(
                tabId = tabId,
                currentUrl = url,
                pageTitle = title,
                isLoading = newProgress < 100,
                progress = newProgress,
                canGoBack = view?.canGoBack() == true,
                canGoForward = view?.canGoForward() == true,
                navigationError = null,
              )
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
              val cleanTitle = title.orEmpty()
              if (cleanTitle.isNotBlank()) {
                ensureTelemetrySession(tabId).lastTitle = cleanTitle
              }
              uiCallbacks?.onNavigationMetaChanged(
                tabId = tabId,
                currentUrl = view?.url.orEmpty(),
                pageTitle = cleanTitle,
                isLoading = false,
                progress = view?.progress ?: 100,
                canGoBack = view?.canGoBack() == true,
                canGoForward = view?.canGoForward() == true,
                navigationError = null,
              )
            }

            override fun onCreateWindow(
              view: WebView?,
              isDialog: Boolean,
              isUserGesture: Boolean,
              resultMsg: Message?,
            ): Boolean {
              val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
              val popupDestroyed = java.util.concurrent.atomic.AtomicBoolean(false)
              lateinit var popupHelper: WebView
              val destroyPopupOnce = {
                if (popupDestroyed.compareAndSet(false, true)) {
                  runCatching {
                    detachFromParent(popupHelper)
                    popupHelper.stopLoading()
                    popupHelper.destroy()
                  }
                }
              }
              popupHelper =
                WebView(appContext ?: contextWrapper).apply {
                  webChromeClient =
                    object : WebChromeClient() {
                      override fun onCloseWindow(window: WebView?) {
                        destroyPopupOnce()
                      }
                    }
                  webViewClient =
                    object : WebViewClient() {
                      override fun shouldOverrideUrlLoading(
                        popup: WebView?,
                        request: WebResourceRequest?,
                      ): Boolean {
                        val candidate = request?.url?.toString().orEmpty()
                        when (val validated = BrowserUrlValidator.validateNavigationUrl(candidate)) {
                          is ValidatedBrowserTarget.Allowed -> {
                            uiCallbacks?.onOpenUrlInNewTab(validated.url)
                          }
                          is ValidatedBrowserTarget.Blocked -> {
                            uiCallbacks?.onSecurityWarning(tabId, validated.reason)
                          }
                        }
                        destroyPopupOnce()
                        return true
                      }

                      override fun onRenderProcessGone(
                        popup: WebView?,
                        detail: RenderProcessGoneDetail?,
                      ): Boolean {
                        destroyPopupOnce()
                        return true
                      }
                    }
                  postDelayed({ destroyPopupOnce() }, 10_000L)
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
                  uiCallbacks?.onSecurityWarning(tabId, null)
                  false
                }
                is ValidatedBrowserTarget.Blocked -> {
                  uiCallbacks?.onSecurityWarning(tabId, validated.reason)
                  true
                }
              }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
              val cleanUrl = url.orEmpty()
              ensureTelemetrySession(tabId).lastUrl = cleanUrl
              view?.evaluateJavascript(TELEMETRY_HOOK_JS, null)
              uiCallbacks?.onNavigationMetaChanged(
                tabId = tabId,
                currentUrl = cleanUrl,
                pageTitle = view?.title.orEmpty(),
                isLoading = true,
                progress = 15,
                canGoBack = view?.canGoBack() == true,
                canGoForward = view?.canGoForward() == true,
                navigationError = null,
              )
            }

            override fun onPageFinished(view: WebView?, url: String?) {
              runCatching { CookieManager.getInstance().flush() }
              val cleanUrl = url.orEmpty()
              val cleanTitle = view?.title.orEmpty()
              val session = ensureTelemetrySession(tabId)
              if (cleanUrl.isNotBlank()) session.lastUrl = cleanUrl
              if (cleanTitle.isNotBlank()) session.lastTitle = cleanTitle
              view?.evaluateJavascript(TELEMETRY_HOOK_JS, null)
              session.pendingLoad?.complete(Unit)
              uiCallbacks?.onNavigationMetaChanged(
                tabId = tabId,
                currentUrl = cleanUrl,
                pageTitle = cleanTitle,
                isLoading = false,
                progress = 100,
                canGoBack = view?.canGoBack() == true,
                canGoForward = view?.canGoForward() == true,
                navigationError = null,
              )
            }

            override fun onReceivedHttpError(
              view: WebView?,
              request: WebResourceRequest?,
              errorResponse: WebResourceResponse?,
            ) {
              val status = errorResponse?.statusCode ?: return
              if (status >= 400) {
                recordNetworkError(
                  tabId = tabId,
                  url = request?.url?.toString().orEmpty(),
                  method = request?.method ?: "GET",
                  statusCode = status,
                  errorMessage = errorResponse.reasonPhrase ?: "HTTP $status",
                )
              }
            }

            override fun onReceivedError(
              view: WebView?,
              request: WebResourceRequest?,
              error: WebResourceError?,
            ) {
              val errDesc = error?.description?.toString() ?: "Network request failed"
              val reqUrl = request?.url?.toString().orEmpty()
              recordNetworkError(
                tabId = tabId,
                url = reqUrl,
                method = request?.method ?: "GET",
                statusCode = null,
                errorMessage = errDesc,
              )
              if (request?.isForMainFrame == true) {
                ensureTelemetrySession(tabId).pendingLoad?.complete(Unit)
                uiCallbacks?.onNavigationMetaChanged(
                  tabId = tabId,
                  currentUrl = view?.url.orEmpty(),
                  pageTitle = view?.title.orEmpty(),
                  isLoading = false,
                  progress = 100,
                  canGoBack = view?.canGoBack() == true,
                  canGoForward = view?.canGoForward() == true,
                  navigationError = errDesc,
                )
              }
            }

            override fun onRenderProcessGone(
              view: WebView?,
              detail: RenderProcessGoneDetail?,
            ): Boolean {
              uiCallbacks?.onSecurityWarning(
                tabId,
                "Browser renderer restarted after memory pressure; reload page.",
              )
              webViewsByTab.remove(tabId)
              runCatching {
                detachFromParent(view)
                view?.destroy()
              }
              return true
            }
          }
      }

    webViewsByTab[tabId] = ManagedTabWebView(webView, contextWrapper)
    return webView
  }

  fun releaseAttachedUiContext(tabId: String, webView: WebView?) {
    val managed = webViewsByTab[tabId] ?: return
    if (webView == null || managed.webView === webView) {
      appContext?.let { managed.contextWrapper.baseContext = it }
      detachFromParent(managed.webView)
    }
  }

  fun destroyTab(tabId: String) {
    sessionsByTab.remove(tabId)
    val managed = webViewsByTab.remove(tabId) ?: return
    runCatching {
      managed.webView.stopLoading()
      managed.webView.removeJavascriptInterface(JS_BRIDGE_NAME)
      detachFromParent(managed.webView)
      managed.webView.destroy()
    }
  }

  fun resetLogsForTab(tabId: String = activeTabId) {
    val session = ensureTelemetrySession(tabId)
    synchronized(session.lock) {
      session.consoleErrors.clear()
      session.pageErrors.clear()
      session.networkErrors.clear()
      session.lastObservedLogId = 0L
    }
  }

  fun recordConsoleEvent(
    tabId: String = activeTabId,
    level: String,
    message: String,
    source: String = "",
    lineNumber: Int = 0,
  ) {
    val cleanLevel = level.trim().lowercase()
    val cleanMsg = message.trim()
    if (cleanMsg.isEmpty()) return
    val session = ensureTelemetrySession(tabId)
    val id = idGen.incrementAndGet()
    synchronized(session.lock) {
      session.consoleErrors.add(
        BrowserConsoleEntry(
          id = id,
          level = cleanLevel,
          message = cleanMsg.take(1_000),
          source = source.take(240),
          lineNumber = lineNumber,
        )
      )
      trimList(session.consoleErrors, MAX_LOG_HISTORY)
    }
  }

  fun recordPageError(
    tabId: String = activeTabId,
    message: String,
    stack: String = "",
  ) {
    val cleanMsg = message.trim()
    if (cleanMsg.isEmpty()) return
    val session = ensureTelemetrySession(tabId)
    val id = idGen.incrementAndGet()
    synchronized(session.lock) {
      session.pageErrors.add(
        BrowserPageErrorEntry(
          id = id,
          message = cleanMsg.take(1_000),
          stack = stack.take(1_500),
        )
      )
      trimList(session.pageErrors, MAX_LOG_HISTORY)
    }
  }

  fun recordNetworkError(
    tabId: String = activeTabId,
    url: String,
    method: String = "GET",
    statusCode: Int? = null,
    errorMessage: String = "",
  ) {
    val session = ensureTelemetrySession(tabId)
    val id = idGen.incrementAndGet()
    synchronized(session.lock) {
      session.networkErrors.add(
        BrowserNetworkErrorEntry(
          id = id,
          url = url.take(600),
          method = method.uppercase(),
          statusCode = statusCode,
          errorMessage = errorMessage.take(600),
        )
      )
      trimList(session.networkErrors, MAX_LOG_HISTORY)
    }
  }

  override suspend fun navigate(url: String): Result<BrowserDiagnosticsBundle> {
    val tabId = activeTabId
    val validated = BrowserUrlValidator.normalizeAddressBarInput(url)
    if (validated is ValidatedBrowserTarget.Blocked) {
      return Result.failure(IllegalArgumentException(validated.reason))
    }
    val targetUrl = (validated as ValidatedBrowserTarget.Allowed).url
    val session = ensureTelemetrySession(tabId)
    session.lastUrl = targetUrl

    val navRes = driver.navigate(tabId, targetUrl)
    if (navRes.isFailure) {
      return Result.failure(navRes.exceptionOrNull() ?: IllegalStateException("Navigation failed."))
    }

    if (settleDelayMs > 0L) delay(settleDelayMs)
    val bundleResult = observe(fullPageScreenshot = false)
    bundleResult.onSuccess { bundle ->
      agentNavigationListener?.invoke(tabId, bundle.url.ifBlank { targetUrl }, bundle.title)
    }
    return bundleResult
  }

  override suspend fun observe(fullPageScreenshot: Boolean): Result<BrowserDiagnosticsBundle> {
    val tabId = activeTabId
    val snapResult = snapshotInternal(tabId, includeScreenshot = true, fullPage = fullPageScreenshot)
    return snapResult
  }

  override suspend fun snapshot(): Result<BrowserDiagnosticsBundle> {
    return snapshotInternal(activeTabId, includeScreenshot = false, fullPage = false)
  }

  override suspend fun screenshot(fullPage: Boolean): Result<Pair<String, String>> {
    return driver.captureScreenshotBase64(activeTabId, fullPage)
  }

  override suspend fun click(refId: String): Result<BrowserDiagnosticsBundle> {
    val tabId = activeTabId
    val normalizedRef = normalizeRefId(refId)
      ?: return Result.failure(IllegalArgumentException("Invalid element ref_id '$refId'. Expected e1, e2, ..."))

    val clickJs = buildClickJs(normalizedRef)
    val rawResult = driver.evaluateJavascript(tabId, clickJs).getOrElse { return Result.failure(it) }
    val parsed = runCatching { JSONObject(unwrapJsString(rawResult)) }.getOrNull()
    if (parsed == null || !parsed.optBoolean("ok", false)) {
      val err = parsed?.optString("error")?.ifBlank { null } ?: "Element [$normalizedRef] not found in current DOM snapshot. Call browser_observe() first."
      return Result.failure(IllegalStateException(err))
    }

    awaitSettleAfterInteraction(tabId)
    return observe(fullPageScreenshot = false)
  }

  override suspend fun type(
    refId: String,
    text: String,
    submit: Boolean,
  ): Result<BrowserDiagnosticsBundle> {
    val tabId = activeTabId
    val normalizedRef = normalizeRefId(refId)
      ?: return Result.failure(IllegalArgumentException("Invalid element ref_id '$refId'. Expected e1, e2, ..."))

    val typeJs = buildTypeJs(normalizedRef, text, submit)
    val rawResult = driver.evaluateJavascript(tabId, typeJs).getOrElse { return Result.failure(it) }
    val parsed = runCatching { JSONObject(unwrapJsString(rawResult)) }.getOrNull()
    if (parsed == null || !parsed.optBoolean("ok", false)) {
      val err = parsed?.optString("error")?.ifBlank { null } ?: "Input element [$normalizedRef] not found."
      return Result.failure(IllegalStateException(err))
    }

    awaitSettleAfterInteraction(tabId)
    return observe(fullPageScreenshot = false)
  }

  override suspend fun scroll(direction: String, amount: Int): Result<BrowserDiagnosticsBundle> {
    val tabId = activeTabId
    val normalizedDir = direction.trim().lowercase()
    if (normalizedDir !in setOf("up", "down", "left", "right", "top", "bottom")) {
      return Result.failure(
        IllegalArgumentException("Unsupported scroll direction '$direction'. Use up, down, left, right, top, or bottom.")
      )
    }
    val safeAmount = amount.coerceIn(1, 10_000)
    val scrollJs = buildScrollJs(normalizedDir, safeAmount)
    driver.evaluateJavascript(tabId, scrollJs).getOrElse { return Result.failure(it) }
    if (settleDelayMs > 0L) delay(minOf(settleDelayMs, 250L))
    return observe(fullPageScreenshot = false)
  }

  override suspend fun evaluate(jsExpression: String): Result<String> {
    val expr = jsExpression.trim()
    if (expr.isEmpty()) {
      return Result.failure(IllegalArgumentException("js_expression cannot be blank."))
    }
    if (expr.length > MAX_EVAL_EXPRESSION_CHARS) {
      return Result.failure(IllegalArgumentException("js_expression exceeds safety length limit."))
    }
    val lower = expr.lowercase()
    if (BLOCKED_EVAL_PATTERNS.any { lower.contains(it) }) {
      return Result.failure(
        SecurityException("Blocked potentially mutating or credential-accessing JS expression in read-only browser_evaluate.")
      )
    }
    val wrapped =
      """
      (function() {
        'use strict';
        try {
          var __res = (function() { return ($expr); })();
          return JSON.stringify({ ok: true, result: __res === undefined ? null : __res });
        } catch (err) {
          return JSON.stringify({ ok: false, error: String(err && err.message ? err.message : err) });
        }
      })()
      """.trimIndent()
    val raw = driver.evaluateJavascript(activeTabId, wrapped).getOrElse { return Result.failure(it) }
    val jsonStr = unwrapJsString(raw)
    val obj = runCatching { JSONObject(jsonStr) }.getOrNull()
    return if (obj != null && obj.optBoolean("ok", false)) {
      Result.success(jsonStr)
    } else {
      Result.failure(
        IllegalStateException(obj?.optString("error")?.ifBlank { null } ?: "JS evaluation failed: $jsonStr")
      )
    }
  }

  override suspend fun assertClean(): BrowserAssertCleanResult {
    val session = ensureTelemetrySession(activeTabId)
    return synchronized(session.lock) {
      val consoleErrs = session.consoleErrors.filter { it.level == "error" || it.level == "uncaught" }
      val pageErrs = session.pageErrors.toList()
      val net5xx = session.networkErrors.filter { (it.statusCode ?: 0) >= 500 }
      val net4xxOrFailed = session.networkErrors.filter { it.statusCode == null || it.statusCode in 400..499 }

      val messages = buildList {
        consoleErrs.forEach { add("console.${it.level}: ${it.message}") }
        pageErrs.forEach { add("pageerror: ${it.message}") }
        net5xx.forEach { add("http_${it.statusCode}: ${it.method} ${it.url}") }
        net4xxOrFailed.filter { it.statusCode == null }.forEach {
          add("requestfailed: ${it.method} ${it.url} (${it.errorMessage})")
        }
      }

      val failedRequestsCount = net4xxOrFailed.count { it.statusCode == null }
      val clean =
        consoleErrs.isEmpty() &&
          pageErrs.isEmpty() &&
          net5xx.isEmpty() &&
          failedRequestsCount == 0

      BrowserAssertCleanResult(
        clean = clean,
        consoleErrorCount = consoleErrs.size,
        pageErrorCount = pageErrs.size,
        network5xxCount = net5xx.size,
        network4xxOrFailedCount = net4xxOrFailed.size,
        errors = messages,
      )
    }
  }

  private suspend fun snapshotInternal(
    tabId: String,
    includeScreenshot: Boolean,
    fullPage: Boolean,
  ): Result<BrowserDiagnosticsBundle> {
    val session = ensureTelemetrySession(tabId)
    val rawSnap =
      driver.evaluateJavascript(tabId, SNAPSHOT_JS)
        .getOrElse { return Result.failure(it) }

    val unwrapped = unwrapJsString(rawSnap)
    val json =
      runCatching { JSONObject(unwrapped) }.getOrNull()
        ?: return Result.failure(IllegalStateException("Failed to parse Accessibility Tree snapshot."))

    val (metaUrl, metaTitle) = driver.currentMeta(tabId)
    val url = json.optString("url").ifBlank { metaUrl.ifBlank { session.lastUrl } }
    val title = json.optString("title").ifBlank { metaTitle.ifBlank { session.lastTitle } }
    val treeText = json.optString("tree", "(empty document)")
    val elementsArr = json.optJSONArray("elements") ?: JSONArray()
    val elements =
      buildList(elementsArr.length()) {
        for (i in 0 until elementsArr.length()) {
          val el = elementsArr.optJSONObject(i) ?: continue
          add(
            AccessibilityElementRef(
              refId = el.optString("ref_id"),
              role = el.optString("role"),
              label = el.optString("label"),
              text = el.optString("text"),
              tagName = el.optString("tag"),
              value = if (el.has("value") && !el.isNull("value")) el.optString("value") else null,
              checked = if (el.has("checked") && !el.isNull("checked")) el.optBoolean("checked") else null,
              disabled = el.optBoolean("disabled", false),
              href = if (el.has("href") && !el.isNull("href")) el.optString("href") else null,
            )
          )
        }
      }

    val screenshotPair =
      if (includeScreenshot) {
        driver.captureScreenshotBase64(tabId, fullPage).getOrNull()
      } else {
        null
      }

    val (recentConsole, recentPage, recentNet) =
      synchronized(session.lock) {
        val cursor = session.lastObservedLogId
        val console = session.consoleErrors.filter { it.id > cursor }
        val page = session.pageErrors.filter { it.id > cursor }
        val net = session.networkErrors.filter { it.id > cursor }
        val maxSeen =
          maxOf(
            cursor,
            console.maxOfOrNull { it.id } ?: 0L,
            page.maxOfOrNull { it.id } ?: 0L,
            net.maxOfOrNull { it.id } ?: 0L,
          )
        session.lastObservedLogId = maxSeen
        Triple(console, page, net)
      }

    return Result.success(
      BrowserDiagnosticsBundle(
        tabId = tabId,
        url = url,
        title = title,
        accessibilityTreeText = treeText,
        elements = elements,
        recentConsoleErrors = recentConsole,
        recentPageErrors = recentPage,
        recentNetworkErrors = recentNet,
        screenshotBase64 = screenshotPair?.first,
        screenshotMimeType = screenshotPair?.second ?: "image/jpeg",
        cdpEndpointHint = driver.cdpEndpointHint,
      )
    )
  }

  private suspend fun awaitSettleAfterInteraction(tabId: String) {
    val session = ensureTelemetrySession(tabId)
    val deferred = session.pendingLoad
    if (deferred != null && !deferred.isCompleted) {
      withTimeoutOrNull(4_000L) { deferred.await() }
    }
    if (settleDelayMs > 0L) delay(settleDelayMs)
  }

  private fun ensureTelemetrySession(tabId: String): TabTelemetryState =
    sessionsByTab.getOrPut(tabId) { TabTelemetryState(tabId) }

  private fun detachFromParent(view: View?) {
    (view?.parent as? ViewGroup)?.removeView(view)
  }

  private fun applyDesktopModeIfChanged(webView: WebView, desktopMode: Boolean) {
    val desiredUa = buildBrowserUserAgent(desktopMode)
    if (webView.settings.useWideViewPort != desktopMode || webView.settings.userAgentString != desiredUa) {
      webView.settings.useWideViewPort = desktopMode
      webView.settings.loadWithOverviewMode = desktopMode
      webView.settings.userAgentString = desiredUa
    }
  }

  private inner class TabJsBridge(private val tabId: String) {
    @JavascriptInterface
    fun onConsoleError(level: String?, message: String?) {
      recordConsoleEvent(
        tabId = tabId,
        level = level ?: "error",
        message = message.orEmpty(),
        source = "page-console",
      )
    }

    @JavascriptInterface
    fun onPageError(message: String?, stack: String?) {
      recordPageError(
        tabId = tabId,
        message = message.orEmpty(),
        stack = stack.orEmpty(),
      )
    }

    @JavascriptInterface
    fun onNetworkError(url: String?, method: String?, status: Int, errorMessage: String?) {
      recordNetworkError(
        tabId = tabId,
        url = url.orEmpty(),
        method = method ?: "FETCH",
        statusCode = status.takeIf { it > 0 },
        errorMessage = errorMessage.orEmpty(),
      )
    }
  }

  private inner class AndroidWebViewDriver : BrowserPageDriver {
    override val cdpEndpointHint: String
      get() = "localabstract:webview_devtools_remote_${Process.myPid()}"

    override suspend fun navigate(tabId: String, url: String): Result<Unit> =
      withContext(mainDispatcher) {
        runCatching {
          val webView = getOrCreateSessionWebView(tabId)
          val session = ensureTelemetrySession(tabId)
          val loadDeferred = CompletableDeferred<Unit>()
          session.pendingLoad = loadDeferred
          webView.loadUrl(url)
          if (url != BrowserState.NEW_TAB_URL) {
            withTimeoutOrNull(NAVIGATION_TIMEOUT_MS) { loadDeferred.await() }
          }
          Unit
        }
      }

    override suspend fun evaluateJavascript(tabId: String, script: String): Result<String> =
      withContext(mainDispatcher) {
        runCatching {
          val webView = getOrCreateSessionWebView(tabId)
          val result =
            withTimeoutOrNull(JS_EVAL_TIMEOUT_MS) {
              suspendCancellableCoroutine<String?> { cont ->
                webView.evaluateJavascript(script) { value ->
                  if (cont.isActive) cont.resume(value)
                }
              }
            } ?: throw IllegalStateException("Timed out evaluating script in WebView.")
          result
        }
      }

    override suspend fun captureScreenshotBase64(
      tabId: String,
      fullPage: Boolean,
    ): Result<Pair<String, String>> =
      withContext(mainDispatcher) {
        runCatching {
          val webView = getOrCreateSessionWebView(tabId)
          ensureMeasuredForCapture(webView)
          val targetW = webView.width.coerceAtLeast(DEFAULT_OFFSCREEN_WIDTH)
          val contentH =
            if (fullPage) {
              @Suppress("DEPRECATION")
              val scaled = (webView.contentHeight * webView.scale).toInt()
              scaled.coerceIn(webView.height.coerceAtLeast(DEFAULT_OFFSCREEN_HEIGHT), MAX_FULLPAGE_CAPTURE_HEIGHT)
            } else {
              webView.height.coerceAtLeast(DEFAULT_OFFSCREEN_HEIGHT)
            }

          val rawBitmap = Bitmap.createBitmap(targetW, contentH, Bitmap.Config.ARGB_8888)
          val canvas = Canvas(rawBitmap)
          if (!fullPage) {
            canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
          }
          webView.draw(canvas)

          val finalBitmap =
            if (rawBitmap.width > MAX_SCREENSHOT_WIDTH) {
              val ratio = MAX_SCREENSHOT_WIDTH.toFloat() / rawBitmap.width.toFloat()
              val scaledH = (rawBitmap.height * ratio).toInt().coerceAtLeast(1)
              Bitmap.createScaledBitmap(rawBitmap, MAX_SCREENSHOT_WIDTH, scaledH, true).also {
                if (it !== rawBitmap) rawBitmap.recycle()
              }
            } else {
              rawBitmap
            }

          val out = ByteArrayOutputStream()
          finalBitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
          finalBitmap.recycle()
          val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
          encoded to "image/jpeg"
        }
      }

    override suspend fun currentMeta(tabId: String): Pair<String, String> =
      withContext(mainDispatcher) {
        val webView = webViewsByTab[tabId]?.webView
        (webView?.url.orEmpty()) to (webView?.title.orEmpty())
      }

    private fun getOrCreateSessionWebView(tabId: String): WebView {
      webViewsByTab[tabId]?.let { return it.webView }
      val ctx =
        appContext
          ?: throw IllegalStateException(
            "Android Context unavailable to initialize WebView for tab '$tabId'."
          )
      return obtainWebViewForTab(tabId = tabId, hostContext = ctx, desktopMode = false)
    }

    private fun ensureMeasuredForCapture(webView: WebView) {
      if (webView.width > 0 && webView.height > 0) return
      val widthSpec = View.MeasureSpec.makeMeasureSpec(DEFAULT_OFFSCREEN_WIDTH, View.MeasureSpec.EXACTLY)
      val heightSpec = View.MeasureSpec.makeMeasureSpec(DEFAULT_OFFSCREEN_HEIGHT, View.MeasureSpec.EXACTLY)
      webView.measure(widthSpec, heightSpec)
      webView.layout(0, 0, DEFAULT_OFFSCREEN_WIDTH, DEFAULT_OFFSCREEN_HEIGHT)
    }
  }

  private data class ManagedTabWebView(
    val webView: WebView,
    val contextWrapper: MutableContextWrapper,
  )

  private class TabTelemetryState(val tabId: String) {
    val lock = Any()
    val consoleErrors = mutableListOf<BrowserConsoleEntry>()
    val pageErrors = mutableListOf<BrowserPageErrorEntry>()
    val networkErrors = mutableListOf<BrowserNetworkErrorEntry>()
    var lastObservedLogId: Long = 0L
    @Volatile var lastUrl: String = BrowserState.NEW_TAB_URL
    @Volatile var lastTitle: String = "New Tab"
    @Volatile var pendingLoad: CompletableDeferred<Unit>? = null
  }

  companion object {
    private const val JS_BRIDGE_NAME = "ShellPilotBridge"
    private const val MAX_LOG_HISTORY = 200
    private const val DEFAULT_SETTLE_DELAY_MS = 250L
    private const val NAVIGATION_TIMEOUT_MS = 15_000L
    private const val JS_EVAL_TIMEOUT_MS = 5_000L
    private const val DEFAULT_OFFSCREEN_WIDTH = 412
    private const val DEFAULT_OFFSCREEN_HEIGHT = 844
    private const val MAX_FULLPAGE_CAPTURE_HEIGHT = 3_600
    private const val MAX_SCREENSHOT_WIDTH = 720
    private const val SCREENSHOT_JPEG_QUALITY = 75
    private const val MAX_EVAL_EXPRESSION_CHARS = 4_000

    private val BLOCKED_EVAL_PATTERNS =
      listOf("document.cookie", "localstorage.clear", "sessionstorage.clear", "indexeddb.deletedatabase")

    fun buildBrowserUserAgent(isDesktopMode: Boolean): String =
      if (isDesktopMode) {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
      } else {
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
      }

    internal fun normalizeRefId(raw: String): String? {
      val trimmed = raw.trim()
        .removePrefix("[")
        .removeSuffix("]")
        .removePrefix("ref=")
        .trim()
      return if (Regex("^e\\d+$").matches(trimmed)) trimmed else null
    }

    internal fun unwrapJsString(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
        return runCatching { JSONObject("{\"v\":$trimmed}").getString("v") }.getOrDefault(trimmed)
      }
      return trimmed
    }

    private fun <T> trimList(list: MutableList<T>, maxSize: Int) {
      while (list.size > maxSize) {
        list.removeAt(0)
      }
    }

    internal fun buildClickJs(refId: String): String {
      val safeRef = JSONObject.quote(refId)
      return """
        (function() {
          var map = window.__shellpilotRefs || {};
          var el = map[$safeRef] || document.querySelector('[data-shellpilot-ref=' + $safeRef + ']');
          if (!el) {
            return JSON.stringify({ ok: false, error: 'Element ' + $safeRef + ' not found. Call browser_observe() first.' });
          }
          try { el.scrollIntoView({ block: 'center', inline: 'nearest' }); } catch (_) {}
          try { el.focus(); } catch (_) {}
          if (typeof el.click === 'function') {
            el.click();
          } else {
            el.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
          }
          return JSON.stringify({ ok: true, ref: $safeRef });
        })()
      """.trimIndent()
    }

    internal fun buildTypeJs(refId: String, text: String, submit: Boolean): String {
      val safeRef = JSONObject.quote(refId)
      val safeText = JSONObject.quote(text)
      return """
        (function() {
          var map = window.__shellpilotRefs || {};
          var el = map[$safeRef] || document.querySelector('[data-shellpilot-ref=' + $safeRef + ']');
          if (!el) {
            return JSON.stringify({ ok: false, error: 'Input ' + $safeRef + ' not found. Call browser_observe() first.' });
          }
          try { el.scrollIntoView({ block: 'center', inline: 'nearest' }); } catch (_) {}
          try { el.focus(); } catch (_) {}
          var tag = (el.tagName || '').toLowerCase();
          if (tag === 'input' || tag === 'textarea') {
            var proto = tag === 'textarea' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
            var desc = Object.getOwnPropertyDescriptor(proto, 'value');
            if (desc && desc.set) {
              desc.set.call(el, $safeText);
            } else {
              el.value = $safeText;
            }
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
          } else if (el.isContentEditable) {
            el.textContent = $safeText;
            el.dispatchEvent(new Event('input', { bubbles: true }));
          } else {
            return JSON.stringify({ ok: false, error: 'Element ' + $safeRef + ' is not a text input.' });
          }
          if ($submit) {
            el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
            el.dispatchEvent(new KeyboardEvent('keypress', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
            el.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
            if (el.form) {
              if (typeof el.form.requestSubmit === 'function') {
                el.form.requestSubmit();
              } else {
                el.form.submit();
              }
            }
          }
          return JSON.stringify({ ok: true, ref: $safeRef, submit: $submit });
        })()
      """.trimIndent()
    }

    internal fun buildScrollJs(direction: String, amount: Int): String =
      when (direction) {
        "up" -> "window.scrollBy(0, -$amount); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        "down" -> "window.scrollBy(0, $amount); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        "left" -> "window.scrollBy(-$amount, 0); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        "right" -> "window.scrollBy($amount, 0); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        "top" -> "window.scrollTo(0, 0); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        "bottom" -> "window.scrollTo(0, document.documentElement.scrollHeight || document.body.scrollHeight || 0); JSON.stringify({ok:true,x:window.scrollX,y:window.scrollY});"
        else -> "JSON.stringify({ok:false});"
      }

    val TELEMETRY_HOOK_JS: String = """
      (function() {
        if (window.__shellpilotHooked) return;
        window.__shellpilotHooked = true;
        var bridge = window.ShellPilotBridge;
        if (!bridge) return;
        window.addEventListener('error', function(ev) {
          try {
            var msg = (ev && ev.message) ? ev.message : 'Uncaught window error';
            var stack = (ev && ev.error && ev.error.stack) ? String(ev.error.stack) : '';
            bridge.onPageError(String(msg), stack);
          } catch (_) {}
        });
        window.addEventListener('unhandledrejection', function(ev) {
          try {
            var reason = ev ? ev.reason : 'Unhandled promise rejection';
            var msg = (reason && reason.message) ? reason.message : String(reason);
            var stack = (reason && reason.stack) ? String(reason.stack) : '';
            bridge.onPageError('UnhandledRejection: ' + msg, stack);
          } catch (_) {}
        });
        var origErr = console.error;
        console.error = function() {
          try {
            var args = Array.prototype.slice.call(arguments).map(function(a) {
              return typeof a === 'string' ? a : JSON.stringify(a);
            }).join(' ');
            bridge.onConsoleError('error', args);
          } catch (_) {}
          return origErr.apply(console, arguments);
        };
        var origWarn = console.warn;
        console.warn = function() {
          try {
            var args = Array.prototype.slice.call(arguments).map(function(a) {
              return typeof a === 'string' ? a : JSON.stringify(a);
            }).join(' ');
            bridge.onConsoleError('warning', args);
          } catch (_) {}
          return origWarn.apply(console, arguments);
        };
        if (typeof window.fetch === 'function') {
          var origFetch = window.fetch;
          window.fetch = function(input, init) {
            var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
            var method = (init && init.method) ? init.method : 'GET';
            return origFetch.apply(this, arguments).then(function(resp) {
              if (resp && resp.status >= 400) {
                try { bridge.onNetworkError(String(reqUrl), String(method), resp.status, resp.statusText || ('HTTP ' + resp.status)); } catch (_) {}
              }
              return resp;
            }, function(err) {
              try { bridge.onNetworkError(String(reqUrl), String(method), 0, String(err && err.message ? err.message : err)); } catch (_) {}
              throw err;
            });
          };
        }
      })();
    """.trimIndent()

    val SNAPSHOT_JS: String = """
      (function() {
        window.__shellpilotRefs = {};
        var counter = 0;
        var elements = [];
        var lines = [];
        var selector = 'a,button,input,textarea,select,option,[role],h1,h2,h3,h4,h5,h6,img[alt],label,[tabindex],[onclick]';
        var nodes = document.querySelectorAll(selector);
        function isVisible(el) {
          if (!el || !el.getBoundingClientRect) return false;
          var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
          if (style && (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0')) return false;
          var rect = el.getBoundingClientRect();
          return rect.width > 0 || rect.height > 0 || (el.tagName || '').toLowerCase() === 'input';
        }
        function roleOf(el) {
          var explicit = el.getAttribute && el.getAttribute('role');
          if (explicit) return explicit.toLowerCase();
          var tag = (el.tagName || '').toLowerCase();
          if (tag === 'a') return 'link';
          if (tag === 'button') return 'button';
          if (tag === 'textarea') return 'textbox';
          if (tag === 'select') return 'combobox';
          if (tag === 'img') return 'img';
          if (/^h[1-6]$/.test(tag)) return 'heading';
          if (tag === 'input') {
            var t = (el.type || 'text').toLowerCase();
            if (t === 'submit' || t === 'button' || t === 'reset') return 'button';
            if (t === 'checkbox') return 'checkbox';
            if (t === 'radio') return 'radio';
            return 'textbox';
          }
          return tag;
        }
        for (var i = 0; i < nodes.length && elements.length < 150; i++) {
          var el = nodes[i];
          if (!isVisible(el)) continue;
          counter++;
          var refId = 'e' + counter;
          window.__shellpilotRefs[refId] = el;
          try { el.setAttribute('data-shellpilot-ref', refId); } catch (_) {}
          var tag = (el.tagName || '').toLowerCase();
          var role = roleOf(el);
          var aria = (el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.getAttribute('alt') || el.getAttribute('title'))) || '';
          var rawText = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 120);
          var label = (aria || rawText || el.name || el.id || '').trim().slice(0, 120);
          var val = (tag === 'input' || tag === 'textarea' || tag === 'select') ? String(el.value || '').slice(0, 120) : null;
          var checked = (tag === 'input' && (el.type === 'checkbox' || el.type === 'radio')) ? !!el.checked : null;
          var disabled = !!el.disabled || (el.getAttribute && el.getAttribute('aria-disabled') === 'true');
          var href = (tag === 'a' && el.getAttribute) ? el.getAttribute('href') : null;
          elements.push({
            ref_id: refId,
            role: role,
            label: label,
            text: rawText,
            tag: tag,
            value: val,
            checked: checked,
            disabled: disabled,
            href: href
          });
          var line = '[ref=' + refId + '] ' + role;
          if (label) line += ' "' + label.replace(/"/g, '\\"') + '"';
          if (val !== null && val !== '') line += ' value="' + val.replace(/"/g, '\\"') + '"';
          if (checked !== null) line += checked ? ' [checked]' : ' [unchecked]';
          if (disabled) line += ' [disabled]';
          if (href) line += ' href="' + href + '"';
          lines.push(line);
        }
        return JSON.stringify({
          url: window.location ? String(window.location.href || '') : '',
          title: document.title || '',
          elements: elements,
          tree: lines.length ? lines.join('\n') : '(no interactive or semantic elements found)'
        });
      })()
    """.trimIndent()
  }
}
