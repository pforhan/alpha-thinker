package alphainterplanetary.thinker.ui.tools

import alphainterplanetary.thinker.activitylog.GenerationMetric
import alphainterplanetary.thinker.activitylog.GenerationMetricOutcome
import alphainterplanetary.thinker.activitylog.GenerationMetrics
import alphainterplanetary.thinker.engine.core.ChatMessage as LlmChatMessage
import alphainterplanetary.thinker.engine.core.PlanningEngineSelector
import alphainterplanetary.thinker.repository.ContextCheck
import alphainterplanetary.thinker.repository.ContextCompaction
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.repository.ProjectRepository
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.util.now
import alphainterplanetary.thinker.util.randomUUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ChatRole {
  User,
  Assistant,
}

data class ChatMessage(
  val role: ChatRole,
  val text: String,
  val isError: Boolean = false,
  val isPending: Boolean = false,
  val durationMs: Long? = null,
  val firstChunkMs: Long? = null,
  val createdAt: kotlin.time.Instant = kotlin.time.Clock.System.now(),
)

sealed interface ChatScope {
  data object General : ChatScope
  data class Project(val projectId: String) : ChatScope
}

data class ChatSessionState(
  val scope: ChatScope = ChatScope.General,
  val messages: List<ChatMessage> = emptyList(),
  val sending: Boolean = false,
  val preparingContext: Boolean = false,
  val contextPrompt: ContextCheck? = null,
  val pendingPrompt: String? = null,
  val draft: String = "",
  val contextBlock: String? = null,
  val contextCompaction: ContextCompaction? = null,
)

/**
 * In-memory manual LLM chat state. Kept for the app process lifetime so the user
 * can leave and return to conversations, but never persisted to disk outside the
 * Activity Log rows written by the engine.
 *
 * Sessions are keyed by [ChatScope]: one general chat plus one per project, so
 * project chats can keep their own context and history in RAM at the same time.
 */
class ManualChatStore(
  private val engineSelector: PlanningEngineSelector,
  private val projectRepository: ProjectRepository,
  private val scope: CoroutineScope,
  private val generationMetrics: GenerationMetrics? = null,
  private val engineRepository: EngineRepository? = null,
) {
  private val sessions = mutableMapOf<ChatScope, MutableStateFlow<ChatSessionState>>()
  private val sendJobs = mutableMapOf<ChatScope, Job>()
  private val activityIds = mutableMapOf<ChatScope, String>()
  private val _explainReturn = MutableStateFlow<Pair<String, String>?>(null)
  val explainReturn: StateFlow<Pair<String, String>?> = _explainReturn.asStateFlow()
  private val _copyHintDismissed = MutableStateFlow(false)
  val copyHintDismissed: StateFlow<Boolean> = _copyHintDismissed.asStateFlow()

  fun dismissCopyHint() {
    _copyHintDismissed.value = true
  }

  fun setExplainReturn(projectId: String, questionId: String) {
    _explainReturn.value = projectId to questionId
  }

  fun consumeExplainReturn(projectId: String): String? {
    val current = _explainReturn.value ?: return null
    if (current.first != projectId) return null
    _explainReturn.value = null
    return current.second
  }

  fun stateOf(chatScope: ChatScope): StateFlow<ChatSessionState> = mutableStateOf(chatScope).asStateFlow()

  private fun mutableStateOf(chatScope: ChatScope): MutableStateFlow<ChatSessionState> =
    sessions.getOrPut(chatScope) { MutableStateFlow(ChatSessionState(scope = chatScope)) }

  private fun activityId(chatScope: ChatScope): String =
    activityIds.getOrPut(chatScope) { randomUUID() }

  /** Approximate tokens used by the conversation and project context (rough chars/4 estimate). */
  fun estimatedContextTokens(chatScope: ChatScope): Int {
    val state = stateOf(chatScope).value
    val messageChars = state.messages.sumOf { it.text.length }
    val contextChars = state.contextBlock?.length ?: 0
    return ((messageChars + contextChars) + 3) / 4
  }

  /** Approximate tokens used by the prepared project context (rough chars/4 estimate). */
  fun contextTokens(chatScope: ChatScope): Int {
    val chars = stateOf(chatScope).value.contextBlock?.length ?: 0
    return if (chars == 0) 0 else (chars + 3) / 4
  }

  /** The selected engine's context window, if it reports one. */
  fun contextWindowTokens(): Int? = engineSelector.selectedEngine().contextWindowTokens

  fun setDraft(chatScope: ChatScope, text: String) {
    mutableStateOf(chatScope).update { it.copy(draft = text) }
  }

  fun consumeDraft(chatScope: ChatScope) {
    mutableStateOf(chatScope).update { it.copy(draft = "") }
  }

  /**
   * Prepares project context for [chatScope] so token counts and the synthetic
   * context row are available before the first message is sent.
   */
  fun prepareContext(chatScope: ChatScope) {
    val projectScope = chatScope as? ChatScope.Project ?: return
    val state = mutableStateOf(chatScope)
    val s = state.value
    if (s.contextBlock != null || s.preparingContext || s.sending || s.contextPrompt != null) return
    sendJobs[chatScope] = scope.launch {
      state.update { it.copy(preparingContext = true) }
      try {
        val check = projectRepository.checkContext(projectScope.projectId)
        if (check != null && check.nearLimit && s.contextCompaction == null) {
          state.update { it.copy(preparingContext = false, contextPrompt = check) }
          return@launch
        }
        val compaction = s.contextCompaction ?: ContextCompaction.DropEarlierAnswers
        val context = projectRepository.buildProjectChatContext(
          projectId = projectScope.projectId,
          compaction = compaction,
          activityId = activityId(chatScope),
        )
        state.update {
          it.copy(contextBlock = context, contextCompaction = compaction, preparingContext = false)
        }
      } catch (_: Exception) {
        state.update { it.copy(preparingContext = false) }
      }
    }
  }

  fun send(chatScope: ChatScope, prompt: String) {
    val text = prompt.trim()
    if (text.isEmpty()) return
    val state = mutableStateOf(chatScope)
    if (state.value.sending || state.value.preparingContext) return
    val projectScope = chatScope as? ChatScope.Project
    if (projectScope == null) {
      launchSend(chatScope, text, contextBlock = null)
      return
    }
    // Project chat: ensure context is ready (may require compaction choice).
    val existingContext = state.value.contextBlock
    val existingCompaction = state.value.contextCompaction
    if (existingContext != null) {
      launchSend(chatScope, text, contextBlock = existingContext)
      return
    }
    sendJobs[chatScope] = scope.launch {
      state.update { it.copy(preparingContext = true, pendingPrompt = text) }
      try {
        val check = projectRepository.checkContext(projectScope.projectId)
        if (check != null && check.nearLimit && existingCompaction == null) {
          state.update {
            it.copy(
              preparingContext = false,
              contextPrompt = check,
              pendingPrompt = text,
            )
          }
          return@launch
        }
        val compaction = existingCompaction ?: ContextCompaction.DropEarlierAnswers
        val context = projectRepository.buildProjectChatContext(
          projectId = projectScope.projectId,
          compaction = compaction,
          activityId = activityId(chatScope),
        )
        state.update {
          it.copy(
            contextBlock = context,
            contextCompaction = compaction,
            preparingContext = false,
            pendingPrompt = null,
          )
        }
        launchSend(chatScope, text, contextBlock = context)
      } catch (e: Exception) {
        state.update {
          it.copy(
            preparingContext = false,
            pendingPrompt = null,
            messages = it.messages + ChatMessage(
              role = ChatRole.Assistant,
              text = e.message ?: "Couldn't prepare project context.",
              isError = true,
            ),
          )
        }
      }
    }
  }

  fun resolveContextPrompt(chatScope: ChatScope, compaction: ContextCompaction) {
    val state = mutableStateOf(chatScope)
    val pending = state.value.pendingPrompt
    val projectScope = chatScope as? ChatScope.Project ?: return
    state.update { it.copy(contextPrompt = null, contextCompaction = compaction) }
    sendJobs[chatScope] = scope.launch {
      state.update { it.copy(preparingContext = true) }
      try {
        val context = projectRepository.buildProjectChatContext(
          projectId = projectScope.projectId,
          compaction = compaction,
          activityId = activityId(chatScope),
        )
        state.update {
          it.copy(
            contextBlock = context,
            contextCompaction = compaction,
            preparingContext = false,
            pendingPrompt = null,
          )
        }
        if (pending != null) {
          launchSend(chatScope, pending, contextBlock = context)
        }
      } catch (e: Exception) {
        state.update {
          it.copy(
            preparingContext = false,
            pendingPrompt = null,
            messages = it.messages + ChatMessage(
              role = ChatRole.Assistant,
              text = e.message ?: "Couldn't prepare project context.",
              isError = true,
            ),
          )
        }
      }
    }
  }

  fun dismissContextPrompt(chatScope: ChatScope) {
    mutableStateOf(chatScope).update {
      it.copy(contextPrompt = null, pendingPrompt = null, preparingContext = false)
    }
  }

  private fun launchSend(chatScope: ChatScope, text: String, contextBlock: String?) {
    val state = mutableStateOf(chatScope)
    val history = state.value.messages
      .filterNot { it.isPending || it.isError }
      .map { message ->
        LlmChatMessage(
          role = when (message.role) {
            ChatRole.User -> LlmChatMessage.Role.User
            ChatRole.Assistant -> LlmChatMessage.Role.Assistant
          },
          text = message.text,
        )
      }
    val contextHistory = if (contextBlock.isNullOrBlank()) {
      emptyList()
    } else {
      listOf(
        LlmChatMessage(role = LlmChatMessage.Role.User, text = "Project context:\n$contextBlock"),
        LlmChatMessage(
          role = LlmChatMessage.Role.Assistant,
          text = "Understood. I'll use this project context when answering.",
        ),
      )
    }
    val modelHistory = contextHistory + history
    val startedAt = now()
    val promptChars = text.length
    val contextChars = (contextBlock?.length ?: 0) + history.sumOf { it.text.length }
    state.update {
      it.copy(
        messages = it.messages + ChatMessage(ChatRole.User, text) +
          ChatMessage(ChatRole.Assistant, "Waiting for response...", isPending = true),
        sending = true,
        draft = "",
      )
    }
    sendJobs[chatScope] = scope.launch {
      var firstChunkMs: Long? = null
      val responseBuilder = StringBuilder()
      try {
        val engine = engineSelector.selectedEngine()
        val response = engine.chat(text, modelHistory, activityId(chatScope)) { chunk ->
          if (firstChunkMs == null) {
            firstChunkMs = (now() - startedAt).inWholeMilliseconds.coerceAtLeast(0)
          }
          val first = firstChunkMs
          responseBuilder.append(chunk)
          val partial = responseBuilder.toString()
          state.update { current ->
            current.copy(
              messages = current.messages.map { message ->
                if (message.isPending) message.copy(text = partial, firstChunkMs = first) else message
              },
            )
          }
        }
        val totalMs = (now() - startedAt).inWholeMilliseconds.coerceAtLeast(0)
        state.update { current ->
          current.copy(
            messages = current.messages.map { message ->
              if (message.isPending) {
                ChatMessage(
                  ChatRole.Assistant,
                  response,
                  durationMs = totalMs,
                  firstChunkMs = firstChunkMs,
                )
              } else {
                message
              }
            },
            sending = false,
          )
        }
        recordChatMetric(
          startedAt = startedAt,
          outcome = GenerationMetricOutcome.Succeeded,
          promptChars = promptChars,
          contextChars = contextChars,
          responseChars = response.length,
          firstChunkMs = firstChunkMs,
        )
      } catch (e: Exception) {
        val cancelled = e is kotlinx.coroutines.CancellationException
        val totalMs = (now() - startedAt).inWholeMilliseconds.coerceAtLeast(0)
        state.update { current ->
          current.copy(
            messages = current.messages.map { message ->
              if (message.isPending) {
                ChatMessage(
                  role = ChatRole.Assistant,
                  text = e.message ?: "Chat failed.",
                  isError = true,
                  durationMs = totalMs,
                )
              } else {
                message
              }
            },
            sending = false,
          )
        }
        recordChatMetric(
          startedAt = startedAt,
          outcome = if (cancelled) GenerationMetricOutcome.Cancelled else GenerationMetricOutcome.Failed,
          promptChars = promptChars,
          contextChars = contextChars,
          responseChars = responseBuilder.length.takeIf { it > 0 },
          firstChunkMs = firstChunkMs,
        )
        if (cancelled) throw e
      }
    }
  }

  private suspend fun recordChatMetric(
    startedAt: kotlin.time.Instant,
    outcome: GenerationMetricOutcome,
    promptChars: Int,
    contextChars: Int,
    responseChars: Int?,
    firstChunkMs: Long?,
  ) {
    generationMetrics?.record(
      GenerationMetric(
        taskKind = TaskKind.Chat,
        engineId = engineRepository?.selected?.value?.storageKey,
        outcome = outcome,
        durationMs = (now() - startedAt).inWholeMilliseconds.coerceAtLeast(0),
        firstChunkMs = firstChunkMs,
        promptChars = promptChars,
        contextChars = contextChars,
        responseChars = responseChars,
        timestamp = now(),
      )
    )
  }

  fun clear(chatScope: ChatScope) {
    sendJobs[chatScope]?.cancel()
    sendJobs.remove(chatScope)
    mutableStateOf(chatScope).value = ChatSessionState(scope = chatScope)
    activityIds[chatScope] = randomUUID()
    prepareContext(chatScope)
  }
}
