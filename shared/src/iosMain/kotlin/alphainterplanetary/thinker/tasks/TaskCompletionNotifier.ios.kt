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
  override fun notifyTaskCompleted(task: GenerationTask) {
    val kind = task.kind
    if (!kind.isUserFacingNotification) return
    if (UIApplication.sharedApplication.applicationState == UIApplicationStateActive) return
    runBestEffort {
      val center = UNUserNotificationCenter.currentNotificationCenter()
      val content = UNMutableNotificationContent().apply {
        val notification = task.toNotificationContent()
        title = notification.title
        body = notification.body
        if (task.projectId.isNotBlank()) {
          userInfo = mapOf<Any?, *>("projectId" to task.projectId)
        }
      }
      val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(1.0, repeats = false)
      val request = UNNotificationRequest.requestWithIdentifier(
        identifier = "task-${task.id}",
        content = content,
        trigger = trigger,
      )
      center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert) { _, _ -> }
      center.addNotificationRequest(request, withCompletionHandler = null)
    }
  }
}
