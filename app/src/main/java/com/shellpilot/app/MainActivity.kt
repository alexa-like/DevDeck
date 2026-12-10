package com.shellpilot.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.data.browser.WebViewSanitizer
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.resolveThemeForMode

class MainActivity : FragmentActivity() {
  private val mainViewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    WebViewSanitizer.sanitize(applicationContext)
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
      val systemDark = isSystemInDarkTheme()
      val darkTheme =
        when (uiState.themeMode) {
          ThemeMode.SYSTEM -> systemDark
          ThemeMode.DARK -> true
          ThemeMode.LIGHT -> false
        }

      if (!uiState.isThemeLoaded) {
        Box(
          Modifier
            .fillMaxSize()
            .background(if (systemDark) Color(0xFF0B0D12) else Color(0xFFF8FAFC))
        )
      } else {
        val activeTheme = resolveThemeForMode(uiState.themeId, uiState.themeMode, systemDark)

        ShellPilotTheme(
          darkTheme = darkTheme,
          accentPreset = uiState.accentPreset,
          fontScale = uiState.fontScale,
          activeTheme = activeTheme,
        ) {
          MainScreen(
            uiState = uiState,
            onEvent = mainViewModel::onEvent,
            browserController = mainViewModel.browserControllerService,
          )
        }
      }
    }
    dispatchOAuthCallback(intent)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    dispatchOAuthCallback(intent)
  }

  private fun dispatchOAuthCallback(intent: Intent?) {
    val callback = intent?.data ?: return
    if (callback.scheme != "shellpilot") return
    if (callback.host == "oauth") {
      val callbackValue = callback.toString()
      when (callback.path) {
        "/openrouter" -> {
          intent.data = null
          mainViewModel.onEvent(MainUiEvent.OpenRouterOAuthCallback(callbackValue))
        }
        "/vercel" -> {
          intent.data = null
          mainViewModel.onEvent(MainUiEvent.VercelOAuthCallback(callbackValue))
        }
      }
    } else if (callback.host == "backend" && callback.path == "/verify") {
      intent.data = null
      val urlParam = callback.getQueryParameter("url").orEmpty()
      mainViewModel.onEvent(MainUiEvent.VerifyBackendDeepLink(urlParam))
    }
  }
}
