package alphainterplanetary.thinker.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Pending destination requested by a system notification tap. */
object NotificationNavigation {
  private val _pendingProjectId = MutableStateFlow<String?>(null)
  val pendingProjectId: StateFlow<String?> = _pendingProjectId.asStateFlow()

  fun openProject(projectId: String) {
    if (projectId.isBlank()) return
    _pendingProjectId.value = projectId
  }

  fun consumeProject(projectId: String) {
    _pendingProjectId.compareAndSet(projectId, null)
  }
}
