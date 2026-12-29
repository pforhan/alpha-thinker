package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable

/** Whether this target runs on a mobile platform where notification permission applies. */
internal expect val isMobilePlatform: Boolean

/**
 * Returns an action that requests notification permission from the system, or null when this
 * platform has no runtime permission prompt.
 */
@Composable
internal expect fun rememberNotificationPermissionRequest(): (() -> Unit)?

/**
 * Current notification permission state: `true` when granted, `false` when not granted,
 * or `null` when this platform has no runtime notification permission.
 */
@Composable
internal expect fun rememberNotificationPermissionGranted(): Boolean?

/** Opens this app's system notification settings, or `null` when unsupported. */
@Composable
internal expect fun rememberOpenNotificationSettings(): (() -> Unit)?
