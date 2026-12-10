package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ModelCategory
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun ProviderDetailModelsTab(
  activeProvider: SavedProviderConfig,
  isFetchingModels: Boolean,
  isBatchTestingModels: Boolean,
  testingModelIds: Set<String>,
  manualModelIdInput: String,
  onManualModelIdChange: (String) -> Unit,
  manualModelNameInput: String,
  onManualModelNameChange: (String) -> Unit,
  modelSearchQuery: String,
  onModelSearchQueryChange: (String) -> Unit,
  selectedCategory: ModelCategory,
  onSelectCategory: (ModelCategory) -> Unit,
  draftEnabledModels: Set<String>,
  onUpdateDraftEnabledModels: (Set<String>) -> Unit,
  onFetchModels: (providerId: String) -> Unit,
  onTestSingleModel: (providerId: String, modelId: String) -> Unit,
  onTestAllModels: (providerId: String, modelIds: List<String>) -> Unit,
  onStopBatchModelTesting: () -> Unit,
  onAddManualModel: (providerId: String, modelId: String, displayName: String?) -> Unit,
  onRemoveManualModel: (providerId: String, modelId: String) -> Unit,
  onSaveEnabledModels: (providerId: String, enabledModelIds: List<String>) -> Unit,
  onStatusMessage: (String) -> Unit,
) {
  // Action Card: Fetch Models
  Surface(
    shape = MaterialTheme.shapes.small,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("provider_models_header_card"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "MODELS REPOSITORY",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text =
            "${activeProvider.fetchedModels.size} available · ${draftEnabledModels.size} enabled in chat",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
      }

      val canFetch = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
      OutlinedButton(
        onClick = { onFetchModels(activeProvider.providerId) },
        enabled = canFetch && !isFetchingModels,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.heightIn(min = 48.dp).testTag("provider_fetch_models_button"),
      ) {
        if (isFetchingModels) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Fetching...")
        } else {
          Icon(
            imageVector = Icons.Outlined.CloudDownload,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.action_fetch_models))
        }
      }
    }
  }

  if (activeProvider.providerId == "kilo-gateway-free") {
    Surface(
      shape = MaterialTheme.shapes.small,
      color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth().testTag("kilo_default_model_info_card"),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text(
          text = "DEFAULT ROUTE READY",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = "Kilo Gateway uses kilo-auto/free by default—no extra model selection is required.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }
  }

  // Add Model Manually Card
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("add_manual_model_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = "ADD MODEL MANUALLY",
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text =
          "Enter any model ID supported by ${activeProvider.displayName} (e.g. gpt-4.1-mini, sonar-pro, or claude-3-7-sonnet-latest) to test and use it directly.",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = manualModelIdInput,
          onValueChange = onManualModelIdChange,
          label = { Text("Model ID") },
          placeholder = { Text("e.g. gpt-4.1-mini", style = ShellCodeTextStyles.codeSnippet) },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.weight(1.3f).testTag("manual_model_id_input"),
        )

        OutlinedTextField(
          value = manualModelNameInput,
          onValueChange = onManualModelNameChange,
          label = { Text("Display Name") },
          placeholder = { Text("Optional") },
          singleLine = true,
          textStyle = MaterialTheme.typography.bodySmall,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.weight(1f).testTag("manual_model_name_input"),
        )
      }

      Button(
        onClick = {
          val cleanId = manualModelIdInput.trim()
          if (cleanId.isNotBlank()) {
            onAddManualModel(
              activeProvider.providerId,
              cleanId,
              manualModelNameInput.trim().ifEmpty { null },
            )
            onUpdateDraftEnabledModels(draftEnabledModels + cleanId)
            onManualModelIdChange("")
            onManualModelNameChange("")
          }
        },
        enabled = manualModelIdInput.isNotBlank(),
        shape = MaterialTheme.shapes.small,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        modifier =
          Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("add_manual_model_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.Add,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("Add Model to ${activeProvider.displayName}")
      }
    }
  }

  // Category Filter Pills
  val allModels = activeProvider.fetchedModels
  val categoryCounts =
    remember(allModels) {
      ModelCategory.entries.associateWith { cat ->
        when (cat) {
          ModelCategory.ALL -> allModels.size
          else -> allModels.count { cat in it.effectiveCategories }
        }
      }
    }

  val availableCategories =
    remember(categoryCounts) {
      ModelCategory.entries.filter { cat ->
        cat == ModelCategory.ALL || (categoryCounts[cat] ?: 0) > 0
      }
    }

  if (allModels.isNotEmpty()) {
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      availableCategories.forEach { category ->
        val selected = selectedCategory == category
        val count = categoryCounts[category] ?: 0
        val legacyTag =
          when (category) {
            ModelCategory.ALL -> "model_tier_filter_all"
            ModelCategory.FREE -> "model_tier_filter_free"
            ModelCategory.PAID -> "model_tier_filter_paid"
            else -> "model_category_${category.name.lowercase()}"
          }
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (selected) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.surfaceSubtle,
          border =
            BorderStroke(
              1.dp,
              if (selected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
            ),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.heightIn(min = 40.dp)
              .testTag(legacyTag)
              .clickable { onSelectCategory(category) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "${category.label} ($count)",
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }

  // Real Search Field
  if (allModels.isNotEmpty()) {
    OutlinedTextField(
      value = modelSearchQuery,
      onValueChange = onModelSearchQueryChange,
      placeholder = { Text("Search by model ID or name...", style = MaterialTheme.typography.bodySmall) },
      leadingIcon = {
        Icon(
          imageVector = Icons.Outlined.Search,
          contentDescription = null,
          tint = ShellTheme.colors.secondaryText,
          modifier = Modifier.size(18.dp),
        )
      },
      trailingIcon = {
        if (modelSearchQuery.isNotEmpty()) {
          IconButton(onClick = { onModelSearchQueryChange("") }) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Clear search",
              modifier = Modifier.size(16.dp),
            )
          }
        }
      },
      singleLine = true,
      textStyle = ShellCodeTextStyles.codeSnippet,
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedBorderColor = MaterialTheme.colorScheme.onSurface,
          unfocusedBorderColor = ShellTheme.colors.border,
        ),
      modifier = Modifier.fillMaxWidth().testTag("provider_model_filter_input"),
    )
  }

  // Filtered Model Results
  val filteredModels =
    remember(allModels, selectedCategory, modelSearchQuery) {
      val q = modelSearchQuery.trim()
      allModels.filter { model ->
        val matchesCategory =
          selectedCategory == ModelCategory.ALL || selectedCategory in model.effectiveCategories
        val matchesQuery =
          q.isEmpty() ||
            model.id.contains(q, ignoreCase = true) ||
            model.displayName.contains(q, ignoreCase = true)
        matchesCategory && matchesQuery
      }
    }

  if (filteredModels.isNotEmpty()) {
    val workingModelIds =
      filteredModels.filter { it.testStatus == ModelTestStatus.PASSED }.map { it.id }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val canTestModels = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
      OutlinedButton(
        onClick = {
          if (isBatchTestingModels) {
            onStopBatchModelTesting()
          } else {
            onTestAllModels(activeProvider.providerId, filteredModels.map { it.id })
          }
        },
        enabled = canTestModels && (filteredModels.isNotEmpty() || isBatchTestingModels),
        shape = MaterialTheme.shapes.small,
        border =
          BorderStroke(
            1.dp,
            if (isBatchTestingModels) ShellTheme.colors.dangerAccent
            else MaterialTheme.colorScheme.onSurface,
          ),
        modifier =
          Modifier.weight(1f)
            .heightIn(min = 48.dp)
            .testTag("provider_test_all_models_button"),
      ) {
        if (isBatchTestingModels) {
          Icon(
            imageVector = Icons.Outlined.Stop,
            contentDescription = null,
            tint = ShellTheme.colors.dangerAccent,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Stop Testing", style = MaterialTheme.typography.labelMedium)
        } else {
          Icon(
            imageVector = Icons.Outlined.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            "Test All (${filteredModels.size})",
            style = MaterialTheme.typography.labelMedium,
          )
        }
      }

      OutlinedButton(
        onClick = {
          onUpdateDraftEnabledModels(draftEnabledModels + workingModelIds)
          onStatusMessage(
            "Selected ${workingModelIds.size} verified model(s). Tap Save Models to apply."
          )
        },
        enabled = workingModelIds.isNotEmpty(),
        shape = MaterialTheme.shapes.small,
        border =
          BorderStroke(
            1.dp,
            if (workingModelIds.isNotEmpty()) ShellTheme.colors.diffAddedText
            else ShellTheme.colors.border,
          ),
        modifier =
          Modifier.weight(1f)
            .heightIn(min = 48.dp)
            .testTag("provider_select_working_models_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.DoneAll,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          "Select Working (${workingModelIds.size})",
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }

    LazyColumn(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(max = 380.dp)
          .testTag("fetched_models_list"),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      items(filteredModels, key = { it.id }, contentType = { "model_item" }) { model ->
        val isChecked = model.id in draftEnabledModels
        val isTestingThis = model.id in testingModelIds
        val canTestThis = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured

        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (isChecked) ShellTheme.colors.surfaceSubtle
            else MaterialTheme.colorScheme.surface,
          border =
            BorderStroke(
              1.dp,
              if (isChecked) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.border,
            ),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.fillMaxWidth().clickable {
              onUpdateDraftEnabledModels(
                if (isChecked) draftEnabledModels - model.id
                else draftEnabledModels + model.id
              )
            },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Checkbox(
              checked = isChecked,
              onCheckedChange = { checked ->
                onUpdateDraftEnabledModels(
                  if (checked) draftEnabledModels + model.id
                  else draftEnabledModels - model.id
                )
              },
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .testTag("model_checkbox_${model.id}"),
            )

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = model.id,
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )

                if (model.isManual) {
                  Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = ShellTheme.colors.surfaceSubtle,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                  ) {
                    Text(
                      text = "MANUAL",
                      style = ShellCodeTextStyles.toolBadge,
                      color = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                  }
                }

                if (model.isAlwaysFree || model.tier != ModelTier.UNKNOWN) {
                  val badgeText =
                    when {
                      model.isAlwaysFree -> "ALWAYS FREE"
                      else -> model.tier.badge
                    }
                  val isFreeBadge = model.isAlwaysFree || model.tier == ModelTier.FREE
                  Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = ShellTheme.colors.surfaceSubtle,
                    border =
                      BorderStroke(
                        1.dp,
                        if (isFreeBadge) ShellTheme.colors.diffAddedText
                        else ShellTheme.colors.border,
                      ),
                  ) {
                    Text(
                      text = badgeText,
                      style = ShellCodeTextStyles.toolBadge,
                      color =
                        if (isFreeBadge) ShellTheme.colors.diffAddedText
                        else ShellTheme.colors.secondaryText,
                      modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                  }
                }
                if (model.lastLatencyMs != null) {
                  Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = ShellTheme.colors.surfaceSubtle,
                    border = BorderStroke(1.dp, ShellTheme.colors.border),
                  ) {
                    Text(
                      text = "${model.lastLatencyMs}ms",
                      style = ShellCodeTextStyles.toolBadge,
                      color = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                  }
                }
              }

              val displayCats = model.effectiveCategories - ModelCategory.ALL - ModelCategory.FREE - ModelCategory.PAID
              if (displayCats.isNotEmpty()) {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  displayCats.take(3).forEach { cat ->
                    Text(
                      text = cat.label,
                      style = MaterialTheme.typography.labelSmall,
                      color = ShellTheme.colors.secondaryText,
                    )
                  }
                }
              }

              if (model.testStatus != ModelTestStatus.UNTESTED) {
                val statusLabel =
                  when (model.testStatus) {
                    ModelTestStatus.TESTING -> "Sending verification message..."
                    ModelTestStatus.PASSED -> model.testMessage ?: "PASS"
                    ModelTestStatus.FAILED -> model.testMessage ?: "FAILED"
                    ModelTestStatus.UNTESTED -> ""
                  }
                Text(
                  text = statusLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color =
                    when (model.testStatus) {
                      ModelTestStatus.PASSED -> ShellTheme.colors.diffAddedText
                      ModelTestStatus.FAILED -> ShellTheme.colors.dangerAccent
                      else -> ShellTheme.colors.secondaryText
                    },
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            OutlinedButton(
              onClick = { onTestSingleModel(activeProvider.providerId, model.id) },
              enabled = canTestThis && !isTestingThis,
              shape = MaterialTheme.shapes.extraSmall,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              modifier =
                Modifier.heightIn(min = 44.dp).testTag("test_model_button_${model.id}"),
            ) {
              if (isTestingThis) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
              } else {
                Text(
                  text = stringResource(R.string.action_test_model),
                  style = MaterialTheme.typography.labelSmall,
                )
              }
            }

            if (model.isManual) {
              IconButton(
                onClick = { onRemoveManualModel(activeProvider.providerId, model.id) },
                modifier =
                  Modifier.minimumInteractiveComponentSize()
                    .testTag("remove_manual_model_button_${model.id}"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.DeleteOutline,
                  contentDescription = "Remove manual model",
                  tint = ShellTheme.colors.dangerAccent,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    }

    Button(
      onClick = {
        val orderedSelection =
          activeProvider.fetchedModels
            .map { it.id }
            .filter { it in draftEnabledModels }
        val extraSelections =
          draftEnabledModels.filter { id -> activeProvider.fetchedModels.none { it.id == id } }
        onSaveEnabledModels(activeProvider.providerId, orderedSelection + extraSelections)
      },
      shape = MaterialTheme.shapes.small,
      elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("save_selected_models_button"),
    ) {
      Text("${stringResource(R.string.action_save_models)} (${draftEnabledModels.size})")
    }
  } else {
    Surface(
      shape = MaterialTheme.shapes.extraSmall,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth().testTag("empty_models_card"),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text =
            if (activeProvider.fetchedModels.isEmpty()) {
              if (!activeProvider.requiresApiKey) {
                "No models loaded yet. Tap 'Fetch Models' above to query ${activeProvider.displayName}'s endpoint, or type a model ID directly in 'Add Model Manually'."
              } else {
                "No models loaded yet. Save an API key on the 'API Keys' tab and tap 'Fetch Models', or enter any model ID directly in 'Add Model Manually'."
              }
            } else {
              "No models match category '${selectedCategory.label}' or filter '$modelSearchQuery'."
            },
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
      }
    }
  }
}
