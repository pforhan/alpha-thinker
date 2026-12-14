package alphainterplanetary.thinker.engine.core

/** One prior turn in a manual chat conversation sent to an LLM. */
data class ChatMessage(
  val role: Role,
  val text: String,
) {
  enum class Role {
    User,
    Assistant
  }
}
