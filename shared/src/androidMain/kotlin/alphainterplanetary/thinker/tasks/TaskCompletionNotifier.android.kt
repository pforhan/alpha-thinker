package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.AndroidPlatformContext
import alphainterplanetary.thinker.di.PlatformContext
import alphainterplanetary.thinker.util.runBestEffort
import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

actual fun provideTaskCompletionNotifier(platformContext: PlatformContext): TaskCompletionNotifier {
  val context = (platformContext as? AndroidPlatformContext)?.appContext
    ?: return NoOpTaskCompletionNotifier
  GenerationForegroundService.ensureChannel(context)
  return AndroidTaskCompletionNotifier(context).also { it.ensureChannel() }
}

private class AndroidTaskCompletionNotifier(
  private val appContext: Context,
) : TaskCompletionNotifier {
  override fun notifyTaskCompleted(task: GenerationTask) {
    val kind = task.kind
    if (!kind.isUserFacingNotification) return
    if (isAppInForeground()) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
      PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    runBestEffort {
      val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      ensureChannel()
      val content = task.toNotificationContent()
      val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Notification.Builder(appContext, CHANNEL_ID)
      } else {
        @Suppress("DEPRECATION")
        Notification.Builder(appContext)
      }
      val contentIntent = projectContentIntent(appContext, task.projectId)
      val notification = builder
        .setContentTitle(content.title)
        .setContentText(content.body)
        .setStyle(Notification.BigTextStyle().bigText(content.body))
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setAutoCancel(true)
        .apply { if (contentIntent != null) setContentIntent(contentIntent) }
        .build()
      manager.notify(notificationId(task), notification)
    }
  }

  internal fun ensureChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    // Remove previous channel IDs so the current default sound/vibration profile applies.
    manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
    manager.deleteNotificationChannel(SILENT_CHANNEL_ID)
    val channel = NotificationChannel(
      CHANNEL_ID,
      "Task completion",
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      description = "Alerts when Alpha Thinker finishes a task in the background"
    }
    manager.createNotificationChannel(channel)
  }

  private fun isAppInForeground(): Boolean {
    val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    val process = am.runningAppProcesses?.firstOrNull { it.processName == appContext.packageName }
      ?: return false
    return process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
  }

  private fun notificationId(task: GenerationTask): Int =
    (task.projectId.hashCode() * 31 + task.kind.name.hashCode()) xor task.status.name.hashCode()

  companion object {
    private const val CHANNEL_ID = "task_completion_default"
    private const val LEGACY_CHANNEL_ID = "task_completion"
    private const val SILENT_CHANNEL_ID = "task_completion_silent"
  }
}
