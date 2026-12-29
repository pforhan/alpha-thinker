package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext

/**
 * Platform hook that lets the OS know user-initiated work is in flight.
 *
 * Best-effort only: Android can use a foreground service to survive
 * background/lock; iOS can use a background-task grace period; other targets
 * may no-op. This does not make work unstoppable - it only improves the odds,
 * while durable round outcomes/reconciliation handle interruption.
 */
interface BackgroundTaskGuard {
  fun onTaskStarted(label: String, projectId: String? = null): Any? = null
  fun onTaskFinished(token: Any?) {}
}

object NoOpBackgroundTaskGuard : BackgroundTaskGuard

expect fun provideBackgroundTaskGuard(platformContext: PlatformContext): BackgroundTaskGuard
