package alphainterplanetary.thinker.activitylog

import alphainterplanetary.thinker.tasks.TaskKind
import kotlin.time.Instant

enum class GenerationMetricOutcome {
  Succeeded,
  Failed,
  Cancelled,
}

/** Durable timing/outcome actual for one completed generation task. */
data class GenerationMetric(
  val taskKind: TaskKind,
  val engineId: String? = null,
  val modelId: String? = null,
  val outcome: GenerationMetricOutcome,
  val durationMs: Long,
  /** Time until first streamed chunk (or first response for fallback). */
  val firstChunkMs: Long? = null,
  val promptChars: Int? = null,
  val contextChars: Int? = null,
  val responseChars: Int? = null,
  val contextQuestionCount: Int? = null,
  val timestamp: Instant,
)

/** Append-only store for durable generation timing actuals. */
interface GenerationMetrics {
  suspend fun record(metric: GenerationMetric)

  /** Average successful duration for [taskKind], or [defaultMs] when unknown. */
  suspend fun averageDurationMs(taskKind: TaskKind, defaultMs: Long = 30_000L): Long

  /** Average successful first-chunk time for [taskKind], or [defaultMs] when unknown. */
  suspend fun averageFirstChunkMs(taskKind: TaskKind, defaultMs: Long = 30_000L): Long
}
