package alphainterplanetary.thinker.ui.screens

import alphainterplanetary.thinker.ui.chrome.AppChromeState
import alphainterplanetary.thinker.ui.chrome.AppScaffold
import alphainterplanetary.thinker.ui.navigation.PlatformBackHandler
import alphainterplanetary.thinker.ui.platform.toClipEntry
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.tools.ChatMessage
import alphainterplanetary.thinker.ui.tools.ChatRole
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.KeyboardCapitalization
import kotlinx.coroutines.launch

/**
 * A no-frills manual chat with the selected LLM. History lives in memory for the
 * app process lifetime and interactions are recorded in the Activity Log; nothing
 * is persisted to disk outside the log.
 */
@Composable
fun ManualChatScreen(
  chrome: AppChromeState,
) {
  val status by chrome.engineStatus.collectAsState()
  val messages by chrome.chat.messages.collectAsState()
  val sending by chrome.chat.sending.collectAsState()
  val llmSupported = status.kind.usesLlm
  val initialCount = remember { messages.size }
  var showExitDialog by remember { mutableStateOf(false) }
  var input by remember { mutableStateOf("") }
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()

  val hasNewInteractions = messages.size > initialCount
  val requestExit: () -> Unit = {
    if (hasNewInteractions) showExitDialog = true else chrome.goBack()
  }

  PlatformBackHandler(enabled = chrome.canGoBack) {
    requestExit()
  }

  AppScaffold(
    title = { Text("Manual chat") },
    chrome = chrome,
    onBack = requestExit,
    actions = {
      IconButton(
        onClick = { chrome.chat.clear() },
        enabled = messages.isNotEmpty() || sending,
      ) {
        Icon(Icons.Default.DeleteOutline, contentDescription = "Clear chat")
      }
    },
  ) { paddingValues ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(paddingValues)
        .imePadding(),
    ) {
      ModelInfoHeader(
        modelName = status.model.ifBlank { status.label },
        engineLabel = status.label,
        estimatedTokens = chrome.chat.estimatedContextTokens(),
        contextWindowTokens = chrome.chat.contextWindowTokens(),
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
      )

      MessageList(
        messages = messages,
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(horizontal = Dimens.ScreenPadding),
      )

      ChatInput(
        value = input,
        onValueChange = { input = it },
        onSend = {
          val prompt = input
          input = ""
          chrome.chat.send(prompt)
        },
        enabled = llmSupported && !sending,
        sending = sending,
        llmSupported = llmSupported,
        modifier = Modifier
          .fillMaxWidth()
          .padding(Dimens.ScreenPadding),
      )
    }
  }

  if (showExitDialog) {
    AlertDialog(
      onDismissRequest = { showExitDialog = false },
      title = { Text("Copy chat before leaving?") },
      text = { Text("This chat stays in memory until the app restarts, but you can copy it now.") },
      confirmButton = {
        TextButton(
          onClick = {
            val text = formatChat(messages)
            scope.launch {
              clipboard.setClipEntry(text.toClipEntry())
              showExitDialog = false
              chrome.goBack()
            }
          },
        ) {
          Text("Copy and close")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
          TextButton(
            onClick = {
              showExitDialog = false
              chrome.goBack()
            },
          ) {
            Text("Close")
          }
          TextButton(onClick = { showExitDialog = false }) {
            Text("Cancel")
          }
        }
      },
    )
  }
}

@Composable
private fun ModelInfoHeader(
  modelName: String,
  engineLabel: String,
  estimatedTokens: Int,
  contextWindowTokens: Int?,
  modifier: Modifier = Modifier,
) {
  Card(modifier = modifier.fillMaxWidth()) {
    SelectionContainer {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(Dimens.CardPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
        ) {
          Text(
            text = "Model: $modelName",
            style = MaterialTheme.typography.titleSmall,
          )
          if (modelName != engineLabel) {
            Text(
              text = "Engine: $engineLabel",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Text(
            text = "Approx. context used: $estimatedTokens tokens",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        ContextUsageIndicator(
          estimatedTokens = estimatedTokens,
          contextWindowTokens = contextWindowTokens,
        )
      }
    }
  }
}

@Composable
private fun ContextUsageIndicator(
  estimatedTokens: Int,
  contextWindowTokens: Int?,
) {
  val progress = if (contextWindowTokens != null && contextWindowTokens > 0) {
    (estimatedTokens.toFloat() / contextWindowTokens).coerceIn(0f, 1f)
  } else {
    null
  }
  if (progress != null) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Box(contentAlignment = Alignment.Center) {
      CircularProgressIndicator(
        progress = { progress },
        modifier = Modifier.size(Dimens.ContextProgressSize),
        strokeWidth = Dimens.ContextProgressStroke,
        trackColor = trackColor,
      )
      Text(
        text = "${(progress * 100).toInt()}%",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun MessageList(
  messages: List<ChatMessage>,
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  if (messages.isEmpty()) {
    Column(
      modifier = modifier,
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = "Send a prompt to test the selected LLM.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  } else {
    SelectionContainer(modifier = modifier) {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        item { Spacer(modifier = Modifier.height(Dimens.ContentGap)) }
        itemsIndexed(messages) { _, message ->
          MessageCard(message = message)
        }
        item { Spacer(modifier = Modifier.height(Dimens.ContentGap)) }
      }
    }
  }
}

@Composable
private fun MessageCard(message: ChatMessage) {
  val isUser = message.role == ChatRole.User
  val containerColor = when {
    message.isError -> MaterialTheme.colorScheme.errorContainer
    isUser -> MaterialTheme.colorScheme.primaryContainer
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
  }
  val contentColor = when {
    message.isError -> MaterialTheme.colorScheme.onErrorContainer
    isUser -> MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onSurface
  }
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = androidx.compose.material3.CardDefaults.cardColors(
      containerColor = containerColor,
      contentColor = contentColor,
    ),
  ) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
    ) {
      Text(
        text = if (isUser) "You" else "Assistant",
        style = MaterialTheme.typography.labelMedium,
      )
      if (message.isPending) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(Dimens.ProgressIndicatorSize),
            strokeWidth = Dimens.ProgressStroke,
          )
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      } else {
        Text(
          text = message.text,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }
  }
}

@Composable
private fun ChatInput(
  value: String,
  onValueChange: (String) -> Unit,
  onSend: () -> Unit,
  enabled: Boolean,
  sending: Boolean,
  llmSupported: Boolean,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
    if (!llmSupported) {
      Text(
        text = "The selected engine does not support chat. Switch to an LLM engine to continue.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val wideLayout = maxWidth >= Dimens.WideLayoutBreakpoint
      val sendButton: @Composable () -> Unit = {
        Button(
          onClick = onSend,
          enabled = enabled && value.trim().isNotEmpty(),
        ) {
          if (sending) {
            CircularProgressIndicator(
              modifier = Modifier.size(Dimens.ProgressIndicatorSize),
              strokeWidth = Dimens.ProgressStroke,
              color = MaterialTheme.colorScheme.onPrimary,
            )
          } else {
            Text("Send")
          }
        }
      }

      if (wideLayout) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
          verticalAlignment = Alignment.Bottom,
        ) {
          OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            label = { Text("Prompt") },
            enabled = llmSupported && !sending,
            minLines = 2,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
          )
          sendButton()
        }
      } else {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        ) {
          OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Prompt") },
            enabled = llmSupported && !sending,
            minLines = 2,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            sendButton()
          }
        }
      }
    }
  }
}

private fun formatChat(messages: List<ChatMessage>): String =
  messages.joinToString("\n\n") { message ->
    val label = when {
      message.isPending -> "Assistant (waiting)"
      message.isError -> "Assistant (error)"
      message.role == ChatRole.User -> "You"
      else -> "Assistant"
    }
    "$label:\n${message.text}"
  }
