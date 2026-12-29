package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable

internal actual val isMobilePlatform: Boolean = false

@Composable
internal actual fun rememberNotificationPermissionRequest(): (() -> Unit)? = null

@Composable
internal actual fun rememberNotificationPermissionGranted(): Boolean? = null

@Composable
internal actual fun rememberOpenNotificationSettings(): (() -> Unit)? = null
