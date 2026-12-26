package alphainterplanetary.thinker.engine.runtime

import alphainterplanetary.thinker.activitylog.ActivityLogger
import alphainterplanetary.thinker.activitylog.LogScope
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.engine.core.ChatMessage
import alphainterplanetary.thinker.engine.core.ForwardingPlanningEngine
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withContext

/**
 * The interaction-detail writer half of the app-wide activity log (ENG-DESIGN.md
 * schema item 4, write path): it decorates a [PlanningEngine] and gives each
 * interaction an ambient [LogScope] under the caller's activity id, so an
 * LLM-backed engine records its own requests — one `prompt:` row and one
 * terminal `response:`/`failed:` row each, the latter carrying the verbatim model
 * reply — joining the [alphainterplanetary.thinker.tasks.TaskRunner]'s `TaskRun`
 * lifecycle rows for the same activity.
 *
 * What it still files itself is the interaction's *own* outcome row, and only
 * when the delegate reported no request of its own
 * ([LogScope.fallback]): the hardcoded Offline engine never speaks to a model, so
 * there is nothing for it to file and its result would otherwise never reach the
 * log. An engine that did report gets exactly one row pair per request and no
 * second, duplicate summary.
 *
 * [LogTopic] is chosen per interaction and [source] reflects whichever
 * engine actually ran. Other decorators need no change: a plain `suspend`
 * delegation (as [SlowDownPlanningEngine] does) carries the scope through.
 *
 * A generation that had to compact its context is several interactions in a row
 * and files one pair per request like any other: a compaction/export summary
 * pair per phase that was summarized, then the `QuestionGeneration` pair last —
 * which is the pair the activity's headline is read from (see `ActivityRecord`),
 * so the summarization work stays visible in the expanded log without taking
 * over the activity's own story.
 */
class LoggingPlanningEngine(
  delegate: PlanningEngine,
  private val log: ActivityLogger,
) : ForwardingPlanningEngine(delegate) {

  override suspend fun recommendTitle(synopsis: String, activityId: String): String =
    logged(
      activityId = activityId, topic = LogTopic.TitleRecommendation,
      summary = { title -> title },
    ) {
      delegate.recommendTitle(synopsis, activityId)
    }

  override suspend fun summarize(
    title: String,
    synopsis: String,
    phase: Phase,
    transcript: String,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String =
    logged(
      activityId = activityId,
      topic = when (intent) {
        PhaseSummaryIntent.Compaction -> LogTopic.CompactionSummary
        PhaseSummaryIntent.Export -> LogTopic.ExportSummary
      },
      summary = { summary -> summary },
    ) {
      delegate.summarize(title, synopsis, phase, transcript, intent, activityId)
    }

  override suspend fun generateQuestions(
    title: String,
    synopsis: String,
    previousQuestions: List<Question>,
    roundId: String,
    phase: Phase,
    activityId: String,
    priorSummaries: List<SummarizedPhase>,
  ): QuestionBatch =
    logged(
      activityId = activityId, topic = LogTopic.QuestionGeneration,
      summary = { batch -> batch.summary() },
    ) {
      delegate.generateQuestions(
        title = title,
        synopsis = synopsis,
        previousQuestions = previousQuestions,
        roundId = roundId,
        phase = phase,
        activityId = activityId,
        priorSummaries = priorSummaries,
      )
    }

  override suspend fun chat(
    prompt: String,
    history: List<ChatMessage>,
    activityId: String,
    onChunk: (suspend (String) -> Unit)?,
  ): String =
    logged(
      activityId = activityId, topic = LogTopic.Chat,
      summary = { response -> response },
    ) {
      delegate.chat(prompt, history, activityId, onChunk)
    }

  /**
   * Runs one interaction with its [LogScope] installed, then files the
   * interaction's outcome row — through the scope, so it is skipped the moment a
   * request has filed one of its own.
   */
  private suspend fun <T> logged(
    activityId: String,
    topic: LogTopic,
    summary: (T) -> String,
    block: suspend () -> T,
  ): T {
    val scope = LogScope { log.context(activityId, topic, source) }
    return try {
      val result = withContext(scope) { block() }
      scope.fallback()?.response(summary(result))
      result
    } catch (e: CancellationException) {
      scope.fallback()?.closeCancelled()
      throw e
    } catch (e: Exception) {
      scope.fallback()?.closeFailed(e.message ?: e.toString())
      throw e
    }
  }
}
