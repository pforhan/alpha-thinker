package alphainterplanetary.thinker.ui.platform

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Desktop-only bridge so the window close request can trigger best-effort draft autosave. */
object DesktopCloseCoordinator {
  private val closeInProgress = AtomicBoolean(false)
  private val activeCloseListeners = AtomicInteger(0)
  private val _closeRequested = MutableStateFlow(0)
  val closeRequested: StateFlow<Int> = _closeRequested.asStateFlow()

  var exitApplication: (() -> Unit)? = null

  fun isCloseRequested(): Boolean = closeInProgress.get()

  fun hasActiveCloseListeners(): Boolean = activeCloseListeners.get() > 0

  fun registerCloseListener() {
    activeCloseListeners.incrementAndGet()
  }

  fun unregisterCloseListener() {
    activeCloseListeners.updateAndGet { count -> (count - 1).coerceAtLeast(0) }
  }

  fun requestClose() {
    if (closeInProgress.compareAndSet(false, true)) {
      _closeRequested.value += 1
    }
  }
}
