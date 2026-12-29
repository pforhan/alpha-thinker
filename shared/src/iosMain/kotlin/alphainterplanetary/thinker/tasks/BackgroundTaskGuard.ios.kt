package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid

actual fun provideBackgroundTaskGuard(platformContext: PlatformContext): BackgroundTaskGuard =
  IosBackgroundTaskGuard()

/**
 * Best-effort iOS grace period while generation is running.
 *
 * iOS suspends apps shortly after backgrounding; [beginBackgroundTaskWithName]
 * buys limited extra time (typically ~30s) so an in-flight HTTP/LLM call can
 * finish. It cannot keep work running indefinitely while locked. Interruption on
 * expiry is still handled durably by round failure/reconciliation.
 */
private class IosBackgroundTaskGuard : BackgroundTaskGuard {
  override fun onTaskStarted(label: String, projectId: String?): Any? {
    var taskId: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
    taskId = UIApplication.sharedApplication.beginBackgroundTaskWithName(taskName = label) {
      if (taskId != UIBackgroundTaskInvalid) {
        UIApplication.sharedApplication.endBackgroundTask(taskId)
        taskId = UIBackgroundTaskInvalid
      }
    }
    return if (taskId == UIBackgroundTaskInvalid) null else taskId
  }

  override fun onTaskFinished(token: Any?) {
    val taskId = token as? UIBackgroundTaskIdentifier ?: return
    if (taskId != UIBackgroundTaskInvalid) {
      UIApplication.sharedApplication.endBackgroundTask(taskId)
    }
  }
}
