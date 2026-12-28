package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext

/**
 * Posts a system notification when a long-running task completes.
 *
 * Best-effort and platform-dependent: Android/iOS may show a local
 * notification when the app is backgrounded; desktop/web no-op. Callers should
 * only notify for user-meaningful task completions (not routine cancellations).
 */
interface TaskCompletionNotifier {
  fun notifyTaskCompleted(kind: TaskKind, succeeded: Boolean, detail: String? = null) {}
}

object NoOpTaskCompletionNotifier : TaskCompletionNotifier

expect fun provideTaskCompletionNotifier(platformContext: PlatformContext): TaskCompletionNotifier
