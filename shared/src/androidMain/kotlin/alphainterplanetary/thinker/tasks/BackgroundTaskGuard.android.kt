package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.AndroidPlatformContext
import alphainterplanetary.thinker.di.PlatformContext
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

actual fun provideBackgroundTaskGuard(platformContext: PlatformContext): BackgroundTaskGuard {
  val context = (platformContext as? AndroidPlatformContext)?.appContext
    ?: return NoOpBackgroundTaskGuard
  return AndroidBackgroundTaskGuard(context)
}

/**
 * Best-effort Android guard: keeps CPU/network awake while a generation task is
 * running so a lock screen or brief backgrounding is less likely to interrupt an
 * in-flight LLM request.
 *
 * This is not a foreground service, so Android may still kill/suspend the process
 * under background pressure. Durable round outcomes + startup reconciliation are
 * the correctness backstop; this guard improves the "survive lock/background"
 * odds when the process remains alive.
 */
private class AndroidBackgroundTaskGuard(
  private val appContext: Context,
) : BackgroundTaskGuard {
  override fun onTaskStarted(label: String): Any? {
    val power = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlphaThinker:Generation")
      ?.apply {
        setReferenceCounted(false)
        runCatching { acquire(10 * 60 * 1000L) } // 10 min safety cap
      }
    val wifi = (appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
      ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AlphaThinker:Generation")
      ?.apply {
        setReferenceCounted(false)
        runCatching { acquire() }
      }
    return Token(wakeLock, wifi)
  }

  override fun onTaskFinished(token: Any?) {
    val t = token as? Token ?: return
    t.wifiLock?.let { if (it.isHeld) runCatching { it.release() } }
    t.wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
  }

  private data class Token(
    val wakeLock: PowerManager.WakeLock?,
    val wifiLock: WifiManager.WifiLock?,
  )
}
