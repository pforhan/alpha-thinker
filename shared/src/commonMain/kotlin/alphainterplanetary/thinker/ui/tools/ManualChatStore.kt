package alphainterplanetary.thinker.ui.tools

import alphainterplanetary.thinker.engine.core.ChatMessage as LlmChatMessage
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.PlanningEngineSelector
import alphainterplanetary.thinker.util.randomUUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ChatRole { User, Assistant }

data class ChatMessage(
  val role: ChatRole,
  val text: String,
  val isError: Boolean = false,
  val isPending: Boolean = false,
)

/**
 * In-memory manual LLM chat state. Kept for the app process lifetime so the user
 * can leave and return to the conversation, but never persisted to disk outside
 * the Activity Log rows written by the engine.
 */
class ManualChatStore(
  private val engineSelector: PlanningEngineSelector,
  private val scope: CoroutineScope,
) {
  private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
  val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

  private val _sending = MutableStateFlow(false)
  val sending: StateFlow<Boolean> = _sending.asStateFlow()

  private var sendJob: Job? = null
  private var activityId: String = randomUUID()

  /** Approximate tokens used by the conversation text (rough chars/4 estimate). */
  fun estimatedContextTokens(): Int =
    _messages.value.sumOf { it.text.length }.let { (it + 3) / 4 }

  /** The selected engine's context window, if it reports one. */
  fun contextWindowTokens(): Int? = engineSelector.selectedEngine().contextWindowTokens

  fun send(prompt: String) {
    val text = prompt.trim()
    if (text.isEmpty() || _sending.value) return
    val history = _messages.value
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
    _messages.update {
      it + ChatMessage(ChatRole.User, text) +
        ChatMessage(ChatRole.Assistant, "Waiting for response...", isPending = true)
    }
    _sending.value = true
    sendJob = scope.launch {
      try {
        val engine = engineSelector.selectedEngine()
        val response = engine.chat(text, history, activityId)
        _messages.update { messages ->
          messages.map { message ->
            if (message.isPending) ChatMessage(ChatRole.Assistant, response) else message
          }
        }
      } catch (e: Exception) {
        _messages.update { messages ->
          messages.map { message ->
            if (message.isPending) {
              ChatMessage(
                role = ChatRole.Assistant,
                text = e.message ?: "Chat failed.",
                isError = true,
              )
            } else {
              message
            }
          }
        }
      } finally {
        _sending.value = false
      }
    }
  }

  fun clear() {
    sendJob?.cancel()
    sendJob = null
    _sending.value = false
    _messages.value = emptyList()
    activityId = randomUUID()
  }
}
