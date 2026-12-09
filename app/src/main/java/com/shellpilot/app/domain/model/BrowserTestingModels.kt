package com.shellpilot.app.domain.model

import org.json.JSONArray
import org.json.JSONObject

data class BrowserConsoleEntry(
  val id: Long,
  val level: String,
  val message: String,
  val source: String = "",
  val lineNumber: Int = 0,
  val timestampMs: Long = System.currentTimeMillis(),
)

data class BrowserPageErrorEntry(
  val id: Long,
  val message: String,
  val stack: String = "",
  val timestampMs: Long = System.currentTimeMillis(),
)

data class BrowserNetworkErrorEntry(
  val id: Long,
  val url: String,
  val method: String = "GET",
  val statusCode: Int? = null,
  val errorMessage: String = "",
  val timestampMs: Long = System.currentTimeMillis(),
)

data class AccessibilityElementRef(
  val refId: String,
  val role: String,
  val label: String,
  val text: String,
  val tagName: String,
  val value: String? = null,
  val checked: Boolean? = null,
  val disabled: Boolean = false,
  val href: String? = null,
)

data class BrowserDiagnosticsBundle(
  val tabId: String,
  val url: String,
  val title: String,
  val accessibilityTreeText: String,
  val elements: List<AccessibilityElementRef>,
  val recentConsoleErrors: List<BrowserConsoleEntry>,
  val recentPageErrors: List<BrowserPageErrorEntry>,
  val recentNetworkErrors: List<BrowserNetworkErrorEntry>,
  val screenshotBase64: String? = null,
  val screenshotMimeType: String = "image/jpeg",
  val cdpEndpointHint: String = "",
  val capturedAtMs: Long = System.currentTimeMillis(),
) {
  fun toJsonString(includeScreenshotBase64: Boolean = true): String =
    JSONObject().apply {
      put("status", "ok")
      put("tab_id", tabId)
      put("url", url)
      put("title", title)
      put("cdp_endpoint", cdpEndpointHint)
      put("accessibility_tree", accessibilityTreeText)
      put(
        "elements",
        JSONArray().apply {
          elements.forEach { el ->
            put(
              JSONObject().apply {
                put("ref_id", el.refId)
                put("role", el.role)
                put("label", el.label)
                put("text", el.text)
                put("tag", el.tagName)
                if (el.value != null) put("value", el.value)
                if (el.checked != null) put("checked", el.checked)
                if (el.disabled) put("disabled", true)
                if (!el.href.isNullOrBlank()) put("href", el.href)
              }
            )
          }
        },
      )
      put(
        "console_errors",
        JSONArray().apply {
          recentConsoleErrors.forEach { entry ->
            put(
              JSONObject()
                .put("level", entry.level)
                .put("message", entry.message)
                .put("source", entry.source)
                .put("line", entry.lineNumber)
            )
          }
        },
      )
      put(
        "page_errors",
        JSONArray().apply {
          recentPageErrors.forEach { err ->
            put(
              JSONObject()
                .put("message", err.message)
                .put("stack", err.stack)
            )
          }
        },
      )
      put(
        "network_errors",
        JSONArray().apply {
          recentNetworkErrors.forEach { net ->
            put(
              JSONObject().apply {
                put("url", net.url)
                put("method", net.method)
                if (net.statusCode != null) put("status_code", net.statusCode)
                put("error", net.errorMessage)
              }
            )
          }
        },
      )
      put("has_screenshot", !screenshotBase64.isNullOrBlank())
      put("screenshot_mime_type", screenshotMimeType)
      if (includeScreenshotBase64 && !screenshotBase64.isNullOrBlank()) {
        put("screenshot_base64", screenshotBase64)
      }
    }.toString()
}

data class BrowserAssertCleanResult(
  val clean: Boolean,
  val consoleErrorCount: Int,
  val pageErrorCount: Int,
  val network5xxCount: Int,
  val network4xxOrFailedCount: Int,
  val errors: List<String>,
) {
  fun toJsonString(): String =
    JSONObject().apply {
      put("clean", clean)
      put("console_error_count", consoleErrorCount)
      put("page_error_count", pageErrorCount)
      put("network_5xx_count", network5xxCount)
      put("network_4xx_or_failed_count", network4xxOrFailedCount)
      put("errors", JSONArray(errors))
    }.toString()
}
