package alphainterplanetary.thinker.engine.runtime.dev

import alphainterplanetary.thinker.engine.core.ChatMessage
import alphainterplanetary.thinker.engine.core.ForwardingPlanningEngine
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * Decorates a [PlanningEngine] with an optional artificial delay applied
 * before each interaction, driven by [config] (the Testing setting). While the
 * config's [EngineDelayConfig.enabled] is on, each interaction is held for
 * its own chosen [EngineDelayConfig.durationFor] so generation tasks linger
 * on the Task Manager long enough to exercise and inspect its UI and code paths.
 */
class SlowDownPlanningEngine(
  delegate: PlanningEngine,
  private val config: StateFlow<EngineDelayConfig>,
) : ForwardingPlanningEngine(delegate) {

  override suspend fun recommendTitle(synopsis: String, activityId: String): String {
    maybeDelay(EngineInteraction.TitleRecommendation)
    return delegate.recommendTitle(synopsis, activityId)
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
    maybeDelay(EngineInteraction.QuestionGeneration)
    return delegate.generateQuestions(
      title, synopsis, previousQuestions, roundId, phase, activityId, priorSummaries
    )
  }

  /**
   * The summarize request is delayed with the question generation it feeds, and
   * under the same interaction: it is the same model call the user is waiting
   * on, and a separate setting would only be a second dial for one dial's job.
   */
  override suspend fun summarize(
    title: String,
    synopsis: String,
    phase: Phase,
    transcript: String,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String {
    maybeDelay(EngineInteraction.QuestionGeneration)
    return delegate.summarize(title, synopsis, phase, transcript, intent, activityId)
  }

  override suspend fun chat(
    prompt: String,
    history: List<ChatMessage>,
    activityId: String,
    onChunk: (suspend (String) -> Unit)?,
  ): String {
    maybeDelay(EngineInteraction.Chat)
    return delegate.chat(prompt, history, activityId, onChunk)
  }

  private suspend fun maybeDelay(interaction: EngineInteraction) {
    config.value.durationFor(interaction)?.let { duration ->
      delay(duration)
    }
  }
}