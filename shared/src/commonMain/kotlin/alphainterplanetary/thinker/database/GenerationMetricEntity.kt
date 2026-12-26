package alphainterplanetary.thinker.database

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * Durable timing/outcome record for a generation task.
 *
 * Kept in [ActivityDatabase] (separate from project data) but distinct from the
 * purgeable [LogEntryEntity] journal so timing actuals survive log pruning and
 * can back UI averages/expectations later.
 */
@Entity(
  tableName = "generation_metrics",
  indices = [
    Index("taskKind"),
    Index("timestampMillis"),
  ],
)
data class GenerationMetricEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val taskKind: String,
  val engineId: String? = null,
  val modelId: String? = null,
  /** Terminal outcome name: Succeeded, Failed, or Cancelled. */
  val outcome: String,
  /** Wall-clock duration of the task body in milliseconds. */
  val durationMs: Long,
  /** Time until first streamed chunk (or first response for fallback). */
  val firstChunkMs: Long? = null,
  /** Prompt size hint (chars) when known. */
  val promptChars: Int? = null,
  /** Project/context size hint (chars) when known. */
  val contextChars: Int? = null,
  /** Response size hint (chars) when known. */
  val responseChars: Int? = null,
  /** Number of prior questions included as context when known. */
  val contextQuestionCount: Int? = null,
  val timestampMillis: Long,
)
