package com.shellpilot.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainViewModelTest {

  @Test
  fun `toggleTheme switches cleanly between light and dark modes`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    assertEquals(ThemeMode.SYSTEM, vm.uiState.value.themeMode)

    vm.onEvent(MainUiEvent.ToggleTheme(currentlyDark = false))
    assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)

    vm.onEvent(MainUiEvent.ToggleTheme(currentlyDark = true))
    assertEquals(ThemeMode.LIGHT, vm.uiState.value.themeMode)
  }

  @Test
  fun `selectTab updates active workspace tab`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    vm.onEvent(MainUiEvent.SelectTab(WorkspaceTab.TERMINAL))
    assertEquals(WorkspaceTab.TERMINAL, vm.uiState.value.activeTab)

    vm.onEvent(MainUiEvent.SelectTab(WorkspaceTab.FILES))
    assertEquals(WorkspaceTab.FILES, vm.uiState.value.activeTab)
  }

  @Test
  fun `byok key slots contain zero configured hardcoded secrets`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    assertTrue(vm.uiState.value.keySlots.isNotEmpty())
    assertFalse(vm.uiState.value.keySlots.any { it.isConfigured })
  }

  @Test
  fun `startup marks saved theme resolved before rendering the main screen`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    val deadline = System.currentTimeMillis() + 3000L
    while (!vm.uiState.value.isThemeLoaded && System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }

    assertTrue(vm.uiState.value.isThemeLoaded)
  }

  @Test
  fun `createWorkspaceFile blocks traversal path and surfaces error`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    vm.onEvent(MainUiEvent.CreateWorkspaceFile("../escape.txt", "bad"))
    val deadline = System.currentTimeMillis() + 3000L
    while (vm.uiState.value.fileActionError == null && System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertNotNull(vm.uiState.value.fileActionError)
  }
}
