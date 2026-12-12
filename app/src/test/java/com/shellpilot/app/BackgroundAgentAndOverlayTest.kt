package com.shellpilot.app

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.data.background.BackgroundAlertState
import com.shellpilot.app.data.background.PendingAppLaunchAction
import com.shellpilot.app.data.jarvis.DefaultAssistantHelper
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.AppUpdateRelease
import com.shellpilot.app.domain.model.AppUpdateState
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundAgentAndOverlayTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val testProject =
    ProjectContext(
      id = "bg-proj",
      name = "background-demo",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/background-demo",
    )

  @Before
  fun setUp() {
    AgentBackgroundBridge.resetForTesting()
  }

  @After
  fun tearDown() {
    AgentBackgroundBridge.resetForTesting()
  }

  @Test
  fun `bridge keeps background service armed during active agent loop and resolves HITL quick-accept`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val baseDir = tempFolder.newFolder("workspaces")
      val fileRepo = LocalWorkspaceFileRepository(workspacesBaseDir = baseDir)
      fileRepo.ensureProjectInitialized(testProject.id)
      val executor = FileToolExecutor(fileRepository = fileRepo)
      val orchestrator =
        AgentOrchestrator(
          fileRepository = fileRepo,
          toolExecutor = executor,
          stepDelayMs = 0L,
          dispatcher = Dispatchers.Unconfined,
        )

      var approvedId: String? = null
      AgentBackgroundBridge.attachSession(
        orchestrator = orchestrator,
        onApproveTool = { toolId, _ ->
          approvedId = toolId
          orchestrator.submitApprovalDecision(
            toolId,
            com.shellpilot.app.domain.agent.HitlDecision.Approve,
          )
        },
        onDeclineTool = {},
        onApproveConnector = { _, _, _ -> },
        onDeclineConnector = { _, _ -> },
        onRequestUpdateDownload = {},
        onPersistHudPosition = { _, _ -> },
        onOpenJarvisInApp = {},
      )

      AgentBackgroundBridge.setAppInForeground(false)
      val toolCall =
        AgentToolCall.WriteFile(
          id = "tool-bg-1",
          path = "hello.txt",
          originalContent = "",
          proposedContent = "running in background",
          diffPreview = emptyList(),
          summary = "Write hello.txt in background",
        )
      orchestrator.requestHitlToolExecution(testProject, toolCall)
      AgentBackgroundBridge.updateLoopState(orchestrator.loopState.value, app)

      assertTrue(AgentBackgroundBridge.shouldRunBackgroundService(app))
      val alert = AgentBackgroundBridge.activeAlert.value
      assertTrue(alert is BackgroundAlertState.PendingApproval)
      assertEquals("tool-bg-1", (alert as BackgroundAlertState.PendingApproval).toolCallId)

      assertTrue(AgentBackgroundBridge.approveCurrentAlert(allowSession = false))
      assertEquals("tool-bg-1", approvedId)

      var written: String? = null
      for (i in 0 until 50) {
        written = fileRepo.readFile(testProject.id, "hello.txt").getOrNull()
        if (written != null) break
        kotlinx.coroutines.delay(20)
      }
      assertEquals("running in background", written)

      // Completion alert triggers after run was observed in background
      AgentBackgroundBridge.updateLoopState(
        AgentLoopState.Completed(summary = "Created hello.txt", stepsExecuted = 1),
        app,
      )
      val completedAlert = AgentBackgroundBridge.activeAlert.value
      assertTrue(completedAlert is BackgroundAlertState.AgentCompleted)
      assertFalse((completedAlert as BackgroundAlertState.AgentCompleted).isError)

      AgentBackgroundBridge.dismissCurrentAlert()
      assertNull(AgentBackgroundBridge.activeAlert.value)
    }

  @Test
  fun `bridge surfaces new app update alert and suppresses it once dismissed`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    AgentBackgroundBridge.updateAppUpdateState(
      AppUpdateState(
        currentVersionName = "1.0.6",
        currentVersionCode = 1_006L,
        isUpdateAvailable = true,
        latestRelease =
          AppUpdateRelease(
            versionName = "1.0.7",
            versionCode = 1_007L,
            releaseNotes = "New features",
            releaseUrl = "https://github.com/example/release",
            apkUrl = "https://github.com/example/release.apk",
            apkSha256 = null,
          ),
        message = "Version 1.0.7 is ready to download.",
      ),
      app,
    )

    val alert = AgentBackgroundBridge.activeAlert.value
    assertTrue(alert is BackgroundAlertState.AppUpdateAvailable)
    assertEquals("1.0.7", (alert as BackgroundAlertState.AppUpdateAvailable).versionName)

    AgentBackgroundBridge.dismissCurrentAlert()
    assertNull(AgentBackgroundBridge.activeAlert.value)
  }

  @Test
  fun `user preferences persist jarvis overlay, background execution, and draggable HUD position`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val repo = UserPreferencesRepository.create(app)
      val updated =
        JarvisConfig(
          isEnabled = true,
          systemOverlayEnabled = false,
          backgroundAgentExecutionEnabled = false,
          hudXFraction = 0.25f,
          hudYFraction = 0.72f,
        )
      repo.setJarvisConfig(updated)
      val restored = repo.preferencesFlow.first().jarvisConfig

      assertFalse(restored.systemOverlayEnabled)
      assertFalse(restored.backgroundAgentExecutionEnabled)
      assertEquals(0.25f, restored.hudXFraction, 0.001f)
      assertEquals(0.72f, restored.hudYFraction, 0.001f)
    }

  @Test
  fun `view model handles HUD drag persistence, JARVIS launch action, and update launch action`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)

    vm.onEvent(MainUiEvent.UpdateJarvisHudPosition(0.18f, 0.64f))
    assertEquals(0.18f, vm.uiState.value.jarvisConfig.hudXFraction, 0.001f)
    assertEquals(0.64f, vm.uiState.value.jarvisConfig.hudYFraction, 0.001f)

    vm.onEvent(
      MainUiEvent.HandleBackgroundLaunchAction(
        PendingAppLaunchAction(openJarvis = true, startJarvisVoice = false)
      )
    )
    assertTrue(vm.uiState.value.isJarvisChatOpen)

    vm.onEvent(
      MainUiEvent.HandleBackgroundLaunchAction(
        PendingAppLaunchAction(openUpdates = true)
      )
    )
    assertTrue(vm.uiState.value.isSettingsOpen)
    assertEquals(SettingsSection.UPDATES, vm.uiState.value.activeSettingsSection)

    val assistantIntent = DefaultAssistantHelper.createRequestDefaultAssistantIntent(app)
    assertTrue(assistantIntent.action != null || assistantIntent.component != null || assistantIntent.`package` != null)
  }

  @Test
  fun `bridge keeps background service armed during active CLI installation`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    AgentBackgroundBridge.setAppInForeground(false)
    AgentBackgroundBridge.updateJarvisConfig(JarvisConfig(systemOverlayEnabled = false), app)
    assertFalse(AgentBackgroundBridge.shouldRunBackgroundService(app))

    AgentBackgroundBridge.setCliInstallActive("OpenCode CLI", app)
    assertEquals("OpenCode CLI", AgentBackgroundBridge.activeCliInstallTitle.value)
    assertTrue(AgentBackgroundBridge.shouldRunBackgroundService(app))

    AgentBackgroundBridge.setCliInstallActive(null, app)
    assertNull(AgentBackgroundBridge.activeCliInstallTitle.value)
    assertFalse(AgentBackgroundBridge.shouldRunBackgroundService(app))
  }
}
