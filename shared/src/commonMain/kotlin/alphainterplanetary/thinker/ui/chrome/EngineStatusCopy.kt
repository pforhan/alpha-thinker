package alphainterplanetary.thinker.ui.chrome

/**
 * The chrome's user-facing copy for an [EngineStatus]. Kept out of
 * [EngineStatus] itself: the derivation is pure data so it can be tested
 * without asserting on English, while the surfaces that word the same state need
 * to word it the same way.
 */
internal fun EngineReadiness.readout(): String =
  when (this) {
    EngineReadiness.Local -> "runs on this device"
    EngineReadiness.Ready -> "ready"
    EngineReadiness.NeedsSetup -> "needs setup"
  }

/** The whole status as one sentence, describing what the app will do. */
internal fun EngineStatus.summary(): String = buildString {
  append("Engine status: $label. ")
  append(readiness.readout())
  if (endpoint.isNotBlank()) append(" — $endpoint")
  if (model.isNotBlank()) append(" — $model")
}
