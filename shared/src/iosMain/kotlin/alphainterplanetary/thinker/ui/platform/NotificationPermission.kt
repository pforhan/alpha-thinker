package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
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
