package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext

actual fun provideTaskCompletionNotifier(platformContext: PlatformContext): TaskCompletionNotifier =
  NoOpTaskCompletionNotifier
