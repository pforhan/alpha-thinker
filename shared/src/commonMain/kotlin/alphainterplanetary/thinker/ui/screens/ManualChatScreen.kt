package alphainterplanetary.thinker.ui.screens

import alphainterplanetary.thinker.ui.chrome.AppChromeState
import alphainterplanetary.thinker.ui.chrome.AppScaffold
import alphainterplanetary.thinker.ui.components.ContextCompactionDialog
import alphainterplanetary.thinker.ui.navigation.PlatformBackHandler
import alphainterplanetary.thinker.ui.platform.toClipEntry
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.tools.ChatMessage
import alphainterplanetary.thinker.ui.tools.ChatRole
import alphainterplanetary.thinker.ui.tools.ChatScope
import alphainterplanetary.thinker.util.normalizeWhitespace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A no-frills manual chat with the selected LLM. History lives in memory for the
 * app process lifetime and interactions are recorded in the Activity Log; nothing
 * is persisted to disk outside the log.
 *
 * A scope picker switches between a general chat and project-specific chats. When
 * a project is selected, its (possibly compacted/summarized) context is included
 * so the model can answer questions about that project.
 */
@Composable
fun ManualChatScreen(
  chrome: AppChromeState,
  initialProjectId: String? = null,
) {
  val status by chrome.engineStatus.collectAsState()
  var projects by remember { mutableStateOf<List<alphainterplanetary.thinker.model.Project>>(emptyList()) }
  LaunchedEffect(Unit) { projects = runCatching { chrome.projects.getAllProjects() }.getOrDefault(emptyList()) }
  var selectedScope by remember(initialProjectId) {
    mutableStateOf<ChatScope>(
      initialProjectId?.let { ChatScope.Project(it) } ?: ChatScope.General,
    )
  }
  val session by chrome.chat.stateOf(selectedScope).collectAsState()
  val llmSupported = status.kind.usesLlm
  var showExitDialog by remember { mutableStateOf(false) }
  var input by remember(selectedScope) { mutableStateOf(session.draft) }
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  var projectUpdatedAt by remember { mutableStateOf<kotlin.time.Instant?>(null) }
  LaunchedEffect(selectedScope, session.messages.size) {
    val projectId = (selectedScope as? ChatScope.Project)?.projectId
    projectUpdatedAt = if (projectId == null) {
      null
    } else {
      runCatching { chrome.projects.getProject(projectId)?.updatedAt }.getOrNull()
    }
  }
  val lastMessageAt = session.messages.lastOrNull()?.createdAt
  val updatedAt = projectUpdatedAt
  val projectChanged = updatedAt != null && lastMessageAt != null && updatedAt > lastMessageAt

  // Pick up a draft pushed by "Explain this question" (set before navigation).
  LaunchedEffect(session.draft, selectedScope) {
    if (session.draft.isNotBlank() && input.isBlank()) {
      input = session.draft
      chrome.chat.consumeDraft(selectedScope)
    }
  }

  LaunchedEffect(selectedScope) {
    chrome.chat.prepareContext(selectedScope)
  }

  val hasNewInteractions = session.messages.isNotEmpty()
  val requestExit: () -> Unit = {
    if (hasNewInteractions) showExitDialog = true else chrome.goBack()
  }

  PlatformBackHandler(enabled = chrome.canGoBack) {
    requestExit()
  }

  AppScaffold(
    title = { Text("Project chat") },
    chrome = chrome,
    onBack = requestExit,
    actions = {
      IconButton(
        onClick = { chrome.chat.clear(selectedScope) },
        enabled = session.messages.isNotEmpty() || session.sending || session.preparingContext,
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
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = Dimens.ScreenPadding)
          .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        ScopeContextCard(
          selectedScope = selectedScope,
          projects = projects.map { it.id to it.title.ifBlank { "Untitled project" }.normalizeWhitespace() },
          onScopeSelected = { selectedScope = it },
          contextTokens = chrome.chat.contextTokens(selectedScope),
          estimatedTokens = chrome.chat.estimatedContextTokens(selectedScope),
          preparingContext = session.preparingContext,
          modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        ModelInfoHeader(
          modelName = status.model.ifBlank { status.label },
          engineLabel = status.label,
          estimatedTokens = chrome.chat.estimatedContextTokens(selectedScope),
          contextWindowTokens = chrome.chat.contextWindowTokens(),
          modifier = Modifier.weight(1f).fillMaxHeight(),
        )
      }

      if (projectChanged) {
        TextButton(
          onClick = { chrome.chat.clear(selectedScope) },
          modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
        ) {
          Text("Project changed · Clear to reset")
        }
      }

      Spacer(modifier = Modifier.height(Dimens.ContentGap))

      MessageList(
        messages = session.messages,
        selectedScope = selectedScope,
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
          chrome.chat.send(selectedScope, prompt)
        },
        enabled = llmSupported && !session.sending && !session.preparingContext,
        sending = session.sending || session.preparingContext,
        llmSupported = llmSupported,
        preparingContext = session.preparingContext,
        modifier = Modifier
          .fillMaxWidth()
          .padding(Dimens.ScreenPadding),
      )
    }
  }

  val contextPrompt = session.contextPrompt
  if (contextPrompt != null) {
    ContextCompactionDialog(
      check = contextPrompt,
      onChoose = { chrome.chat.resolveContextPrompt(selectedScope, it) },
      onDismiss = { chrome.chat.dismissContextPrompt(selectedScope) },
    )
  }

  if (showExitDialog) {
    AlertDialog(
      onDismissRequest = { showExitDialog = false },
      title = { Text("Copy chat before leaving?") },
      text = { Text("This chat stays in memory until the app restarts, but you can copy it now.") },
      confirmButton = {
        TextButton(
          onClick = {
            val text = formatChat(session.messages)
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
private fun ScopeContextCard(
  selectedScope: ChatScope,
  projects: List<Pair<String, String>>,
  onScopeSelected: (ChatScope) -> Unit,
  contextTokens: Int,
  estimatedTokens: Int,
  preparingContext: Boolean,
  modifier: Modifier = Modifier,
) {
  var expanded by remember { mutableStateOf(false) }
  val label = when (selectedScope) {
    ChatScope.General -> "General"
    is ChatScope.Project -> {
      val name = projects.firstOrNull { it.first == selectedScope.projectId }?.second ?: "Project"
      if (name.length > 30) name.take(30) + "..." else name
    }
  }
  Box(modifier = modifier) {
    Card(
      modifier = Modifier
        .fillMaxWidth()
        .fillMaxHeight()
        .clickable { expanded = true },
    ) {
      Column(
        modifier = Modifier.padding(Dimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = "Context: $label",
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        val tokenText = when {
          preparingContext && contextTokens == 0 && selectedScope is ChatScope.Project ->
            "Approx. chat tokens: $estimatedTokens (preparing project...)"
          selectedScope is ChatScope.Project && contextTokens > 0 ->
            "Approx. chat tokens: $estimatedTokens ($contextTokens from project)"
          else -> "Approx. chat tokens: $estimatedTokens"
        }
        Text(
          text = tokenText,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text("General") },
        onClick = {
          onScopeSelected(ChatScope.General)
          expanded = false
        },
      )
      projects.forEach { (id, title) ->
        DropdownMenuItem(
          text = { Text(title, maxLines = 1) },
          onClick = {
            onScopeSelected(ChatScope.Project(id))
            expanded = false
          },
        )
      }
    }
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
  Card(modifier = modifier.fillMaxWidth().fillMaxHeight()) {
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
  selectedScope: ChatScope,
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
        text = when (selectedScope) {
          ChatScope.General -> "Send a prompt to test the selected LLM."
          is ChatScope.Project -> "Ask a question about this project."
        },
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
        val elapsedMs = rememberPendingElapsedMs(message.createdAt)
        if (message.text.isNotBlank()) {
          Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        ) {
          CircularProgressIndicator(
            modifier = Modifier.size(Dimens.ProgressIndicatorSize),
            strokeWidth = Dimens.ProgressStroke,
          )
          val timingText = when {
            message.text.isBlank() -> "Waiting for reply… ${formatResponseTime(elapsedMs)}"
            message.firstChunkMs != null ->
              "First reply in ${formatResponseTime(message.firstChunkMs)} · replying… ${formatResponseTime(elapsedMs)}"
            else -> "Replying… ${formatResponseTime(elapsedMs)}"
          }
          Text(
            text = timingText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        Text(
          text = message.text,
          style = MaterialTheme.typography.bodyMedium,
        )
        if (!isUser && message.durationMs != null) {
          val timing = formatTimingLabel(message.firstChunkMs, message.durationMs)
          Text(
            text = timing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun rememberPendingElapsedMs(createdAt: kotlin.time.Instant): Long {
  var elapsedMs by remember(createdAt) {
    mutableStateOf((kotlin.time.Clock.System.now() - createdAt).inWholeMilliseconds.coerceAtLeast(0))
  }
  LaunchedEffect(createdAt) {
    while (true) {
      elapsedMs = (kotlin.time.Clock.System.now() - createdAt).inWholeMilliseconds.coerceAtLeast(0)
      kotlinx.coroutines.delay(100)
    }
  }
  return elapsedMs
}

@Composable
private fun ChatInput(
  value: String,
  onValueChange: (String) -> Unit,
  onSend: () -> Unit,
  enabled: Boolean,
  sending: Boolean,
  llmSupported: Boolean,
  preparingContext: Boolean,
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
    if (preparingContext) {
      Text(
        text = "Preparing project context...",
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


private fun formatTimingLabel(firstChunkMs: Long?, durationMs: Long): String {
  val total = formatResponseTime(durationMs)
  val first = firstChunkMs ?: return "Done in $total"
  val meaningfullyEarlier = first + 500 < durationMs && first < (durationMs * 0.9).toLong()
  return if (meaningfullyEarlier) {
    "First reply in ${formatResponseTime(first)} · done in $total"
  } else {
    "Done in $total"
  }
}

private fun formatResponseTime(durationMs: Long): String {
  val seconds = durationMs / 1000.0
  return if (seconds < 10) {
    val tenths = (seconds * 10).toInt() / 10.0
    "${tenths}s"
  } else {
    "${seconds.toInt()}s"
  }
}
