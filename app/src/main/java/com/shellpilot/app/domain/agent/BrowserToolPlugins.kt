package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.browser.BrowserAutomationPort
import com.shellpilot.app.domain.model.BrowserDiagnosticsBundle
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import org.json.JSONObject

/**
 * Atomic MCP-compatible / JSON-schema browser tools exposing ShellPilot's embedded
 * Chromium WebView Observe -> Act -> Verify loop to the AI agent.
 */
object BrowserToolPlugins {

  fun createAll(browserPort: BrowserAutomationPort): List<AgentToolPlugin> =
    listOf(
      NavigateTool(browserPort),
      ObserveTool(browserPort),
      ScreenshotTool(browserPort),
      ClickTool(browserPort),
      TypeTool(browserPort),
      ScrollTool(browserPort),
      EvaluateTool(browserPort),
      AssertCleanTool(browserPort),
    )

  private class NavigateTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_navigate",
        description =
          "Navigate ShellPilot's active embedded Chromium WebView tab to a URL or local dev server URL (e.g. http://127.0.0.1:3000), wait for load settle, and return an Accessibility Tree ([ref=eN]), recent console/network error logs, and screenshot.",
        propertySpecs =
          mapOf(
            "url" to ToolPropertySchema("string", "Target HTTP/HTTPS/file URL to load in the embedded browser."),
          ),
        required = listOf("url"),
        riskLevel = ToolRiskLevel.MUTATING,
        availableInPlanMode = false,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val url = arguments.optString("url", "").trim()
      return browserPort.navigate(url).fold(
        onSuccess = { bundle ->
          bundleToResult(
            toolName = definition.name,
            actionDescription = "Navigated to ${bundle.url.ifBlank { url }}",
            bundle = bundle,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class ObserveTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_observe",
        description =
          "Observe the current page in ShellPilot's embedded browser: returns URL, title, annotated Accessibility Tree with deterministic [ref=eN] element IDs, recent console/page/network errors since the last action, and a visual screenshot.",
        propertySpecs =
          mapOf(
            "full_page" to ToolPropertySchema("boolean", "Capture full scrollable page screenshot instead of viewport only."),
          ),
        required = emptyList(),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val fullPage = arguments.optBoolean("full_page", false)
      return browserPort.observe(fullPageScreenshot = fullPage).fold(
        onSuccess = { bundle ->
          bundleToResult(
            toolName = definition.name,
            actionDescription = "Observed ${bundle.url.ifBlank { "active page" }}",
            bundle = bundle,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class ScreenshotTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_screenshot",
        description =
          "Capture a fresh visual screenshot (PNG base64) of the active embedded browser page for vision inspection.",
        propertySpecs =
          mapOf(
            "full_page" to ToolPropertySchema("boolean", "Capture the entire scrollable page instead of viewport only."),
          ),
        required = emptyList(),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val fullPage = arguments.optBoolean("full_page", false)
      return browserPort.screenshot(fullPage = fullPage).fold(
        onSuccess = { (base64, mimeType) ->
          val activeUrl = browserPort.currentActiveUrl()
          val payload =
            JSONObject()
              .put("url", activeUrl)
              .put("fullPage", fullPage)
              .put("captured", base64.isNotBlank())
              .put("mimeType", mimeType)
              .toString()
          ToolExecutionResult(
            toolCallId = "",
            toolName = definition.name,
            success = true,
            jsonPayload = payload,
            summary = "Captured ${if (fullPage) "full-page" else "viewport"} screenshot${if (activeUrl.isNotBlank()) " of $activeUrl" else ""}.",
            imageBase64 = base64.takeIf { it.isNotBlank() },
            imageMimeType = mimeType,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class ClickTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_click",
        description =
          "Click an interactive element identified by its [ref=eN] ID from browser_observe(), wait for UI/network settle, and return updated DOM snapshot, logs, and screenshot.",
        propertySpecs =
          mapOf(
            "ref_id" to ToolPropertySchema("string", "Deterministic accessibility reference ID from browser_observe (e.g. e1, e2)."),
          ),
        required = listOf("ref_id"),
        riskLevel = ToolRiskLevel.MUTATING,
        availableInPlanMode = false,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val refId = arguments.optString("ref_id", "").trim()
      return browserPort.click(refId).fold(
        onSuccess = { bundle ->
          bundleToResult(
            toolName = definition.name,
            actionDescription = "Clicked [$refId]",
            bundle = bundle,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class TypeTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_type",
        description =
          "Focus an input or textarea identified by its [ref=eN] ID, clear and fill text, optionally submit via Enter/form submission (submit=true), wait for settle, and return updated state and screenshot.",
        propertySpecs =
          mapOf(
            "ref_id" to ToolPropertySchema("string", "Deterministic accessibility reference ID of the input/textarea (e.g. e2)."),
            "text" to ToolPropertySchema("string", "Text value to type into the focused field."),
            "submit" to ToolPropertySchema("boolean", "Whether to submit the enclosing form or press Enter after typing."),
          ),
        required = listOf("ref_id", "text"),
        riskLevel = ToolRiskLevel.MUTATING,
        availableInPlanMode = false,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val refId = arguments.optString("ref_id", "").trim()
      val text = arguments.optString("text", "")
      val submit = arguments.optBoolean("submit", false)
      return browserPort.type(refId = refId, text = text, submit = submit).fold(
        onSuccess = { bundle ->
          bundleToResult(
            toolName = definition.name,
            actionDescription = "Typed ${text.length} char(s) into [$refId]${if (submit) " and submitted" else ""}",
            bundle = bundle,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class ScrollTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_scroll",
        description =
          "Scroll the active browser viewport (direction: up, down, left, right, top, or bottom; optional amount in pixels) and return an updated Accessibility Tree and screenshot.",
        propertySpecs =
          mapOf(
            "direction" to
              ToolPropertySchema(
                type = "string",
                description = "Scroll direction or viewport boundary target.",
                enumValues = listOf("up", "down", "left", "right", "top", "bottom"),
              ),
            "amount" to ToolPropertySchema("integer", "Scroll distance in CSS pixels (default 500)."),
          ),
        required = listOf("direction"),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = false,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val direction = arguments.optString("direction", "down").trim()
      val amount = if (arguments.has("amount")) arguments.optInt("amount", 500) else 500
      return browserPort.scroll(direction = direction, amount = amount).fold(
        onSuccess = { bundle ->
          bundleToResult(
            toolName = definition.name,
            actionDescription = "Scrolled $direction ($amount px)",
            bundle = bundle,
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class EvaluateTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_evaluate",
        description =
          "Evaluate a read-only JavaScript diagnostic expression inside the active embedded WebView page context and return its JSON-serialized result.",
        propertySpecs =
          mapOf(
            "js_expression" to ToolPropertySchema("string", "Read-only JavaScript expression to evaluate in the page context."),
          ),
        required = listOf("js_expression"),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val expression = arguments.optString("js_expression", "")
      return browserPort.evaluate(expression).fold(
        onSuccess = { jsonResult ->
          ToolExecutionResult(
            toolCallId = "",
            toolName = definition.name,
            success = true,
            jsonPayload = jsonResult,
            summary = "Evaluated diagnostic JS expression cleanly.",
          )
        },
        onFailure = { err -> failureResult(definition.name, err) },
      )
    }
  }

  private class AssertCleanTool(private val browserPort: BrowserAutomationPort) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = "browser_assert_clean",
        description =
          "Verify that zero console errors, zero uncaught page errors/rejections, zero HTTP 5xx responses, and zero failed network requests occurred in the active browser test flow.",
        properties = emptyMap(),
        required = emptyList(),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val res = browserPort.assertClean()
      val summary =
        if (res.clean) {
          "Browser verified clean: 0 console errors, 0 page errors, 0 5xx/failed network requests."
        } else {
          "Browser assertion failed: ${res.consoleErrorCount} console error(s), ${res.pageErrorCount} page error(s), ${res.network5xxCount} 5xx, ${res.network4xxOrFailedCount} 4xx/failed."
        }
      return ToolExecutionResult(
        toolCallId = "",
        toolName = definition.name,
        success = res.clean,
        jsonPayload = res.toJsonString(),
        summary = summary,
      )
    }
  }

  private fun bundleToResult(
    toolName: String,
    actionDescription: String,
    bundle: BrowserDiagnosticsBundle,
  ): ToolExecutionResult {
    val errCount =
      bundle.recentConsoleErrors.count { it.level == "error" || it.level == "uncaught" } +
        bundle.recentPageErrors.size +
        bundle.recentNetworkErrors.size
    return ToolExecutionResult(
      toolCallId = "",
      toolName = toolName,
      success = true,
      jsonPayload = bundle.toJsonString(includeScreenshotBase64 = true),
      summary = "$actionDescription · ${bundle.elements.size} ref(s), $errCount recent error(s).",
      imageBase64 = bundle.screenshotBase64,
      imageMimeType = bundle.screenshotMimeType,
    )
  }

  private fun failureResult(toolName: String, error: Throwable): ToolExecutionResult =
    ToolExecutionResult(
      toolCallId = "",
      toolName = toolName,
      success = false,
      jsonPayload =
        JSONObject()
          .put("tool", toolName)
          .put("status", "error")
          .put("error", error.message ?: error.javaClass.simpleName)
          .toString(),
      summary = "$toolName failed: ${error.message ?: error.javaClass.simpleName}",
    )
}
