package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.DialogProperties

@Composable
fun AddQuestionDialog(
  onDismiss: () -> Unit,
  onAdd: (questionText: String, answerText: String, completed: Boolean) -> Unit,
) {
  var questionText by remember { mutableStateOf("") }
  var answerText by remember { mutableStateOf(TextFieldValue()) }
  var showAnswerField by remember { mutableStateOf(false) }
  var focusMode by remember { mutableStateOf(false) }
  val questionFocusRequester = remember { FocusRequester() }
  val answerFocusRequester = remember { FocusRequester() }
  val answerScrollState = rememberScrollState()

  LaunchedEffect(Unit) {
    questionFocusRequester.requestFocus()
  }

  LaunchedEffect(showAnswerField, focusMode) {
    if (showAnswerField && !focusMode) {
      answerFocusRequester.requestFocus()
    }
  }

  val hasQuestion = questionText.trim().isNotBlank()
  val hasAnswer = answerText.text.trim().isNotBlank()

  if (focusMode) {
    FocusModeTextDialog(
      value = answerText,
      onValueChange = { answerText = it },
      title = "Answer",
      placeholder = "Write an answer…",
      confirmLabel = "Done",
      dismissLabel = null,
      onConfirm = { focusMode = false },
      onDismiss = { focusMode = false },
      onExitFocusMode = { focusMode = false },
      focusRequester = answerFocusRequester,
      scrollState = answerScrollState,
    )
    return
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(dismissOnClickOutside = false),
    title = { Text("Add question") },
    text = {
      Column {
        OutlinedTextField(
          value = questionText,
          onValueChange = { questionText = it },
          label = { Text("Question") },
          modifier = Modifier
            .fillMaxWidth()
            .focusRequester(questionFocusRequester),
          minLines = 2,
          maxLines = 6,
          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )

        if (hasQuestion && !showAnswerField) {
          TextButton(onClick = { showAnswerField = true }) {
            Text("Add an answer (optional)")
          }
        }

        if (showAnswerField) {
          Spacer(modifier = Modifier.height(Dimens.FormGap))
          Box {
            OutlinedTextField(
              value = answerText,
              onValueChange = { answerText = it },
              label = { Text("Answer (optional)") },
              placeholder = { Text("Write an answer…") },
              modifier = Modifier
                .fillMaxWidth()
                .focusRequester(answerFocusRequester),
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
          if (hasAnswer) {
            Spacer(modifier = Modifier.height(Dimens.TightGap))
            Text(
              text = "The answer will be saved as answered. You can change it later.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onAdd(questionText.trim(), answerText.text.trim(), hasAnswer)
        },
        enabled = hasQuestion,
      ) {
        Text("Add")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}
