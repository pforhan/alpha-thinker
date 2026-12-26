package alphainterplanetary.thinker.testutil

import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.engine.core.ChatMessage
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase

/**
 * The general-purpose [PlanningEngine] double, and the base every hand-rolled
 * double in the suite extends: it owns the self-describing properties the
 * engine contract forces everyone to declare — [source],
 * [contextWindowTokens], and [canSummarize] — as constructor parameters/overrides,
 * so a subclass states only the interaction it actually scripts.
 *
 * A test scripts behavior through the vars below: [recommendedTitle], [done],
 * [questions], [batchFor], [summaries], and [generationFailure]; it reads back
 * [calls], [titleCalls], and [summarizeCalls].
 */
open class FakePlanningEngine(
  override var source: LogSource = LogSource.Offline,
  /** The window a budget is a share of; null means the engine composes no prompt. */
  override var contextWindowTokens: Int? = 8192,
  /** Whether this engine reports summarize support for any intent. */
  var summarizeSupported: Boolean = false,
) : PlanningEngine {
  var recommendedTitle: String = "Recommended"
  var done: Boolean = false

  /** Thrown from question generation when set (a [kotlinx.coroutines.CancellationException] to simulate cancellation). */
  var generationFailure: Throwable? = null
  val questions: MutableList<Question> = mutableListOf()
  var calls: MutableList<Call> = mutableListOf()

  /** How many times [recommendTitle] was invoked. */
  var titleCalls: Int = 0
    private set

  /**
   * Supplies a call's batch instead of [questions] when set, which is what a
   * caller generating more than one round needs: a fixed [questions] list is
   * deduped away by the second round and fails as a dead end, whereas a caller
   * that varies by call gets fresh text every round.
   *
   * Handed the call's index (counting from zero) and its [Call.roundId] — the
   * latter because a question's round is what resolves its phase, and a batch
   * built without it lands in no phase at all.
   */
  var batchFor: ((callIndex: Int, roundId: String) -> List<Question>)? = null

  /** The summary returned for [summarize], keyed by phase. */
  val summaries: MutableMap<Phase, String> = mutableMapOf()

  /** Optional intent-specific summaries; takes precedence over [summaries]. */
  val summariesByIntent: MutableMap<Pair<Phase, PhaseSummaryIntent>, String> = mutableMapOf()
  val summarizeCalls: MutableList<SummarizeCall> = mutableListOf()

  /** Response returned by [chat], and the calls it recorded. */
  var chatResponse: String = "Chat response"
  var chatFailure: Throwable? = null
  val chatCalls: MutableList<ChatCall> = mutableListOf()

  override fun canSummarize(intent: PhaseSummaryIntent): Boolean = summarizeSupported

  override suspend fun recommendTitle(synopsis: String, activityId: String): String {
    titleCalls += 1
    return recommendedTitle
  }

  override suspend fun summarize(
    title: String,
    synopsis: String,
    phase: Phase,
    transcript: String,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String {
    summarizeCalls += SummarizeCall(title, synopsis, phase, transcript, intent, activityId)
    return summariesByIntent[phase to intent] ?: summaries[phase] ?: "Summary of ${phase.label}"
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
    val call = Call(title, synopsis, previousQuestions, roundId, phase, priorSummaries)
    calls += call
    generationFailure?.let { throw it }
    val batch = batchFor?.invoke(calls.size - 1, roundId) ?: questions
    return QuestionBatch(batch, done)
  }

  override suspend fun chat(
    prompt: String,
    history: List<ChatMessage>,
    activityId: String,
    onChunk: (suspend (String) -> Unit)?,
  ): String {
    chatCalls += ChatCall(prompt, history, activityId)
    chatFailure?.let { throw it }
    return chatResponse
  }

  /** One recorded call, carrying the whole context the engine was handed. */
  data class Call(
    val title: String,
    val synopsis: String,
    val previousQuestions: List<Question>,
    val roundId: String,
    val phase: Phase,
    val priorSummaries: List<SummarizedPhase> = emptyList(),
  )

  /** One recorded summarize request, carrying the phase transcript it was asked about. */
  data class SummarizeCall(
    val title: String,
    val synopsis: String,
    val phase: Phase,
    val transcript: String,
    val intent: PhaseSummaryIntent,
    val activityId: String,
  )

  /** One recorded chat request. */
  data class ChatCall(
    val prompt: String,
    val history: List<ChatMessage>,
    val activityId: String,
  )
}
