package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ModelTierClassifier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProviderFreeCategory
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.presentation.shell.components.ProviderConfigSection
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class AwesomeFreeAiApisCatalogAndUiTest {
  @get:Rule val composeRule = createComposeRule()

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("awesome_free_apis_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `all 53 preconfigured providers have unique identifiers valid categories and api setup steps`() {
    assertEquals(53, PRECONFIGURED_PROVIDERS.size)
    assertEquals(53, PRECONFIGURED_PROVIDERS.map { it.id }.toSet().size)
    assertEquals(53, PRECONFIGURED_PROVIDERS.map { it.slug }.toSet().size)
    assertEquals(53, PRECONFIGURED_PROVIDERS.map { it.keystoreAlias }.toSet().size)

    PRECONFIGURED_PROVIDERS.forEach { entry ->
      assertTrue("${entry.id} must use HTTPS", entry.defaultBaseUrl.startsWith("https://"))
      assertTrue("${entry.id} must have portal URL", entry.apiKeyPortalUrl?.startsWith("https://") == true)
      assertTrue("${entry.id} must define freeTierSummary", entry.freeTierSummary.isNotBlank())
      assertTrue(
        "${entry.id} must define >= 3 setup steps",
        entry.howToGetApiSteps.size >= 3 && entry.howToGetApiSteps.all { it.isNotBlank() },
      )
      assertFalse(
        "Preconfigured providers should not use CUSTOM category",
        entry.freeCategory == ProviderFreeCategory.CUSTOM,
      )
    }

    val byCategory = PRECONFIGURED_PROVIDERS.groupBy { it.freeCategory }
    assertEquals(23, byCategory[ProviderFreeCategory.PERMANENT_FREE]?.size)
    assertEquals(4, byCategory[ProviderFreeCategory.RENEWABLE_CREDITS]?.size)
    assertEquals(22, byCategory[ProviderFreeCategory.ONE_TIME_TRIAL]?.size)
    assertEquals(4, byCategory[ProviderFreeCategory.PAID_BYOK]?.size)

    val anthropicIds =
      PRECONFIGURED_PROVIDERS
        .filter { it.protocol == LlmProviderType.ANTHROPIC }
        .map { it.id }
        .toSet()
    assertEquals(
      setOf(
        "anthropic",
      ),
      anthropicIds,
    )
  }

  @Test
  fun `modelTierClassifier classifies new permanent free and renewable providers cleanly`() {
    listOf(
      "orcarouter",
      "sambanova",
      "ovhcloud",
      "opencode-zen",
      "voidai",
      "arcee",
      "iflow",
      "cloudflare",
      "electronhub",
      "glhf",
    ).forEach { id ->
      assertEquals(
        "$id should classify as FREE",
        ModelTier.FREE,
        ModelTierClassifier.classify(id, "test-model").first,
      )
    }
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("zhipu-bigmodel", "glm-4.7-flash").first)
    assertEquals(ModelTier.PAID, ModelTierClassifier.classify("zhipu-bigmodel", "glm-4-plus").first)
    assertEquals(ModelTier.UNKNOWN, ModelTierClassifier.classify("fireworks", "accounts/fireworks/models/llama-v3p3-70b-instruct").first)
  }

  @Test
  fun `secureKeyVault propagates category metadata and persists custom endpoint url for cloudflare`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "cloudflare_endpoint", dispatcher)

      val cloudflare = vault.observeProviderConfigs().value.first { it.providerId == "cloudflare" }
      assertEquals(ProviderFreeCategory.RENEWABLE_CREDITS, cloudflare.freeCategory)
      assertTrue(cloudflare.allowsCustomBaseUrl)
      assertTrue(cloudflare.howToGetApiSteps.isNotEmpty())
      assertFalse(cloudflare.requiresCreditCard)

      val insecure = vault.updateProviderBaseUrl("cloudflare", "http://insecure.cloudflare.example/v1")
      assertTrue(insecure.isFailure)

      val fixedEndpointReject = vault.updateProviderBaseUrl("openai", "https://custom.openai.example/v1")
      assertTrue(fixedEndpointReject.isFailure)

      val customCfUrl = "https://api.cloudflare.com/client/v4/accounts/abc123account/ai/v1"
      vault.updateProviderBaseUrl("cloudflare", "$customCfUrl/").getOrThrow()
      val updated = vault.observeProviderConfigs().value.first { it.providerId == "cloudflare" }
      assertEquals(customCfUrl, updated.baseUrl)

      // Confirm persisted across vault reload
      val reloadedPrefs = app.getSharedPreferences("awesome_free_apis_vault_cloudflare_endpoint", Context.MODE_PRIVATE)
      val reloadedVault = SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = reloadedPrefs)
      assertEquals(
        customCfUrl,
        reloadedVault.observeProviderConfigs().value.first { it.providerId == "cloudflare" }.baseUrl,
      )
    }

  @Test
  fun `providerDirectory filters by awesome-free-ai-apis categories and shows setup guide in detail view`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "ui_filters", Dispatchers.Unconfined)
    val allProviders: List<SavedProviderConfig> = vault.observeProviderConfigs().value

    var selectedProviderId by mutableStateOf("openai")
    var isDetailOpen by mutableStateOf(false)
    var updatedEndpoint: Pair<String, String>? = null

    composeRule.setContent {
      ShellPilotTheme {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
          ProviderConfigSection(
            providers = allProviders,
            selectedProviderId = selectedProviderId,
            isDetailOpen = isDetailOpen,
            isTestingKey = false,
            keyValidationMessage = null,
            keyValidationSuccess = null,
            isFetchingModels = false,
            testingModelIds = emptySet(),
            onSelectProvider = { selectedProviderId = it },
            onOpenProviderDetail = { id ->
              selectedProviderId = id
              isDetailOpen = true
            },
            onTestProviderKey = { _, _, _, _, _ -> },
            onSavePreconfiguredKey = { _, _ -> },
            onSaveCustomProvider = { _, _, _, _, _ -> },
            onRevokeProviderKey = {},
            onDeleteCustomProvider = {},
            onUpdateProviderEndpointUrl = { id, url -> updatedEndpoint = id to url },
            onFetchModels = {},
            onTestSingleModel = { _, _ -> },
            onSaveEnabledModels = { _, _ -> },
          )
        }
      }
    }

      // Filter chips visible
      composeRule.onNodeWithTag("provider_category_filter_row").assertIsDisplayed()

      // Switch to Renewable Credits -> Cloudflare appears, OpenAI is filtered out
      composeRule.onNodeWithTag("provider_category_filter_renewable_credits").performScrollTo().performClick()
      composeRule.onNodeWithTag("provider_card_cloudflare").assertIsDisplayed()
      assertTrue(composeRule.onAllNodesWithTag("provider_card_openai").fetchSemanticsNodes().isEmpty())

      // Switch to Anthropic -> Anthropic Claude appears
      composeRule.onNodeWithTag("provider_category_filter_anthropic").performScrollTo().performClick()
      composeRule.onNodeWithTag("provider_card_anthropic").assertIsDisplayed()

      // Switch to One-Time Trial -> Fireworks AI appears
      composeRule.onNodeWithTag("provider_category_filter_one_time_trial").performScrollTo().performClick()
      composeRule.onNodeWithTag("provider_card_fireworks").assertIsDisplayed()

      // Back to Renewable Credits and open Cloudflare Workers AI detail view
      composeRule.onNodeWithTag("provider_category_filter_renewable_credits").performScrollTo().performClick()
      composeRule.onNodeWithTag("provider_card_cloudflare").performClick()

      // Verify locked endpoint card, editable account URL controls, and How to Get API Key guide
      composeRule.onNodeWithTag("provider_locked_endpoint_card").assertIsDisplayed()
      composeRule.onNodeWithTag("provider_how_to_get_key_card").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithText("HOW TO GET YOUR API KEY").assertIsDisplayed()
      composeRule.onNodeWithTag("provider_endpoint_note_banner").assertIsDisplayed()

      // Edit Cloudflare account URL inline
      composeRule.onNodeWithTag("provider_edit_endpoint_button").performScrollTo().performClick()
      val newCfUrl = "https://api.cloudflare.com/client/v4/accounts/myacct99/ai/v1"
      composeRule.onNodeWithTag("provider_editable_endpoint_input").performScrollTo().performTextReplacement(newCfUrl)
      composeRule.onNodeWithTag("provider_save_endpoint_button").performScrollTo().performClick()
      assertEquals("cloudflare" to newCfUrl, updatedEndpoint)
    }
}
