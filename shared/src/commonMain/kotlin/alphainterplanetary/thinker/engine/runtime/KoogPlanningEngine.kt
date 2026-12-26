package alphainterplanetary.thinker.engine.runtime

import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import kotlinx.coroutines.flow.collect
import alphainterplanetary.thinker.activitylog.LogRequest
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.logRequest
import alphainterplanetary.thinker.engine.core.ChatMessage
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningContext
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.model.RoundOutcome
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.util.jsonArray
import alphainterplanetary.thinker.util.now
import alphainterplanetary.thinker.util.randomUUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import kotlinx.serialization.json.Json

/**
 * The LLM-hosted [PlanningEngine], implemented over Koog's [PromptExecutor]
 * seam (a `MultiLLMPromptExecutor` over whichever LLM client the active
 * backend supplies; ENG-DESIGN.md "LLM Inference Layer").
 *
 * Both question interactions ask the model for a JSON array of question strings
 * and parse it with kotlinx.serialization, and no other shape is accepted: a
 * reply we can't read fails the generation rather than being partially
 * recovered (see [parseQuestions]). A well-formed empty array reports `done` —
 * the LLM's "nothing more to produce" signal. The title and the
 * phase-summary interactions ask for prose and take it as written; only the
 * question batch has a shape to refuse.
 *
 * Each request is built once and reported into the ambient LogScope as it is
 * sent ([logRequest]), so the `prompt:` row is read back off the very [Prompt]
 * the backend received and the reply is filed verbatim on that request's own
 * outcome row — including the ones we could not read, where the failing message
 * alone says what went wrong and not what the model actually said.
 */
class KoogPlanningEngine(
  private val backend: KoogPlanningBackend,
) : PlanningEngine {

  override val source: LogSource
    get() = backend.source

  /**
   * The model's own window, read off the [ai.koog.prompt.llm.LLModel] rather
   * than configured: the app's budget is a share of it, so it has to be the
   * real number. Null when the backend's model carries none — a user-typed
   * OpenAI-compatible id does not, which is why the remote connection fields
   * declare a window and hand it to the model.
   */
  override val contextWindowTokens: Int?
    get() = backend.model.contextLength?.toInt()

  /** A model-backed engine can summarize for any supported intent. */
  override fun canSummarize(intent: PhaseSummaryIntent): Boolean = true

  /** The backend owns the client, so releasing the engine releases the backend. */
  override fun close() {
    backend.close()
  }

  override suspend fun recommendTitle(synopsis: String, activityId: String): String {
    requireSufficientInformation(synopsis, "a title")
    val built = prompt(PromptRecommendTitle) {
      system(TitleSystemPrompt)
      user(titleUserPrompt(synopsis))
    }
    val request = logRequest(built.asLogText())
    val text = send(built, request)
    if (text.isEmpty()) {
      val message = "The model returned an empty title"
      request?.failed(message, text)
      throw PlanningEngine.AnalysisFailure(message)
    }
    request?.responded(text, text)
    return text
  }

  override suspend fun summarize(
    title: String,
    synopsis: String,
    phase: Phase,
    transcript: String,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String {
    val built = prompt(PromptSummarizeAnswers) {
      system(intent.summarizeSystemPrompt())
      user(intent.summarizeUserPrompt(title, synopsis, phase, transcript))
    }
    val request = logRequest(built.asLogText())
    val text = send(built, request)
    if (text.isEmpty()) {
      val message = "The model returned an empty ${intent.storageKey} summary for ${phase.label}"
      request?.failed(message, text)
      throw PlanningEngine.AnalysisFailure(message)
    }
    // The summary *is* the reply, so it headlines its own row: there is no
    // parsed structure to reduce it to, and the whole point of the request was
    // to produce this text.
    request?.responded(text, text)
    return text
  }

  override suspend fun chat(
    prompt: String,
    history: List<ChatMessage>,
    activityId: String,
    onChunk: (suspend (String) -> Unit)?,
  ): String {
    val built = prompt(PromptChat) {
      system(ChatSystemPrompt)
      history.forEach { message ->
        when (message.role) {
          ChatMessage.Role.User -> user(message.text)
          ChatMessage.Role.Assistant -> assistant(message.text)
        }
      }
      user(prompt)
    }
    val request = logRequest("USER\n$prompt")
    val text = if (onChunk == null) {
      send(built, request)
    } else {
      streamChat(built, request, onChunk)
    }
    if (text.isEmpty()) {
      val message = "The model returned an empty chat response"
      request?.failed(message, text)
      throw PlanningEngine.AnalysisFailure(message)
    }
    request?.responded(text, text)
    return text
  }

  private suspend fun streamChat(
    built: Prompt,
    request: LogRequest?,
    onChunk: suspend (String) -> Unit,
  ): String {
    return try {
      val sb = StringBuilder()
      backend.executor.executeStreaming(built, backend.model).collect { frame ->
        if (frame is StreamFrame.TextDelta) {
          sb.append(frame.text)
          onChunk(frame.text)
        }
      }
      val text = sb.toString().trim()
      if (text.isEmpty()) {
        // Some providers may not emit TextDelta frames; fall back to non-streaming.
        val full = send(built, request)
        if (full.isNotEmpty()) onChunk(full)
        full
      } else {
        text
      }
    } catch (e: CancellationException) {
      request?.cancelled()
      throw e
    } catch (_: Exception) {
      // Streaming unsupported or failed before useful output; fall back.
      val full = send(built, request)
      if (full.isNotEmpty()) onChunk(full)
      full
    }
  }

  override suspend fun generateQuestions(
    title: String,
    synopsis: String,
    previousQuestions: List<Question>,
    roundId: String,
    phase: Phase,
    activityId: String,
    priorSummaries: List<SummarizedPhase>,
  ): QuestionBatch {
    requireSufficientInformation(synopsis)
    // An empty list is only ever a brand-new project's opening round, so it is
    // the one thing that still distinguishes the two prompt shapes — kept in
    // the prompt id alone, where it separates their traces for free.
    val promptId =
      if (previousQuestions.isEmpty()) PromptInitialQuestions else PromptFollowUpQuestions
    val built = prompt(promptId) {
      system(QuestionsSystemPrompt)
      user(questionsUserPrompt(title, synopsis, phase, previousQuestions, priorSummaries))
    }
    val request = logRequest(built.asLogText())
    val text = send(built, request)
    val batch = try {
      batch(parseQuestions(text), roundId)
    } catch (e: Exception) {
      request?.failed(e.message ?: e.toString(), text)
      throw e
    }
    request?.responded(batch.summary(), text)
    return batch
  }

  /**
   * The model's verbatim reply to [built], or the failure it raised — which
   * [request] has already recorded, since a send that never got a reply is
   * exactly the case whose row would otherwise stand empty.
   */
  private suspend fun send(built: Prompt, request: LogRequest?): String = try {
    backend.executor.execute(built, backend.model).textContent().trim()
  } catch (e: CancellationException) {
    request?.cancelled()
    throw e
  } catch (e: Exception) {
    val message = e.message ?: e.toString()
    request?.failed(message)
    throw PlanningEngine.AnalysisFailure(message)
  }

  /**
   * A batch from the parsed questions, or a failure when the reply couldn't be
   * read. Only a well-formed empty array means "done" — reporting an unreadable
   * reply as [QuestionBatch.done] would latch the round exhausted, and that state
   * is storage-backed, so the phase would read as finished (and "Get more
   * questions" would stay disabled) until the project was recreated. Failing
   * instead leaves the round [RoundOutcome.Failed] and the phase open to retry.
   */
  private fun batch(drafts: List<String>?, roundId: String): QuestionBatch {
    if (drafts == null) {
      throw PlanningEngine.AnalysisFailure(
        "The model didn't reply with a JSON array of question strings",
      )
    }
    val timestamp = now()
    return QuestionBatch(
      questions = drafts.map { text -> newQuestion(text, roundId, timestamp) },
      done = drafts.isEmpty(),
    )
  }

  private fun newQuestion(text: String, roundId: String, timestamp: Instant): Question =
    Question(
      id = randomUUID(),
      text = text,
      timestamp = timestamp,
      roundId = roundId,
    )

  /**
   * The questions in a model reply, or null when the reply carries no JSON array
   * of quoted strings — the only shape the prompt asks for, and the only one
   * worth reading. The array is taken from wherever it appears, so fences,
   * surrounding prose, and an object wrapping it are all fine; everything else
   * is refused rather than guessed at, because a half-recovered batch is
   * indistinguishable from a real one downstream (see [batch]).
   */
  private fun parseQuestions(text: String): List<String>? {
    val body = text.jsonArray() ?: return null
    return runCatching {
      questionJson.decodeFromString<List<String>>(body)
    }.getOrNull()
      ?.map { it.trim() }
      ?.filter { it.isNotEmpty() }
  }

  /**
   * A built prompt as one log row: each message under its role. Reading it off
   * the [Prompt] rather than re-rendering its arguments is the whole point —
   * the row and the request cannot drift apart, however the prompt grows.
   */
  private fun Prompt.asLogText(): String =
    messages.joinToString("\n\n") { message ->
      "${message.role()}\n${message.textContent()}"
    }

  private fun titleUserPrompt(synopsis: String): String =
    "Project synopsis:\n$synopsis\n\nReturn the project title."

  private fun PhaseSummaryIntent.summarizeSystemPrompt(): String = when (this) {
    PhaseSummaryIntent.Compaction -> CompactionSummarizeSystemPrompt
    PhaseSummaryIntent.Export -> ExportSummarizeSystemPrompt
  }

  /**
   * One past phase's answers, as the model saw them — the same
   * [PlanningContext.line]s the question prompt renders, so a summary is
   * written against exactly the transcript it is meant to replace. The
   * receiver intent controls what the summary is for.
   */
  private fun PhaseSummaryIntent.summarizeUserPrompt(
    title: String,
    synopsis: String,
    phase: Phase,
    transcript: String,
  ): String {
    val goal = when (this) {
      PhaseSummaryIntent.Compaction ->
        "Summarize what this phase settled, so a later round does not ask again."

      PhaseSummaryIntent.Export ->
        "Write a human-readable summary of this phase for a project export."
    }
    return "Planning a project titled \"$title\".\n" +
      "Project synopsis:\n$synopsis\n\n" +
      "This planning phase (${phase.label}) is finished:\n" +
      "$transcript\n\n" +
      goal
  }

  /**
   * One prompt for every question round. The interview-so-far block is the
   * whole transcript — every prior question with whatever the user has done
   * with it (see [PlanningContext.line]) — and is always present, reading
   * "(none)" on a project's opening round, so a first batch and a later one
   * cannot drift into different shapes. The title reaches every round, not
   * just the first. [priorSummaries] lead the block when the project's
   * earlier phases were condensed to make room; the questions they stand in
   * for are still in the transcript, marked as summarized rather than
   * omitted, so a model never re-asks what the summary already answers.
   */
  private fun questionsUserPrompt(
    title: String,
    synopsis: String,
    phase: Phase,
    previousQuestions: List<Question>,
    priorSummaries: List<SummarizedPhase> = emptyList(),
  ): String =
    "Planning a project titled \"$title\".\n" +
      "Project synopsis:\n$synopsis\n\n" +
      "The interview so far:\n" +
      PlanningContext.render(previousQuestions, priorSummaries).ifEmpty { "(none)" } + "\n\n" +
      "Propose new questions for this phase. Focus on " +
      "Phase: ${phase.label} — ${phase.description}\n" +
      "but if there are crucial details missing that block this phase you may " +
      "go deeper on what has been answered."

  companion object {
    const val PromptRecommendTitle = "alpha-thinker-recommend-title"
    const val PromptInitialQuestions = "alpha-thinker-initial-questions"
    const val PromptFollowUpQuestions = "alpha-thinker-follow-up-questions"
    const val PromptSummarizeAnswers = "alpha-thinker-summarize-answers"
    const val PromptChat = "alpha-thinker-chat"

    const val TitleSystemPrompt = "You are a project-planning assistant. Recommend a short, " +
      "memorable project title from the user's synopsis. Reply with only the title — no quotes, " +
      "no explanation, no trailing period."

    const val QuestionsSystemPrompt = "You are a project-planning assistant. " +
      "The user provides the current planning phase and the interview history " +
      "(format: question | status/answer). " +
      "Ask 3-5 new, focused questions for this phase. " +
      "Avoid generic, easily web-researched questions; prefer questions that need this project's specific context or the user's decisions. " +
      "If the project description is vague, ask clarifying questions instead of guessing. " +
      // "Do not repeat questions from the history. " +
      "Reply with ONLY a valid JSON array of strings, e.g. [\"Question 1?\", \"Question 2?\"]"

    const val ChatSystemPrompt = "You are a helpful assistant."

    /**
     * Compaction summary: short prose a later planning round can rely on. The
     * length cap matters because the whole reason for the call is that the
     * verbatim phase no longer fits in context.
     */
    const val CompactionSummarizeSystemPrompt =
      "You are a project-planning assistant. Condense a " +
        "finished planning phase of a project interview into a short summary that a later " +
        "planning round can rely on. Keep the decisions the user made, the facts and " +
        "constraints they committed to, and anything they explicitly ruled out — those are " +
        "what must not be re-asked. Drop the reasoning, the restatement, and the questions " +
        "with nothing behind them. Write plain prose under 150 words, no headings, no bullets, " +
        "no preamble."

    /**
     * Export summary: a human-readable phase summary for a project document.
     * Emphasizes themes, decisions, insights, and open items over prompt-budget
     * compression.
     */
    const val ExportSummarizeSystemPrompt =
      "You are a project-planning assistant. Write a clear, human-readable summary of a " +
        "finished planning phase for a project export. Highlight the main themes, key " +
        "decisions and insights, and any notable risks, constraints, or open items. Be " +
        "faithful to what the user said; do not invent details. Write concise plain text " +
        "under 220 words. You may use short paragraphs or a few short bullets if helpful, " +
        "but no headings and no preamble."

    /**
     * Strict on purpose. The default is already strict, but stating it pins the
     * reason: a lenient decode would read a bracketed bullet list like
     * `[P1] What is the MVP?` as a one-element array of unquoted strings instead
     * of refusing it.
     */
    val questionJson: Json = Json {
      isLenient = false
    }
  }
}

/**
 * The role a prompt message is logged under, e.g. `SYSTEM` (see `asLogText`).
 * Exhaustive on purpose: a new Koog message type has to say how it reads in the
 * log rather than fall through to a placeholder.
 */
private fun Message.role(): String = when (this) {
  is Message.System -> "SYSTEM"
  is Message.User -> "USER"
  is Message.Assistant -> "ASSISTANT"
}
