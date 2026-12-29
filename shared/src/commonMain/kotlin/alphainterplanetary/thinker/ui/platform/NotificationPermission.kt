package alphainterplanetary.thinker.ui.platform

import androidx.compose.runtime.Composable

/** Whether this target runs on a mobile platform where notification permission applies. */
internal expect val isMobilePlatform: Boolean

/**
 * Returns an action that requests notification permission from the system, or null when this
 * platform has no runtime permission prompt. The request is best-effort and may be a no-op
 * until the platform permission flow is implemented.
 */
@Composable
internal expect fun rememberNotificationPermissionRequest(): (() -> Unit)?
