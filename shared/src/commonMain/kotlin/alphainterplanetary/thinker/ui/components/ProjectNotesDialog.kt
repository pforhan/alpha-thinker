package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

@Composable
fun ProjectNotesDialog(
  notes: String?,
  hintDismissed: Boolean,
  onDismissHint: () -> Unit,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit,
) {
  val initial = notes.orEmpty()
  var text by remember(notes) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
  var showDiscardConfirm by remember { mutableStateOf(false) }
  var focusMode by remember { mutableStateOf(false) }
  val focusRequester = remember { FocusRequester() }
  val notesScrollState = rememberScrollState()
  val dirty = text.text != initial

  LaunchedEffect(focusMode) {
    focusRequester.requestFocus()
  }

  fun requestDismiss() {
    if (dirty) showDiscardConfirm = true else onDismiss()
  }

  if (showDiscardConfirm) {
    AlertDialog(
      onDismissRequest = { showDiscardConfirm = false },
      title = { Text("Discard changes?") },
      text = { Text("You have unsaved notes changes.") },
      confirmButton = {
        TextButton(onClick = {
          showDiscardConfirm = false
          onDismiss()
        }) {
          Text("Discard")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDiscardConfirm = false }) {
          Text("Keep editing")
        }
      },
    )
  } else if (focusMode) {
    FocusModeTextDialog(
      value = text,
      onValueChange = { text = it },
      title = "Notes",
      placeholder = "Add notes…",
      confirmLabel = "Save",
      onConfirm = { onSave(text.text) },
      onDismiss = ::requestDismiss,
      onExitFocusMode = { focusMode = false },
      focusRequester = focusRequester,
      scrollState = notesScrollState,
    )
  } else {
    AlertDialog(
      onDismissRequest = ::requestDismiss,
      title = { Text("Project notes") },
      text = {
        Column(
          verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        ) {
          if (!hintDismissed) {
            Card(
              colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
              ),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(
                    start = Dimens.CardPadding,
                    top = Dimens.TightGap,
                    bottom = Dimens.TightGap
                  ),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Notes are free-form and not processed by the engine or included in summaries. You can choose to include them in exports.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismissHint) {
                  Icon(
                    Icons.Default.Close,
                    contentDescription = "Dismiss note",
                  )
                }
              }
            }
          }
          Box {
            OutlinedTextField(
              value = text,
              onValueChange = { text = it },
              label = { Text("Notes") },
              modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
              minLines = 6,
              maxLines = 16,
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
        }
      },
      confirmButton = {
        TextButton(onClick = { onSave(text.text) }) {
          Text("Save")
        }
      },
      dismissButton = {
        TextButton(onClick = ::requestDismiss) {
          Text("Cancel")
        }
      },
    )
  }
}
