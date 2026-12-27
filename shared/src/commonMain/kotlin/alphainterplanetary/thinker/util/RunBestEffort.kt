package alphainterplanetary.thinker.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [block] best-effort: failures are reported to [onError] and do not propagate.
 * [CancellationException] is always rethrown to preserve structured cancellation.
 */
inline fun runBestEffort(
  onError: (Throwable) -> Unit = {},
  block: () -> Unit,
) {
  try {
    block()
  } catch (e: CancellationException) {
    throw e
  } catch (t: Throwable) {
    try {
      onError(t)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      // Never let error reporting break the best-effort path.
    }
  }
}
