package com.shellpilot.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.resolveThemeForMode

class MainActivity : FragmentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val viewModel: MainViewModel = viewModel()
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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
            onEvent = viewModel::onEvent,
          )
        }
      }
    }
  }
}
