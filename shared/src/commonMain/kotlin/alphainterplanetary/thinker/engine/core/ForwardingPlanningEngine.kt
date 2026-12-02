package alphainterplanetary.thinker.engine.core

import alphainterplanetary.thinker.activitylog.LogSource

/**
 * The shared base for [PlanningEngine] decorators: it forwards the engine's
 * self-describing facts — [source], [usesNetwork], [usesLlm],
 * [contextWindowTokens], and [canSummarize] — to the wrapped [delegate], which
 * is the only answer any of them can have. A decorator observes or throttles an
 * engine; it never changes which producer will run, whether it uses a network or
 * model, how large its window is, or what it can do, so it must never spell
 * those out itself. [source] in particular drives the activity log's
 * attribution, and a decorator answering it on its own would file its rows under
 * the wrong producer.
 *
 * [close] is forwarded for the same reason: a decorator wraps the delegate's
 * resource rather than owning one, so releasing the decorator has to release
 * what it wraps.
 *
 * The interaction methods are deliberately *not* forwarded: a decorator's whole
 * job is to decide what to do around them, so the compiler should make each
 * decorator answer for every interaction rather than let a new one slip through
 * undecorated.
 */
abstract class ForwardingPlanningEngine(
  protected val delegate: PlanningEngine,
) : PlanningEngine {

  override val source: LogSource
    get() = delegate.source

  override val contextWindowTokens: Int?
    get() = delegate.contextWindowTokens

  override fun canSummarize(intent: PhaseSummaryIntent): Boolean =
    delegate.canSummarize(intent)

  override fun close() {
    delegate.close()
  }
}
