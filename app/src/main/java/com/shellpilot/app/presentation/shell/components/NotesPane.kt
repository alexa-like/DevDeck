package com.shellpilot.app.presentation.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.domain.model.NoteStylePreset
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DEFAULT_NOTE_TOPICS =
  listOf("General", "Architecture", "Bugs", "Commands", "Ideas", "Specs")

internal object NoteFormattingHelper {
  fun wrapSelection(
    value: TextFieldValue,
    prefix: String,
    suffix: String,
    placeholder: String,
  ): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(0, text.length)
    val selected = text.substring(start, end)
    return if (selected.isEmpty()) {
      val inserted = "$prefix$placeholder$suffix"
      val updated = text.substring(0, start) + inserted + text.substring(end)
      TextFieldValue(
        text = updated,
        selection = TextRange(start + prefix.length, start + prefix.length + placeholder.length),
      )
    } else {
      val inserted = "$prefix$selected$suffix"
      val updated = text.substring(0, start) + inserted + text.substring(end)
      TextFieldValue(
        text = updated,
        selection = TextRange(start + prefix.length, start + prefix.length + selected.length),
      )
    }
  }

  fun prefixCurrentLine(
    value: TextFieldValue,
    linePrefix: String,
  ): TextFieldValue {
    val text = value.text
    val cursor = value.selection.start.coerceIn(0, text.length)
    val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { idx ->
      if (idx < 0 || cursor == 0) 0 else idx + 1
    }
    val updated = text.substring(0, lineStart) + linePrefix + text.substring(lineStart)
    return TextFieldValue(
      text = updated,
      selection = TextRange((cursor + linePrefix.length).coerceIn(0, updated.length)),
    )
  }
}

@Composable
fun NotesPane(
  notes: List<WorkspaceNote>,
  selectedNoteId: String?,
  onSelectNote: (String?) -> Unit,
  onCreateNote: (title: String, topic: String) -> Unit,
  onSaveNote: (WorkspaceNote) -> Unit,
  onToggleReadOnly: (String) -> Unit,
  onTogglePinned: (String) -> Unit,
  onDeleteNote: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedTopicFilter by remember { mutableStateOf("All") }
  var isCreateDialogOpen by remember { mutableStateOf(false) }

  val selectedNote = remember(notes, selectedNoteId) {
    notes.firstOrNull { it.id == selectedNoteId }
  }

  val availableTopics =
    remember(notes) {
      (DEFAULT_NOTE_TOPICS + notes.map { it.topic.trim() }.filter { it.isNotEmpty() }).distinct()
    }

  val filteredNotes =
    remember(notes, searchQuery, selectedTopicFilter) {
      val q = searchQuery.trim()
      notes.filter { note ->
        val topicOk =
          selectedTopicFilter == "All" ||
            note.topic.equals(selectedTopicFilter, ignoreCase = true)
        val searchOk =
          q.isEmpty() ||
            note.title.contains(q, ignoreCase = true) ||
            note.topic.contains(q, ignoreCase = true) ||
            note.content.contains(q, ignoreCase = true)
        topicOk && searchOk
      }
    }

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier =
      modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .imePadding()
        .testTag("notes_pane"),
  ) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val isWide = maxWidth >= 600.dp

      if (isWide) {
        Row(modifier = Modifier.fillMaxSize()) {
          NotesLibraryColumn(
            notes = filteredNotes,
            totalNotesCount = notes.size,
            selectedNoteId = selectedNote?.id,
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            topics = availableTopics,
            selectedTopicFilter = selectedTopicFilter,
            onSelectTopicFilter = { selectedTopicFilter = it },
            onSelectNote = { onSelectNote(it) },
            onOpenNewNote = { isCreateDialogOpen = true },
            modifier = Modifier.weight(0.42f).fillMaxHeight(),
          )
          VerticalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          Box(modifier = Modifier.weight(0.58f).fillMaxHeight()) {
            if (selectedNote != null) {
              NoteEditorView(
                note = selectedNote,
                availableTopics = availableTopics,
                showBackButton = false,
                onBack = { onSelectNote(null) },
                onSaveNote = onSaveNote,
                onToggleReadOnly = { onToggleReadOnly(selectedNote.id) },
                onTogglePinned = { onTogglePinned(selectedNote.id) },
                onDeleteNote = { onDeleteNote(selectedNote.id) },
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              EmptyNoteSelectionState(
                onOpenNewNote = { isCreateDialogOpen = true },
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
        }
      } else {
        if (selectedNote != null) {
          BackHandler {
            onSelectNote(null)
          }
          NoteEditorView(
            note = selectedNote,
            availableTopics = availableTopics,
            showBackButton = true,
            onBack = { onSelectNote(null) },
            onSaveNote = onSaveNote,
            onToggleReadOnly = { onToggleReadOnly(selectedNote.id) },
            onTogglePinned = { onTogglePinned(selectedNote.id) },
            onDeleteNote = { onDeleteNote(selectedNote.id) },
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          NotesLibraryColumn(
            notes = filteredNotes,
            totalNotesCount = notes.size,
            selectedNoteId = null,
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            topics = availableTopics,
            selectedTopicFilter = selectedTopicFilter,
            onSelectTopicFilter = { selectedTopicFilter = it },
            onSelectNote = { onSelectNote(it) },
            onOpenNewNote = { isCreateDialogOpen = true },
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }
  }

  if (isCreateDialogOpen) {
    CreateNoteDialog(
      availableTopics = availableTopics,
      onConfirm = { title, topic ->
        isCreateDialogOpen = false
        onCreateNote(title, topic)
      },
      onDismiss = { isCreateDialogOpen = false },
    )
  }
}

@Composable
private fun NotesLibraryColumn(
  notes: List<WorkspaceNote>,
  totalNotesCount: Int,
  selectedNoteId: String?,
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  topics: List<String>,
  selectedTopicFilter: String,
  onSelectTopicFilter: (String) -> Unit,
  onSelectNote: (String) -> Unit,
  onOpenNewNote: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme

  Column(modifier = modifier.testTag("notes_list_pane")) {
    // Top Header
    Surface(
      color = activeTheme.surfaceSolid,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.padding(start = 8.dp),
        ) {
          Column {
            Text(
              text = "Notes",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "$totalNotesCount ${if (totalNotesCount == 1) "note" else "notes"}",
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.secondaryText,
            )
          }
        }

        Button(
          onClick = onOpenNewNote,
          shape = CircleShape,
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
          modifier = Modifier.heightIn(min = 40.dp).testTag("notes_new_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("New Note", style = MaterialTheme.typography.labelMedium)
        }
      }
    }
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    // Search Bar
    Surface(
      shape = RoundedCornerShape(10.dp),
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 8.dp)
          .heightIn(min = 40.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Search,
          contentDescription = null,
          tint = ShellTheme.colors.secondaryText,
          modifier = Modifier.size(16.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
          if (searchQuery.isEmpty()) {
            Text(
              text = "Search notes or topics...",
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
          }
          BasicTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().testTag("notes_search_input"),
          )
        }
        if (searchQuery.isNotEmpty()) {
          IconButton(
            onClick = { onSearchChange("") },
            modifier = Modifier.size(24.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Clear note search",
              tint = ShellTheme.colors.secondaryText,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
    }

    // Topic Filter Strip
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      val filters = listOf("All") + topics
      filters.forEach { topic ->
        val isActive = selectedTopicFilter.equals(topic, ignoreCase = true)
        Surface(
          onClick = { onSelectTopicFilter(topic) },
          shape = CircleShape,
          color =
            if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            else ShellTheme.colors.surfaceSubtle,
          border =
            BorderStroke(
              1.dp,
              if (isActive) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
            ),
          modifier = Modifier.testTag("notes_topic_filter_$topic"),
        ) {
          Text(
            text = topic,
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (isActive) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(6.dp))
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    if (notes.isEmpty()) {
      Box(
        modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.size(52.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
              )
            }
          }
          Text(
            text =
              if (totalNotesCount == 0) "No workspace notes yet"
              else "No matching notes",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Jot down architecture specs, commands, bugs, or rich formatted ideas.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Button(
            onClick = onOpenNewNote,
            shape = CircleShape,
            modifier = Modifier.heightIn(min = 48.dp).testTag("notes_empty_create_button"),
          ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Create Note")
          }
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(items = notes, key = { it.id }) { note ->
          val isSelected = note.id == selectedNoteId
          NoteListCard(
            note = note,
            isSelected = isSelected,
            onClick = { onSelectNote(note.id) },
          )
        }
      }
    }
  }
}

@Composable
private fun NoteListCard(
  note: WorkspaceNote,
  isSelected: Boolean,
  onClick: () -> Unit,
) {
  val dateLabel =
    remember(note.updatedAtMs) {
      SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(note.updatedAtMs))
    }
  Surface(
    shape = RoundedCornerShape(14.dp),
    color =
      if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
      else MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        if (isSelected) 1.5.dp else 1.dp,
        if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
      ),
    modifier =
      Modifier.fillMaxWidth()
        .clickable(onClick = onClick)
        .testTag("note_card_${note.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f),
        ) {
          if (note.isPinned) {
            Icon(
              imageVector = Icons.Outlined.PushPin,
              contentDescription = "Pinned",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(14.dp),
            )
          }
          Text(
            text = note.title.ifBlank { "Untitled Note" },
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (note.isReadOnly) {
          Surface(
            shape = CircleShape,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Read-only",
                tint = ShellTheme.colors.secondaryText,
                modifier = Modifier.size(11.dp),
              )
              Text(
                text = "READ ONLY",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }
        }
      }

      if (note.content.isNotBlank()) {
        Text(
          text = note.content.replace('\n', ' ').trim(),
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ) {
          Text(
            text = note.topic,
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
          )
        }

        Text(
          text = "${note.stylePreset.label} · $dateLabel",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
      }
    }
  }
}

@Composable
private fun NoteEditorView(
  note: WorkspaceNote,
  availableTopics: List<String>,
  showBackButton: Boolean,
  onBack: () -> Unit,
  onSaveNote: (WorkspaceNote) -> Unit,
  onToggleReadOnly: () -> Unit,
  onTogglePinned: () -> Unit,
  onDeleteNote: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var titleState by remember(note.id) { mutableStateOf(note.title) }
  var topicState by remember(note.id) { mutableStateOf(note.topic) }
  var bodyValue by remember(note.id) { mutableStateOf(TextFieldValue(note.content)) }
  var isPreviewMode by remember(note.id) { mutableStateOf(false) }
  var showTopicPicker by remember { mutableStateOf(false) }
  var showStyleMenu by remember { mutableStateOf(false) }
  var showDeleteDialog by remember { mutableStateOf(false) }

  // Keep local text fields synced cleanly if note properties mutate externally
  androidx.compose.runtime.LaunchedEffect(note.title, note.topic, note.content) {
    if (titleState != note.title) titleState = note.title
    if (topicState != note.topic) topicState = note.topic
    if (bodyValue.text != note.content) {
      bodyValue = bodyValue.copy(text = note.content)
    }
  }

  val persistChanges: (
    newTitle: String,
    newTopic: String,
    newBody: String,
    newStyle: NoteStylePreset,
  ) -> Unit = { t, tp, b, style ->
    if (!note.isReadOnly) {
      onSaveNote(
        note.copy(
          title = t,
          topic = tp.ifBlank { "General" },
          content = b,
          stylePreset = style,
        )
      )
    }
  }

  val fontFamily =
    when (note.stylePreset) {
      NoteStylePreset.MONOSPACE -> FontFamily.Monospace
      NoteStylePreset.EDITORIAL -> FontFamily.Serif
      NoteStylePreset.STANDARD,
      NoteStylePreset.COMPACT -> FontFamily.SansSerif
    }
  val bodyFontSize =
    when (note.stylePreset) {
      NoteStylePreset.COMPACT -> 13.5.sp
      NoteStylePreset.EDITORIAL -> 16.sp
      NoteStylePreset.STANDARD,
      NoteStylePreset.MONOSPACE -> 15.sp
    }

  val activeTheme = ShellTheme.appTheme

  Column(modifier = modifier.testTag("note_detail_pane")) {
    // Top Toolbar
    Surface(
      color = activeTheme.surfaceSolid,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f),
        ) {
          if (showBackButton) {
            IconButton(
              onClick = onBack,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("note_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back to notes list",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          Surface(
            onClick = onToggleReadOnly,
            shape = CircleShape,
            color =
              if (note.isReadOnly) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
              else ShellTheme.colors.surfaceSubtle,
            border =
              BorderStroke(
                1.dp,
                if (note.isReadOnly) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
              ),
            modifier = Modifier.heightIn(min = 36.dp).testTag("note_readonly_toggle"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Icon(
                imageVector =
                  if (note.isReadOnly) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint =
                  if (note.isReadOnly) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(15.dp),
              )
              Text(
                text = if (note.isReadOnly) "Read-Only" else "Editable",
                style = MaterialTheme.typography.labelMedium,
                color =
                  if (note.isReadOnly) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          if (!note.isReadOnly) {
            IconButton(
              onClick = { isPreviewMode = !isPreviewMode },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("note_preview_toggle"),
            ) {
              Icon(
                imageVector = if (isPreviewMode) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                contentDescription = if (isPreviewMode) "Edit note" else "Preview formatted note",
                tint =
                  if (isPreviewMode) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          Box {
            IconButton(
              onClick = { showStyleMenu = true },
              enabled = !note.isReadOnly,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("note_style_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.FormatSize,
                contentDescription = "Note typography style",
                tint =
                  if (note.isReadOnly) ShellTheme.colors.secondaryText.copy(alpha = 0.4f)
                  else MaterialTheme.colorScheme.onSurface,
              )
            }

            DropdownMenu(
              expanded = showStyleMenu,
              onDismissRequest = { showStyleMenu = false },
            ) {
              NoteStylePreset.entries.forEach { preset ->
                DropdownMenuItem(
                  text = {
                    Row(
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Text(preset.label)
                      if (preset == note.stylePreset) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("✓", color = MaterialTheme.colorScheme.primary)
                      }
                    }
                  },
                  onClick = {
                    showStyleMenu = false
                    persistChanges(titleState, topicState, bodyValue.text, preset)
                  },
                  modifier = Modifier.testTag("note_style_preset_${preset.name.lowercase()}"),
                )
              }
            }
          }

          IconButton(
            onClick = onTogglePinned,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("note_pin_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.PushPin,
              contentDescription = if (note.isPinned) "Unpin note" else "Pin note",
              tint =
                if (note.isPinned) MaterialTheme.colorScheme.primary
                else ShellTheme.colors.secondaryText,
            )
          }

          IconButton(
            onClick = { showDeleteDialog = true },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("note_delete_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = "Delete note",
              tint = ShellTheme.colors.dangerAccent,
            )
          }
        }
      }
    }
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    // Scrollable Note Document Area
    Column(
      modifier =
        Modifier.weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Topic Selector Row
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Box {
          Surface(
            onClick = { if (!note.isReadOnly) showTopicPicker = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.testTag("note_topic_chip"),
          ) {
            Text(
              text = "# ${topicState.ifBlank { "General" }}",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
          }

          DropdownMenu(
            expanded = showTopicPicker,
            onDismissRequest = { showTopicPicker = false },
          ) {
            availableTopics.forEach { topic ->
              DropdownMenuItem(
                text = { Text(topic) },
                onClick = {
                  showTopicPicker = false
                  topicState = topic
                  persistChanges(titleState, topic, bodyValue.text, note.stylePreset)
                },
                modifier = Modifier.testTag("note_topic_option_$topic"),
              )
            }
          }
        }

        if (!note.isReadOnly) {
          BasicTextField(
            value = topicState,
            onValueChange = { updatedTopic ->
              topicState = updatedTopic
              persistChanges(titleState, updatedTopic, bodyValue.text, note.stylePreset)
            },
            singleLine = true,
            textStyle =
              MaterialTheme.typography.labelMedium.copy(
                color = ShellTheme.colors.secondaryText,
              ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
              if (topicState.isEmpty()) {
                Text(
                  text = "Custom topic...",
                  style = MaterialTheme.typography.labelMedium,
                  color = ShellTheme.colors.secondaryText.copy(alpha = 0.6f),
                )
              }
              inner()
            },
            modifier = Modifier.weight(1f).testTag("note_topic_input"),
          )
        }
      }

      // Heading / Title
      if (note.isReadOnly || isPreviewMode) {
        Text(
          text = titleState.ifBlank { "Untitled Note" },
          style =
            MaterialTheme.typography.headlineSmall.copy(
              fontWeight = FontWeight.Bold,
              fontFamily = fontFamily,
            ),
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth().testTag("note_readonly_title"),
        )
      } else {
        BasicTextField(
          value = titleState,
          onValueChange = { newTitle ->
            titleState = newTitle
            persistChanges(newTitle, topicState, bodyValue.text, note.stylePreset)
          },
          textStyle =
            MaterialTheme.typography.headlineSmall.copy(
              fontWeight = FontWeight.Bold,
              fontFamily = fontFamily,
              color = MaterialTheme.colorScheme.onSurface,
            ),
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          decorationBox = { inner ->
            if (titleState.isEmpty()) {
              Text(
                text = "Note heading...",
                style =
                  MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = fontFamily,
                  ),
                color = ShellTheme.colors.secondaryText.copy(alpha = 0.55f),
              )
            }
            inner()
          },
          modifier = Modifier.fillMaxWidth().testTag("note_title_input"),
        )
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border.copy(alpha = 0.6f))

      // Body Editor OR Rich Formatted Read-Only / Preview Document
      if (note.isReadOnly || isPreviewMode) {
        RichFormattedNoteBody(
          content = bodyValue.text,
          style =
            TextStyle(
              fontFamily = fontFamily,
              fontSize = bodyFontSize,
              lineHeight = (bodyFontSize.value * 1.48f).sp,
              color = MaterialTheme.colorScheme.onSurface,
            ),
          modifier = Modifier.fillMaxWidth().testTag("note_formatted_reader"),
        )
      } else {
        BasicTextField(
          value = bodyValue,
          onValueChange = { updated ->
            bodyValue = updated
            persistChanges(titleState, topicState, updated.text, note.stylePreset)
          },
          textStyle =
            TextStyle(
              fontFamily = fontFamily,
              fontSize = bodyFontSize,
              lineHeight = (bodyFontSize.value * 1.48f).sp,
              color = MaterialTheme.colorScheme.onSurface,
            ),
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          decorationBox = { inner ->
            if (bodyValue.text.isEmpty()) {
              Text(
                text = "Write your note... Supports **bold**, *italic*, # headings, bullets, checklists, and `code`.",
                style =
                  TextStyle(
                    fontFamily = fontFamily,
                    fontSize = bodyFontSize,
                    lineHeight = (bodyFontSize.value * 1.48f).sp,
                  ),
                color = ShellTheme.colors.secondaryText.copy(alpha = 0.55f),
              )
            }
            inner()
          },
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 240.dp)
              .testTag("note_body_input"),
        )
      }
    }

    // Formatting Toolbar (when Editable and not in Preview)
    if (!note.isReadOnly && !isPreviewMode) {
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Surface(
        color = activeTheme.surfaceSolid,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("note_formatting_bar"),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 10.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          NoteFormatChip(
            label = "Bold",
            icon = Icons.Outlined.FormatBold,
            tag = "note_format_bold",
            onClick = {
              val next = NoteFormattingHelper.wrapSelection(bodyValue, "**", "**", "bold text")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatChip(
            label = "Italic",
            icon = Icons.Outlined.FormatItalic,
            tag = "note_format_italic",
            onClick = {
              val next = NoteFormattingHelper.wrapSelection(bodyValue, "*", "*", "italic text")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatTextChip(
            label = "H1",
            tag = "note_format_h1",
            onClick = {
              val next = NoteFormattingHelper.prefixCurrentLine(bodyValue, "# ")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatTextChip(
            label = "H2",
            tag = "note_format_h2",
            onClick = {
              val next = NoteFormattingHelper.prefixCurrentLine(bodyValue, "## ")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatChip(
            label = "List",
            icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
            tag = "note_format_list",
            onClick = {
              val next = NoteFormattingHelper.prefixCurrentLine(bodyValue, "- ")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatChip(
            label = "Todo",
            icon = Icons.Outlined.CheckBox,
            tag = "note_format_todo",
            onClick = {
              val next = NoteFormattingHelper.prefixCurrentLine(bodyValue, "- [ ] ")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatChip(
            label = "Quote",
            icon = Icons.Outlined.FormatQuote,
            tag = "note_format_quote",
            onClick = {
              val next = NoteFormattingHelper.prefixCurrentLine(bodyValue, "> ")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
          NoteFormatChip(
            label = "Code",
            icon = Icons.Outlined.Code,
            tag = "note_format_code",
            onClick = {
              val next = NoteFormattingHelper.wrapSelection(bodyValue, "`", "`", "code")
              bodyValue = next
              persistChanges(titleState, topicState, next.text, note.stylePreset)
            },
          )
        }
      }
    }
  }

  if (showDeleteDialog) {
    Dialog(
      onDismissRequest = { showDeleteDialog = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Delete Note?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Permanently remove '${titleState.ifBlank { "Untitled Note" }}'?",
            style = MaterialTheme.typography.bodyMedium,
            color = ShellTheme.colors.secondaryText,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(onClick = { showDeleteDialog = false }) {
              Text("Cancel", color = ShellTheme.colors.secondaryText)
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
              onClick = {
                showDeleteDialog = false
                onDeleteNote()
              },
              modifier = Modifier.testTag("confirm_delete_note_button"),
            ) {
              Text("Delete", color = ShellTheme.colors.dangerAccent)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RichFormattedNoteBody(
  content: String,
  style: TextStyle,
  modifier: Modifier = Modifier,
) {
  if (content.isBlank()) {
    Text(
      text = "This note is empty.",
      style = style.copy(fontStyle = FontStyle.Italic),
      color = ShellTheme.colors.secondaryText,
      modifier = modifier,
    )
    return
  }

  val codeBg = ShellTheme.colors.surfaceSubtle
  val primaryColor = MaterialTheme.colorScheme.primary
  val borderColor = ShellTheme.colors.border
  val mutedColor = ShellTheme.colors.secondaryText
  val parsedLines =
    remember(content, codeBg, primaryColor) {
      content.split('\n').map { rawLine ->
        val trimmed = rawLine.trimStart()
        val inline =
          when {
            trimmed.startsWith("## ") -> parseInlineMarkdown(trimmed.removePrefix("## "), codeBg, primaryColor)
            trimmed.startsWith("# ") -> parseInlineMarkdown(trimmed.removePrefix("# "), codeBg, primaryColor)
            trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") ->
              parseInlineMarkdown(trimmed.drop(6), codeBg, primaryColor)
            trimmed.startsWith("- [ ] ") -> parseInlineMarkdown(trimmed.drop(6), codeBg, primaryColor)
            trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
              parseInlineMarkdown(trimmed.drop(2), codeBg, primaryColor)
            trimmed.startsWith("> ") -> parseInlineMarkdown(trimmed.removePrefix("> "), codeBg, primaryColor)
            trimmed == "---" -> AnnotatedString("")
            else -> parseInlineMarkdown(rawLine, codeBg, primaryColor)
          }
        trimmed to inline
      }
    }

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    parsedLines.forEach { (trimmed, inline) ->
      when {
        trimmed.startsWith("## ") -> {
          Text(
            text = inline,
            style = style.copy(fontSize = (style.fontSize.value + 3f).sp, fontWeight = FontWeight.SemiBold),
          )
        }
        trimmed.startsWith("# ") -> {
          Text(
            text = inline,
            style = style.copy(fontSize = (style.fontSize.value + 6f).sp, fontWeight = FontWeight.Bold),
          )
        }
        trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> {
          Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "☑",
              style = style,
              color = primaryColor,
            )
            Text(
              text = inline,
              style = style.copy(textDecoration = TextDecoration.LineThrough),
              color = mutedColor,
            )
          }
        }
        trimmed.startsWith("- [ ] ") -> {
          Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "☐",
              style = style,
              color = primaryColor,
            )
            Text(
              text = inline,
              style = style,
            )
          }
        }
        trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
          Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(text = "•", style = style.copy(fontWeight = FontWeight.Bold), color = primaryColor)
            Text(
              text = inline,
              style = style,
            )
          }
        }
        trimmed.startsWith("> ") -> {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(codeBg, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(
              modifier =
                Modifier.width(3.dp)
                  .height(18.dp)
                  .background(primaryColor, RoundedCornerShape(2.dp)),
            )
            Text(
              text = inline,
              style = style.copy(fontStyle = FontStyle.Italic),
              color = mutedColor,
            )
          }
        }
        trimmed == "---" -> {
          HorizontalDivider(thickness = 1.dp, color = borderColor, modifier = Modifier.padding(vertical = 4.dp))
        }
        else -> {
          Text(
            text = inline,
            style = style,
          )
        }
      }
    }
  }
}

private fun parseInlineMarkdown(
  line: String,
  codeBg: androidx.compose.ui.graphics.Color,
  primaryColor: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
  var i = 0
  while (i < line.length) {
    when {
      line.startsWith("**", i) -> {
        val end = line.indexOf("**", i + 2)
        if (end > i + 2) {
          withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(line.substring(i + 2, end))
          }
          i = end + 2
        } else {
          append("**")
          i += 2
        }
      }
      line[i] == '*' -> {
        val end = line.indexOf('*', i + 1)
        if (end > i + 1) {
          withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
            append(line.substring(i + 1, end))
          }
          i = end + 1
        } else {
          append('*')
          i++
        }
      }
      line[i] == '`' -> {
        val end = line.indexOf('`', i + 1)
        if (end > i + 1) {
          withStyle(
            SpanStyle(
              fontFamily = FontFamily.Monospace,
              background = codeBg,
              color = primaryColor,
            )
          ) {
            append(" ${line.substring(i + 1, end)} ")
          }
          i = end + 1
        } else {
          append('`')
          i++
        }
      }
      else -> {
        append(line[i])
        i++
      }
    }
  }
}

@Composable
private fun NoteFormatChip(
  label: String,
  icon: ImageVector,
  tag: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(8.dp),
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier = Modifier.heightIn(min = 34.dp).testTag(tag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = label,
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun NoteFormatTextChip(
  label: String,
  tag: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(8.dp),
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier = Modifier.heightIn(min = 34.dp).testTag(tag),
  ) {
    Box(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = label,
        style = ShellCodeTextStyles.toolBadge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun EmptyNoteSelectionState(
  onOpenNewNote: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier.padding(28.dp), contentAlignment = Alignment.Center) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Select a note or create a new one",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Button(onClick = onOpenNewNote, shape = CircleShape) {
        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("New Note")
      }
    }
  }
}

@Composable
private fun CreateNoteDialog(
  availableTopics: List<String>,
  onConfirm: (title: String, topic: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var topic by remember { mutableStateOf("General") }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("create_note_dialog"),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "New Note",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Heading") },
          placeholder = { Text("API rollout checklist") },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("create_note_title_input"),
        )
        OutlinedTextField(
          value = topic,
          onValueChange = { topic = it },
          label = { Text("Topic") },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("create_note_topic_input"),
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          availableTopics.forEach { preset ->
            val selected = preset.equals(topic.trim(), ignoreCase = true)
            Surface(
              onClick = { topic = preset },
              shape = CircleShape,
              color =
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else ShellTheme.colors.surfaceSubtle,
              border =
                BorderStroke(
                  1.dp,
                  if (selected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                ),
            ) {
              Text(
                text = preset,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (selected) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              )
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onDismiss) {
            Text("Cancel", color = ShellTheme.colors.secondaryText)
          }
          Spacer(modifier = Modifier.width(8.dp))
          TextButton(
            onClick = {
              onConfirm(
                title.trim().ifEmpty { "Untitled Note" },
                topic.trim().ifEmpty { "General" },
              )
            },
            modifier = Modifier.testTag("create_note_confirm_button"),
          ) {
            Text("Create", color = MaterialTheme.colorScheme.onSurface)
          }
        }
      }
    }
  }
}
