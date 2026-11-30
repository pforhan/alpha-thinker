package alphainterplanetary.thinker.engine.core

import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.phases.Phase
import kotlin.coroutines.cancellation.CancellationException

/**
 * Shared, programmatic phase-summarization primitives.
 *
 * Centralizes phase transcript selection and the [PlanningEngine.summarize]
 * interaction so budget-driven prompt compaction and best-effort export/background
 * summarization can share core logic while applying different [PhaseSummaryIntent]s.
 */
object PhaseSummarization {
  /**
   * Transcripts for prompt compaction: past phases with summarizable content,
   * oldest first, excluding the current phase.
   */
  fun compactionTranscripts(project: Project): List<PhaseTranscript> =
    project.phaseTranscripts(includeCurrentPhase = false)

  /**
   * Transcripts for export/background summarization: phases with summarizable
   * content (including the current phase), in phase-library order.
   */
  fun exportTranscripts(project: Project): List<PhaseTranscript> =
    project.phaseTranscripts(includeCurrentPhase = true)

  /**
   * Summarizes a phase [transcript] for [intent] and returns the summary text.
   * Note that this does not summarize an entire project.
   *
   * Propagates failures from [PlanningEngine.summarize]; callers that want
   * best-effort behavior should use [summarizeOrNull].
   */
  suspend fun summarize(
    engine: PlanningEngine,
    title: String,
    synopsis: String,
    transcript: PhaseTranscript,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String =
    engine.summarize(
      title = title,
      synopsis = synopsis,
      phase = transcript.phase,
      transcript = transcript.transcript,
      intent = intent,
      activityId = activityId,
    )

  /**
   * Summarizes [transcript] for [intent] and returns the trimmed summary, or
   * null when [engine] cannot summarize that intent or summarization fails.
   * Cancellation is rethrown.
   */
  suspend fun summarizeOrNull(
    engine: PlanningEngine,
    title: String,
    synopsis: String,
    transcript: PhaseTranscript,
    intent: PhaseSummaryIntent,
    activityId: String,
  ): String? {
    if (!engine.canSummarize(intent)) return null
    val summary = try {
      summarize(engine, title, synopsis, transcript, intent, activityId)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      null
    }
    return summary?.trim()?.ifBlank { null }
  }
}
