package com.shellpilot.app

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RecentChatSummary
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.components.AnimatedAgentIndicator
import com.shellpilot.app.presentation.shell.components.ThemesScreen
import com.shellpilot.app.presentation.shell.components.executingActivityLabel
import com.shellpilot.app.presentation.shell.components.thinkingActivityLabel
import com.shellpilot.app.ui.theme.DEFAULT_THEME_ID
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.THEMES
import com.shellpilot.app.ui.theme.findThemeById
import com.shellpilot.app.ui.theme.resolveThemeForMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
class ThemesAndChatRedesignTest {

  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "chat-2",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "ubuntu-proot",
      remotePath = "/workspace/edge-gateway-ts",
    )

  @Test
  fun `theme mode resolves a compatible saved theme and follows system appearance`() {
    assertEquals("nebula", resolveThemeForMode("nebula", ThemeMode.SYSTEM, true).id)
    assertEquals("porcelain", resolveThemeForMode("nebula", ThemeMode.SYSTEM, false).id)
    assertEquals(
      "ember-peaks",
      resolveThemeForMode("ember-peaks", ThemeMode.SYSTEM, true).id,
    )
    assertEquals("porcelain", resolveThemeForMode("ember-peaks", ThemeMode.LIGHT, true).id)
    assertEquals("nebula", resolveThemeForMode("porcelain", ThemeMode.DARK, false).id)
  }

  @Test
  fun `themes schema has 6 themes and ThemesScreen supports search preview cancel and done`() {
    assertEquals(6, THEMES.size)
    assertEquals(2, THEMES.count { it.mode == "light" })
    assertEquals(4, THEMES.count { it.mode == "dark" })

    var activeId = DEFAULT_THEME_ID
    var doneCount = 0
    var cancelCount = 0

    composeRule.setContent {
      val theme = findThemeById(activeId)
      ShellPilotTheme(activeTheme = theme, darkTheme = theme.mode == "dark") {
        ThemesScreen(
          activeThemeId = activeId,
          onPreviewTheme = { activeId = it },
          onDone = { doneCount++ },
          onCancel = { cancelCount++ },
        )
      }
    }

    composeRule.onNodeWithTag("themes_picker_screen").assertIsDisplayed()
    composeRule.onNodeWithText("Light theme").assertIsDisplayed()
    composeRule.onNodeWithTag("themes_grid").performScrollToNode(hasTestTag("theme_card_porcelain"))
    composeRule.onNodeWithTag("theme_card_porcelain").assertIsDisplayed()
    composeRule.onNodeWithTag("themes_grid").performScrollToNode(hasTestTag("theme_card_nebula"))
    composeRule.onNodeWithText("Dark theme").assertIsDisplayed()
    composeRule.onNodeWithTag("theme_card_nebula").assertIsDisplayed()

    composeRule.onNodeWithTag("themes_search_toggle").performClick()
    composeRule.onNodeWithTag("themes_search_input").performTextInput("Ember")
    composeRule.onNodeWithTag("theme_card_ember-peaks").assertIsDisplayed()
    composeRule.onNodeWithTag("theme_card_porcelain").assertDoesNotExist()

    composeRule.onNodeWithTag("theme_card_ember-peaks").performClick()
    assertEquals("ember-peaks", activeId)

    composeRule.onNodeWithTag("themes_done_button").performClick()
    assertEquals(1, doneCount)

    composeRule.onNodeWithTag("themes_back_button").performClick()
    assertEquals(1, cancelCount)
  }

  @Test
  fun `user preferences persist active themeId across reads`() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val prefsRepo = UserPreferencesRepository.create(app)
    prefsRepo.setThemeId("moonlit-lake")
    val loaded = prefsRepo.preferencesFlow.first()
    assertEquals("moonlit-lake", loaded.themeId)
    prefsRepo.setThemeId(DEFAULT_THEME_ID)
  }

  @Test
  fun `chat stream renders atmospheric layout dynamic title thinking disclosure stats and mode strip`() {
    val captured = mutableListOf<MainUiEvent>()
    val messages =
      listOf(
        AgentMessage(
          id = "welcome-1",
          isAgent = true,
          timestamp = "INIT",
          body = "Workspace 'chat-2' loaded...",
        ),
        AgentMessage(
          id = "u-1",
          isAgent = false,
          timestamp = "NOW",
          body = "Audit auth token refresh",
        ),
        AgentMessage(
          id = "a-1",
          isAgent = true,
          timestamp = "DONE",
          body = "Token refresh rotation verified with zero leaks.",
          reasoning = "Checked refresh endpoint and storage expiry guards.",
          totalTokens = 184,
          contextPercent = 2,
          latencyMs = 1200L,
          webSources =
            listOf(
              WebSearchResult(
                title = "Compose guide",
                url = "https://developer.android.com/jetpack/compose",
                description = "Official Compose documentation.",
              )
            ),
        ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState =
            MainUiState(
              activeProject = sampleProject,
              projects = listOf(sampleProject),
              messages = messages,
              agentMode = AgentMode.BUILD,
              agentEffort = AgentEffort.MEDIUM,
              isThinkingEnabled = true,
            ),
          onEvent = { captured += it },
        )
      }
    }

    // Top bar shows active project name with switcher affordance and no top-bar sandbox selector
    composeRule.onNodeWithTag("top_bar_project_switcher_button").assertIsDisplayed().performClick()
    assertTrue(captured.any { it is MainUiEvent.SetProjectSwitcherOpen && it.open })
    composeRule.onNodeWithTag("chat_sandbox_selector_button").assertDoesNotExist()
    composeRule.onNodeWithTag("auto_allow_active_banner").assertDoesNotExist()
    composeRule.onNodeWithTag("agent_missing_key_banner").assertDoesNotExist()

    // Seeded welcome box is hidden; timestamp divider, user bubble, assistant prose, thinking, stats & actions render
    composeRule.onNodeWithText("Workspace 'chat-2' loaded...").assertDoesNotExist()
    composeRule.onNodeWithText("AGENT // ORCHESTRATOR").assertDoesNotExist()
    composeRule.onNodeWithText("OPERATOR").assertDoesNotExist()
    composeRule.onNodeWithTag("chat_timestamp_divider").assertIsDisplayed()
    composeRule.onNodeWithTag("user_message_u-1").assertIsDisplayed()
    composeRule.onNodeWithTag("assistant_message_a-1").assertIsDisplayed()
    composeRule.onNodeWithText("Token refresh rotation verified with zero leaks.").assertIsDisplayed()
    composeRule.onNodeWithTag("web_source_pill_a-1_0").assertIsDisplayed().assertHasClickAction()

    // Thinking disclosure starts collapsed and expands on tap
    composeRule.onNodeWithTag("thinking_disclosure_a-1").assertIsDisplayed()
    composeRule.onNodeWithTag("thinking_content_a-1").assertDoesNotExist()
    composeRule.onNodeWithTag("thinking_disclosure_a-1").performClick()
    composeRule.onNodeWithTag("thinking_content_a-1").assertIsDisplayed()

    // Stats pill & Copy/Regenerate actions
    composeRule.onNodeWithTag("reply_stats_pill_a-1").assertIsDisplayed()
    composeRule.onNodeWithTag("copy_reply_a-1").performClick()
    composeRule.onNodeWithTag("regenerate_reply_a-1").performClick()
    assertTrue(captured.any { it is MainUiEvent.RegenerateAgentReply && it.messageId == "a-1" })

    // Mode strip & composer controls (effort lives inside model selector)
    composeRule.onNodeWithTag("composer_mode_strip").assertIsDisplayed()
    composeRule.onNodeWithTag("chip_thinking_toggle").assertDoesNotExist()
    composeRule.onNodeWithTag("chip_approval_mode").assertDoesNotExist()
    composeRule.onNodeWithTag("chip_effort").assertDoesNotExist()
    composeRule.onNodeWithTag("chip_agent_mode").performClick()
    assertTrue(captured.any { it is MainUiEvent.SetAgentMode && it.mode == AgentMode.PLAN })

    composeRule.onNodeWithTag("chat_model_selector_button").performClick()
    composeRule.onNodeWithTag("model_effort_trigger").performClick()
    composeRule.onNodeWithTag("effort_option_extra_high").performClick()
    assertTrue(captured.any { it is MainUiEvent.SetAgentEffort && it.effort == AgentEffort.EXTRA_HIGH })

    composeRule.onNodeWithTag("composer_permission_selector").performClick()
    composeRule.onNodeWithTag("permission_option_allow_session").performClick()
    assertTrue(captured.any { it is MainUiEvent.SetSessionAutoAllow && it.enabled })

    composeRule.onNodeWithTag("agent_prompt_input").performTextInput("Answer without live search")
    composeRule.onNodeWithTag("agent_send_button").performClick()
    assertTrue(
      captured.any {
        it is MainUiEvent.SubmitAgentPrompt &&
          it.prompt == "Answer without live search" &&
          !it.webSearchEnabled
      }
    )

    composeRule.onNodeWithTag("web_search_toggle").performClick()
    composeRule.onNodeWithTag("agent_prompt_input").performTextInput("Find current web sources")
    composeRule.onNodeWithTag("agent_send_button").performClick()
    assertTrue(
      captured.any {
        it is MainUiEvent.SubmitAgentPrompt &&
          it.prompt == "Find current web sources" &&
          it.webSearchEnabled
      }
    )
  }

  @Test
  fun `streaming state swaps Send for Stop and sidebar creates workspaces with Themes shortcut`() {
    val captured = mutableListOf<MainUiEvent>()

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState =
            MainUiState(
              activeProject = sampleProject,
              projects = listOf(sampleProject),
              loopState = AgentLoopState.Thinking(1, "Searching the web..."),
            ),
          onEvent = { captured += it },
        )
      }
    }

    // Streaming swaps Send for Stop and shows Working...
    composeRule.onNodeWithTag("abort_agent_button").assertIsDisplayed()
    composeRule.onNodeWithTag("agent_send_button").assertDoesNotExist()
    composeRule.onNodeWithTag("streaming_working_indicator").assertIsDisplayed()
    composeRule.onNodeWithTag("web_searching_indicator").assertIsDisplayed()

    // The sidebar creates workspaces, not chats; Themes remains available there.
    composeRule.onNodeWithTag("sidebar_menu_button").performClick()
    composeRule.onNodeWithTag("sidebar_drawer").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_new_workspace_button").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_section_Today").assertDoesNotExist()
    composeRule.onNodeWithTag("sidebar_section_Yesterday").assertDoesNotExist()
    composeRule.onNodeWithTag("sidebar_themes_button").assertIsDisplayed().performClick()
    assertTrue(captured.contains(MainUiEvent.OpenThemesPicker))
  }

  @Test
  fun `agent activity indicator shows concise safe progress labels`() {
    val loopState =
      mutableStateOf<AgentLoopState>(
        AgentLoopState.ExecutingTool(
          toolName = "run_command",
          target = "private-command-arguments",
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AnimatedAgentIndicator(loopState = loopState.value)
      }
    }

    composeRule.onNodeWithTag("agent_activity_label").assertTextEquals("Running command")
    composeRule.onNodeWithText("private-command-arguments").assertDoesNotExist()

    composeRule.runOnIdle {
      loopState.value = AgentLoopState.Thinking(1, "Searching the web...")
    }
    composeRule.onNodeWithTag("agent_activity_label").assertTextEquals("Searching the web")
    assertEquals("Thinking", thinkingActivityLabel("A".repeat(80)))
    assertEquals(36, executingActivityLabel("x".repeat(80)).length)
  }
}
