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
 * Best-effort Android guard for in-flight generation.
 *
 * Starts a foreground service (user-visible notification) and holds wake/wifi
 * locks while tasks are active. The FGS is the main signal that work should
 * survive background/lock; locks reduce CPU/network suspension while the process
 * is alive. This is still best-effort (process may be killed, network may drop),
 * and durable round-failure reconciliation is the correctness backstop.
 */
private class AndroidBackgroundTaskGuard(
  private val appContext: Context,
) : BackgroundTaskGuard {
  override fun onTaskStarted(label: String): Any? {
    runCatching { GenerationForegroundService.start(appContext, label) }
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
    val t = token as? Token
    t?.wifiLock?.let { if (it.isHeld) runCatching { it.release() } }
    t?.wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
    runCatching { GenerationForegroundService.stop(appContext) }
  }

  private data class Token(
    val wakeLock: PowerManager.WakeLock?,
    val wifiLock: WifiManager.WifiLock?,
  )
}
