package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun FocusModeToggleButton(
  focusMode: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier,
  colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
) {
  IconButton(onClick = onToggle, modifier = modifier, colors = colors) {
    Icon(
      imageVector = if (focusMode) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
      contentDescription = if (focusMode) "Exit focus mode" else "Focus mode",
    )
  }
}

/**
 * Full-screen, minimal-chrome text editor dialog. Uses a borderless text field
 * and a single content padding to avoid stacked margin/border stripes.
 */
@Composable
fun FocusModeTextDialog(
  value: TextFieldValue,
  onValueChange: (TextFieldValue) -> Unit,
  title: String = "",
  placeholder: String = "",
  confirmLabel: String,
  dismissLabel: String? = "Cancel",
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  onExitFocusMode: () -> Unit,
  focusRequester: FocusRequester? = null,
  keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
  scrollState: ScrollState = rememberScrollState(),
) {
  val textFieldState = rememberTextFieldState(value.text, value.selection)
  val currentValue by rememberUpdatedState(value)
  val currentOnValueChange by rememberUpdatedState(onValueChange)

  LaunchedEffect(value.text, value.selection) {
    val current = textFieldState.text.toString()
    if (current != value.text || textFieldState.selection != value.selection) {
      textFieldState.edit {
        replace(0, length, value.text)
        selection = value.selection
      }
    }
  }

  LaunchedEffect(textFieldState) {
    snapshotFlow {
      TextFieldValue(textFieldState.text.toString(), selection = textFieldState.selection)
    }.collect { current ->
      val latest = currentValue
      if (current.text != latest.text || current.selection != latest.selection) {
        currentOnValueChange(current)
      }
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      dismissOnClickOutside = false,
      usePlatformDefaultWidth = false,
    ),
  ) {
    LaunchedEffect(focusRequester) {
      focusRequester?.requestFocus()
    }
    Surface(
      modifier = Modifier.fillMaxSize(),
      color = MaterialTheme.colorScheme.surface,
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(
              start = Dimens.ScreenPadding,
              end = Dimens.TightGap,
              top = Dimens.TightGap,
            ),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(Dimens.TightGap),
        ) {
          if (title.isNotEmpty()) {
            Text(
              text = title,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          Spacer(modifier = Modifier.weight(1f))
          if (dismissLabel != null) {
            TextButton(onClick = onDismiss) {
              Text(dismissLabel)
            }
          }
          TextButton(onClick = onConfirm) {
            Text(confirmLabel)
          }
          FocusModeToggleButton(
            focusMode = true,
            onToggle = onExitFocusMode,
          )
        }
        val textStyle = MaterialTheme.typography.bodyLarge.copy(
          color = MaterialTheme.colorScheme.onSurface,
        )
        BasicTextField(
          state = textFieldState,
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(
              start = Dimens.ScreenPadding,
              end = Dimens.ScreenPadding,
              bottom = Dimens.ScreenPadding,
            )
            .then(
              if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
            ),
          textStyle = textStyle,
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          keyboardOptions = keyboardOptions,
          scrollState = scrollState,
          decorator = { innerTextField ->
            Box {
              if (textFieldState.text.isEmpty() && placeholder.isNotEmpty()) {
                AnimatedContent(
                  targetState = placeholder,
                  transitionSpec = {
                    (slideInVertically(tween(300)) { it } + fadeIn(tween(300))) togetherWith
                      (slideOutVertically(tween(300)) { -it } + fadeOut(tween(200)))
                  },
                  label = "PlaceholderHint",
                ) { hint ->
                  Text(
                    text = hint,
                    style = textStyle.copy(
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                  )
                }
              }
              innerTextField()
            }
          },
        )
      }
    }
  }
}
