package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun StandardAnswerDialog(
  question: Question,
  phase: Phase,
  answerValue: TextFieldValue,
  onAnswerValueChange: (TextFieldValue) -> Unit,
  questionText: String,
  onQuestionTextChange: (String) -> Unit,
  isEditingQuestion: Boolean,
  onStartEditingQuestion: () -> Unit,
  onExplain: (() -> Unit)? = null,
  hasAnswer: Boolean,
  focusRequester: FocusRequester,
  bodyScrollState: ScrollState = rememberScrollState(),
  onDismiss: () -> Unit,
  onUnignore: () -> Unit,
  onDelete: () -> Unit,
  onResearch: () -> Unit,
  historyExpanded: Boolean,
  onHistoryExpandedChange: (Boolean) -> Unit,
  currentEditorText: String,
  onUseRevision: (String) -> Unit,
  onSaveDraft: () -> Unit,
  onSaveAnswer: () -> Unit,
  onEnterFocusMode: () -> Unit,
) {
  Dialog(
    // The two save buttons are the only things that write. Tapping outside does
    // nothing at all, and the dismiss request that still gets through (ESC on
    // desktop) is a plain discard rather than a save, so an answer can neither
    // be committed nor wiped by a stray gesture.
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      dismissOnClickOutside = false,
    ),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 560.dp)
        .padding(Dimens.ContentGap)
        .imePadding(),
      shape = MaterialTheme.shapes.extraLarge,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 6.dp,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(Dimens.ScreenPadding),
      ) {
        if (isEditingQuestion) {
          OutlinedTextField(
            value = questionText,
            onValueChange = onQuestionTextChange,
            label = { Text("Question") },
            textStyle = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
          )
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
          ) {
            ScrollableOverflowText(
              text = question.text,
              collapsedMaxLines = 4,
              fillWidth = false,
              style = MaterialTheme.typography.titleMedium,
              modifier = Modifier.weight(1f, fill = false),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              IconButton(onClick = onStartEditingQuestion) {
                Icon(
                  imageVector = Icons.Default.Edit,
                  contentDescription = "Edit question",
                )
              }
              if (onExplain != null) {
                IconButton(onClick = onExplain) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "Explain question",
                  )
                }
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        PhasePill(phase = phase)
        Spacer(modifier = Modifier.height(Dimens.SectionGap))

        Column(
          modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(bodyScrollState),
        ) {
          if (question.isIgnored) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "This question is ignored.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onUnignore) {
                Text("Unignore")
              }
            }
            Spacer(modifier = Modifier.height(Dimens.SectionGap))
          }

          Box {
            OutlinedTextField(
              value = answerValue,
              onValueChange = onAnswerValueChange,
              enabled = !question.isIgnored,
              label = { Text("Answer") },
              modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
              minLines = 3,
              maxLines = 8,
              keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            if (!question.isIgnored) {
              FocusModeToggleButton(
                focusMode = false,
                onToggle = onEnterFocusMode,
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

          Spacer(modifier = Modifier.height(Dimens.ContentGap))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.TightGap),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = onResearch) {
              Text("Research")
            }
          }

          AnswerRevisionHistory(
            question = question,
            expanded = historyExpanded,
            onExpandedChange = onHistoryExpandedChange,
            currentEditorText = currentEditorText,
            onUseRevision = onUseRevision,
          )

          if (hasAnswer) {
            Spacer(modifier = Modifier.height(Dimens.ContentGap))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(Dimens.TightGap))
            TextButton(onClick = onDelete) {
              Text(
                "Delete Answer",
                color = MaterialTheme.colorScheme.error,
              )
            }
          }

          Spacer(modifier = Modifier.height(Dimens.SectionGap))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
              Dimens.TightGap,
              Alignment.End,
            ),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = onDismiss) {
              Text("Cancel")
            }
            TextButton(
              onClick = onSaveDraft,
              enabled = !question.isIgnored,
            ) {
              Text("Save Draft")
            }
            Button(
              onClick = onSaveAnswer,
              enabled = !question.isIgnored,
            ) {
              Text("Save Answer")
            }
          }
        }
      }
    }
  }
}
