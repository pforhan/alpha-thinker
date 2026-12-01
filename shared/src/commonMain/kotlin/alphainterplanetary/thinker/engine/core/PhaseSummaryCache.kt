package alphainterplanetary.thinker.engine.core

/**
 * A persisted, intent-aware phase summary produced for specific summary inputs.
 *
 * [inputFingerprint] fingerprints the full summary input (project title/synopsis
 * plus covered phase transcript) so a cache hit is valid only when the
 * summarized input is unchanged. [coveredQuestionIds] records which questions the
 * summary stands in for (aligned with [SummarizedPhase]).
 */
data class CachedPhaseSummary(
  val projectId: String,
  val phaseKey: String,
  val intent: PhaseSummaryIntent,
  val engineIdentity: String,
  /** 16-char FNV-1a hex fingerprint of the length-prefixed summary input, not the raw input. */
  val inputFingerprint: String,
  val coveredQuestionIds: Set<String>,
  val summaryText: String,
  val createdAtEpochMs: Long,
)
