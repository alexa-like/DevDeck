package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.ThemeMode
import com.example.presentation.shell.MainScreen
import com.example.presentation.shell.MainViewModel
import com.example.ui.theme.ShellPilotTheme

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

      ShellPilotTheme(
        darkTheme = darkTheme,
        accentPreset = uiState.accentPreset,
        fontScale = uiState.fontScale,
      ) {
        MainScreen(
          uiState = uiState,
          onEvent = viewModel::onEvent,
        )
      }
    }
  }
}
