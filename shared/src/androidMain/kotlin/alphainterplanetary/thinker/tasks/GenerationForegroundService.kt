package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.util.runBestEffort
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Foreground service kept alive while generation tasks are running.
 *
 * This gives Android a stronger signal than wake locks alone that the
 * user-initiated work should survive backgrounding/lock. It is still
 * best-effort: the process may be killed in extreme conditions, and the durable
 * round-failure reconciliation remains the correctness backstop.
 */
class GenerationForegroundService : Service() {
  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Generating questions"
    val notification = buildNotification(label)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      @Suppress("DEPRECATION")
      startForeground(NOTIFICATION_ID, notification)
    }
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
    super.onDestroy()
  }

  private fun buildNotification(label: String): Notification {
    ensureChannel(this)
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      Notification.Builder(this, CHANNEL_ID)
    } else {
      @Suppress("DEPRECATION")
      Notification.Builder(this)
    }
    return builder
      .setContentTitle("Alpha Thinker")
      .setContentText(label)
      .setSmallIcon(android.R.drawable.stat_notify_sync)
      .setOngoing(true)
      .build()
  }

  companion object {
    private const val CHANNEL_ID = "generation_tasks"
    private const val NOTIFICATION_ID = 41021
    private const val EXTRA_LABEL = "label"

    fun ensureChannel(context: Context) {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel = NotificationChannel(
        CHANNEL_ID,
        "Background tasks",
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = "Shows while Alpha Thinker finishes generation work"
      }
      manager.createNotificationChannel(channel)
    }

    fun start(context: Context, label: String) {
      val intent = Intent(context, GenerationForegroundService::class.java)
        .putExtra(EXTRA_LABEL, label)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stop(context: Context) {
      runBestEffort {
        context.stopService(Intent(context, GenerationForegroundService::class.java))
      }
    }
  }
}
