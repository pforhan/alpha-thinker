package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext

actual fun provideBackgroundTaskGuard(platformContext: PlatformContext): BackgroundTaskGuard =
  NoOpBackgroundTaskGuard
