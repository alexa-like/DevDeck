package com.shellpilot.app.domain.browser

import com.shellpilot.app.domain.model.BrowserAssertCleanResult
import com.shellpilot.app.domain.model.BrowserDiagnosticsBundle

/**
 * Port for the autonomous Observe -> Act -> Verify browser testing & visual verification loop
 * attached to ShellPilot's embedded Chromium WebView engine.
 */
interface BrowserAutomationPort {
  suspend fun navigate(url: String): Result<BrowserDiagnosticsBundle>
  suspend fun observe(fullPageScreenshot: Boolean = false): Result<BrowserDiagnosticsBundle>
  suspend fun snapshot(): Result<BrowserDiagnosticsBundle>
  suspend fun screenshot(fullPage: Boolean = false): Result<Pair<String, String>>
  suspend fun click(refId: String): Result<BrowserDiagnosticsBundle>
  suspend fun type(refId: String, text: String, submit: Boolean = false): Result<BrowserDiagnosticsBundle>
  suspend fun scroll(direction: String, amount: Int = 500): Result<BrowserDiagnosticsBundle>
  suspend fun evaluate(jsExpression: String): Result<String>
  suspend fun assertClean(): BrowserAssertCleanResult
  fun currentActiveUrl(): String = ""
}
