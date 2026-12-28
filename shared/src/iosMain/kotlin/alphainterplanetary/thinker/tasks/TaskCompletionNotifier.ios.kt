package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext
import alphainterplanetary.thinker.util.runBestEffort
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationStateActive
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter

actual fun provideTaskCompletionNotifier(platformContext: PlatformContext): TaskCompletionNotifier =
  IosTaskCompletionNotifier()

private class IosTaskCompletionNotifier : TaskCompletionNotifier {
  override fun notifyTaskCompleted(kind: TaskKind, succeeded: Boolean, detail: String?) {
    if (!kind.isUserFacingNotification) return
    if (UIApplication.sharedApplication.applicationState == UIApplicationStateActive) return
    runBestEffort {
      val center = UNUserNotificationCenter.currentNotificationCenter()
      val content = UNMutableNotificationContent().apply {
        title = if (succeeded) "${kind.displayLabel} complete" else "${kind.displayLabel} failed"
        body = detail ?: if (succeeded) {
          "Alpha Thinker finished while the app was in the background."
        } else {
          "Alpha Thinker couldn't finish this task."
        }
      }
      val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(1.0, repeats = false)
      val request = UNNotificationRequest.requestWithIdentifier(
        identifier = "task-${kind.name}-${if (succeeded) "ok" else "fail"}",
        content = content,
        trigger = trigger,
      )
      center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert) { _, _ -> }
      center.addNotificationRequest(request, withCompletionHandler = null)
    }
  }
}
