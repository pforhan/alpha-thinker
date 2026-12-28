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
  return AndroidTaskCompletionNotifier(context)
}

private class AndroidTaskCompletionNotifier(
  private val appContext: Context,
) : TaskCompletionNotifier {
  override fun notifyTaskCompleted(kind: TaskKind, succeeded: Boolean, detail: String?) {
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
      ensureChannel(manager)
      val title = if (succeeded) "${kind.displayLabel} complete" else "${kind.displayLabel} failed"
      val text = detail ?: if (succeeded) {
        "Alpha Thinker finished while the app was in the background."
      } else {
        "Alpha Thinker couldn't finish this task."
      }
      val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Notification.Builder(appContext, CHANNEL_ID)
      } else {
        @Suppress("DEPRECATION")
        Notification.Builder(appContext)
      }
      val notification = builder
        .setContentTitle(title)
        .setContentText(text)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setAutoCancel(true)
        .build()
      manager.notify((kind.name.hashCode() xor (if (succeeded) 1 else 2)), notification)
    }
  }

  private fun ensureChannel(manager: NotificationManager) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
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

  companion object {
    private const val CHANNEL_ID = "task_completion"
  }
}
