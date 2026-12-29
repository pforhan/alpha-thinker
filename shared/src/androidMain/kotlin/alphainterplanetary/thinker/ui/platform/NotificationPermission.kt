package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable

internal actual val isMobilePlatform: Boolean = true

@Composable
internal actual fun rememberNotificationPermissionRequest(): (() -> Unit)? = {
  // Permission request UX is wired in a follow-up task.
}
