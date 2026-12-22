package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ProjectUpdateMode
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.repository.TITLE_LIMIT
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private const val SynopsisHintCycleMillis = 3_000L

private val SynopsisHints = listOf(
  "Describe your project…",
  "A birthday party for 50 guests this summer…",
  "A mobile puzzle game for iOS and Android…",
  "A small online store selling handmade candles…",
  "A kitchen remodel on a tight budget…",
  "A community fundraiser for a local school…",
  "A weekend road trip for a group of friends…",
  "A personal finance app for monthly budgeting…",
)

@Composable
private fun cyclingSynopsisHint(enabled: Boolean): String {
  val hints = remember { SynopsisHints.shuffled() }
  var index by remember { mutableIntStateOf(0) }
  LaunchedEffect(enabled, hints) {
    if (!enabled) return@LaunchedEffect
    while (true) {
      delay(SynopsisHintCycleMillis)
      index = (index + 1) % hints.size
    }
  }
  return if (enabled) hints[index % hints.size] else SynopsisHints.first()
}

enum class ProjectDialogMode {
  Create,
  Edit,
}

@Composable
fun EditProjectDialog(
  project: Project,
  onDismiss: () -> Unit,
  onSave: (String, String, ProjectUpdateMode, Boolean) -> Unit,
  onRegenerateTitle: (() -> Unit)? = null,
) {
  var title by remember { mutableStateOf(project.title) }
  var synopsis by remember {
    mutableStateOf(TextFieldValue(project.synopsis, TextRange(project.synopsis.length)))
  }
  var updateMode by remember { mutableStateOf(ProjectUpdateMode.KEEP) }
  var renameTitleInContent by remember { mutableStateOf(true) }
  val synopsisChanged = synopsis.text.trim() != project.synopsis.trim()
  val titleChanged = title.trim() != project.title.trim()
  val canRenameTitleInContent = titleChanged && project.title.isNotBlank() && title.trim().isNotBlank()

  ProjectDialog(
    mode = ProjectDialogMode.Edit,
    title = title,
    onTitleChange = { title = it.take(TITLE_LIMIT) },
    synopsis = synopsis,
    onSynopsisChange = { synopsis = it },
    updateMode = updateMode,
    onUpdateModeChange = { updateMode = it },
    showUpdateOptions = synopsisChanged,
    showTitleField = true,
    onToggleTitleField = {},
    confirmLabel = "Save",
    onDismiss = onDismiss,
    onConfirm = {
      onSave(
        title.trim(),
        synopsis.text.trim(),
        if (synopsisChanged) updateMode else ProjectUpdateMode.KEEP,
        canRenameTitleInContent && renameTitleInContent,
      )
    },
    onRegenerateTitle = onRegenerateTitle,
    showRenameTitleOption = canRenameTitleInContent,
    renameTitleInContent = renameTitleInContent,
    onRenameTitleInContentChange = { renameTitleInContent = it },
  )
}

@Composable
fun CreateProjectDialog(
  onDismiss: () -> Unit,
  onCreate: (title: String, synopsis: String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var synopsis by remember { mutableStateOf(TextFieldValue()) }
  var showTitleField by remember { mutableStateOf(false) }

  ProjectDialog(
    mode = ProjectDialogMode.Create,
    title = title,
    onTitleChange = { title = it.take(TITLE_LIMIT) },
    synopsis = synopsis,
    onSynopsisChange = { synopsis = it },
    updateMode = ProjectUpdateMode.KEEP,
    onUpdateModeChange = {},
    showUpdateOptions = false,
    showTitleField = showTitleField,
    onToggleTitleField = { showTitleField = !showTitleField },
    confirmLabel = "Create",
    onDismiss = onDismiss,
    onConfirm = { onCreate(title.trim(), synopsis.text.trim()) },
  )
}

@Composable
private fun ProjectDialog(
  mode: ProjectDialogMode,
  title: String,
  onTitleChange: (String) -> Unit,
  synopsis: TextFieldValue,
  onSynopsisChange: (TextFieldValue) -> Unit,
  updateMode: ProjectUpdateMode,
  onUpdateModeChange: (ProjectUpdateMode) -> Unit,
  showUpdateOptions: Boolean,
  showTitleField: Boolean,
  onToggleTitleField: () -> Unit,
  confirmLabel: String,
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
  onRegenerateTitle: (() -> Unit)? = null,
  showRenameTitleOption: Boolean = false,
  renameTitleInContent: Boolean = true,
  onRenameTitleInContentChange: (Boolean) -> Unit = {},
) {
  val isEdit = mode == ProjectDialogMode.Edit
  val synopsisFocusRequester = remember { FocusRequester() }
  val synopsisScrollState = rememberScrollState()
  var focusMode by remember { mutableStateOf(false) }
  var synopsisHadText by remember { mutableStateOf(synopsis.text.isNotEmpty()) }
  LaunchedEffect(synopsis.text) {
    if (synopsis.text.isNotEmpty()) synopsisHadText = true
  }
  val synopsisPlaceholder = cyclingSynopsisHint(enabled = !isEdit && !synopsisHadText)
  LaunchedEffect(Unit, focusMode) {
    synopsisFocusRequester.requestFocus()
  }

  if (focusMode) {
    FocusModeTextDialog(
      value = synopsis,
      onValueChange = onSynopsisChange,
      title = "Synopsis",
      placeholder = synopsisPlaceholder,
      confirmLabel = confirmLabel,
      onConfirm = onConfirm,
      onDismiss = onDismiss,
      onExitFocusMode = { focusMode = false },
      focusRequester = synopsisFocusRequester,
      scrollState = synopsisScrollState,
    )
    return
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(dismissOnClickOutside = false),
    title = { Text(if (isEdit) "Edit Project" else "New Project") },
    text = {
      Column {
        if (!isEdit && !showTitleField) {
          TextButton(onClick = onToggleTitleField) {
            Text("Add title (optional)")
          }
        } else {
          OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            label = { Text("Title") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            trailingIcon = if (isEdit && onRegenerateTitle != null) {
              {
                TooltipBox(
                  positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    positioning = TooltipAnchorPosition.Above,
                  ),
                  tooltip = { PlainTooltip { Text("Regenerate title") } },
                  state = rememberTooltipState(),
                ) {
                  IconButton(onClick = onRegenerateTitle) {
                    Icon(
                      imageVector = Icons.Default.Refresh,
                      contentDescription = "Regenerate title",
                    )
                  }
                }
              }
            } else {
              null
            },
          )
          if (showRenameTitleOption) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(
                checked = renameTitleInContent,
                onCheckedChange = onRenameTitleInContentChange,
              )
              Text("Also replace the old title in questions and answers")
            }
          }
          Spacer(modifier = Modifier.height(Dimens.FormGap))
        }

        Box {
          OutlinedTextField(
            value = synopsis,
            onValueChange = onSynopsisChange,
            label = { Text("Synopsis") },
            placeholder = {
              AnimatedContent(
                targetState = synopsisPlaceholder,
                transitionSpec = {
                  (slideInVertically(tween(300)) { it } + fadeIn(tween(300))) togetherWith
                    (slideOutVertically(tween(300)) { -it } + fadeOut(tween(200)))
                },
                label = "SynopsisHint",
              ) { hint ->
                Text(hint)
              }
            },
            modifier = Modifier
              .fillMaxWidth()
              .focusRequester(synopsisFocusRequester),
            minLines = 3,
            maxLines = 8,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
          )
          FocusModeToggleButton(
            focusMode = false,
            onToggle = { focusMode = true },
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(
                top = Dimens.FieldOverlayInsetTop,
                end = Dimens.FieldOverlayInsetEnd,
              ),
            colors = IconButtonDefaults.iconButtonColors(
              containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f),
            ),
          )
        }

        if (showUpdateOptions) {
          Spacer(modifier = Modifier.height(Dimens.FormGap))
          Text("Synopsis changed. How should existing work be handled?")
          RadioButtonList(
            selectedMode = updateMode,
            onModeSelected = onUpdateModeChange,
          )
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onConfirm) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}

@Composable
private fun RadioButtonList(
  selectedMode: ProjectUpdateMode,
  onModeSelected: (ProjectUpdateMode) -> Unit,
) {
  Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
      RadioButton(
        selected = selectedMode == ProjectUpdateMode.KEEP,
        onClick = { onModeSelected(ProjectUpdateMode.KEEP) },
      )
      Text("Keep existing questions and answers")
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      RadioButton(
        selected = selectedMode == ProjectUpdateMode.CLEAR,
        onClick = { onModeSelected(ProjectUpdateMode.CLEAR) },
      )
      Text("Keep questions but clear answers")
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      RadioButton(
        selected = selectedMode == ProjectUpdateMode.CLEAR_QUESTIONS,
        onClick = { onModeSelected(ProjectUpdateMode.CLEAR_QUESTIONS) },
      )
      Text("Remove all questions and answers")
    }
  }
}
