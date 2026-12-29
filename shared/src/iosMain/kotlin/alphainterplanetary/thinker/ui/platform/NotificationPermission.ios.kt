package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter

internal actual val isMobilePlatform: Boolean = true

@Composable
internal actual fun rememberNotificationPermissionRequest(): (() -> Unit)? {
  return remember {
    {
      val center = UNUserNotificationCenter.currentNotificationCenter()
      center.requestAuthorizationWithOptions(
        UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
      ) { _, _ -> }
    }
  }
}

@Composable
internal actual fun rememberNotificationPermissionGranted(): Boolean? {
  var granted by remember { mutableStateOf<Boolean?>(null) }
  DisposableEffect(Unit) {
    refreshNotificationPermission { granted = it }
    val observer = NSNotificationCenter.defaultCenter.addObserverForName(
      name = UIApplicationDidBecomeActiveNotification,
      `object` = null,
      queue = NSOperationQueue.mainQueue,
    ) {
      refreshNotificationPermission { granted = it }
    }
    onDispose {
      NSNotificationCenter.defaultCenter.removeObserver(observer)
    }
  }
  return granted
}

@Composable
internal actual fun rememberOpenNotificationSettings(): (() -> Unit)? {
  return remember {
    {
      val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return@remember
      UIApplication.sharedApplication.openURL(url)
    }
  }
}

private fun refreshNotificationPermission(onResult: (Boolean) -> Unit) {
  val center = UNUserNotificationCenter.currentNotificationCenter()
  center.getNotificationSettingsWithCompletionHandler { settings ->
    val status = settings?.authorizationStatus
    onResult(
      status == UNAuthorizationStatusAuthorized || status == UNAuthorizationStatusProvisional,
    )
  }
}
