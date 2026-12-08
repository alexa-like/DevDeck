package com.shellpilot.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.findThemeById

class MainActivity : FragmentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val viewModel: MainViewModel = viewModel()
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()
      val darkTheme =
        when (uiState.themeMode) {
          ThemeMode.SYSTEM -> isSystemInDarkTheme()
          ThemeMode.DARK -> true
          ThemeMode.LIGHT -> false
        }

      val activeTheme = findThemeById(uiState.themeId)

      ShellPilotTheme(
        darkTheme = activeTheme.isDark,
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
