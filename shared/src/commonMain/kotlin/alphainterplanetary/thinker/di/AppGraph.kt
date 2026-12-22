package alphainterplanetary.thinker.di

/**
 * Process-lifetime holder for the app DI graph.
 *
 * Kept outside Compose `remember` so long-running work owned by [AppComponent]
 * (notably [alphainterplanetary.thinker.tasks.TaskRunner]) is app-scoped rather
 * than composition-scoped. Platform entry points still pass a [PlatformContext];
 * the graph is created once per process.
 */
object AppGraph {
  private var component: AppComponent? = null

  fun get(platformContext: PlatformContext): AppComponent =
    component ?: createAppComponent(platformContext).also { component = it }
}
