package alphainterplanetary.thinker.di

import alphainterplanetary.thinker.activitylog.ActivityLogger
import alphainterplanetary.thinker.activitylog.GenerationMetrics
import alphainterplanetary.thinker.activitylog.RoomActivityLogger
import alphainterplanetary.thinker.activitylog.RoomGenerationMetrics
import alphainterplanetary.thinker.database.ActivityDatabase
import alphainterplanetary.thinker.database.Storage
import alphainterplanetary.thinker.database.getActivityDatabase
import alphainterplanetary.thinker.database.provideActivityDatabaseBuilder
import alphainterplanetary.thinker.database.provideStorage
import alphainterplanetary.thinker.downloads.KoogOllamaPullClient
import alphainterplanetary.thinker.downloads.ModelDownloader
import alphainterplanetary.thinker.downloads.OllamaPullClient
import alphainterplanetary.thinker.downloads.TaskBackedModelDownloader
import alphainterplanetary.thinker.engine.config.EngineRegistry
import alphainterplanetary.thinker.engine.core.PlanningEngineSelector
import alphainterplanetary.thinker.engine.model.KoogRemoteModelCatalog
import alphainterplanetary.thinker.engine.model.RemoteModelCatalog
import alphainterplanetary.thinker.engine.runtime.LoggingPlanningEngine
import alphainterplanetary.thinker.engine.runtime.dev.SlowDownPlanningEngine
import alphainterplanetary.thinker.export.ExportFileStore
import alphainterplanetary.thinker.export.PlatformExportActions
import alphainterplanetary.thinker.export.provideExportFileStore
import alphainterplanetary.thinker.export.providePlatformExportActions
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.repository.ExportRepository
import alphainterplanetary.thinker.repository.ProjectRepository
import alphainterplanetary.thinker.repository.ProjectWrites
import alphainterplanetary.thinker.repository.SettingsRepository
import alphainterplanetary.thinker.tasks.BackgroundTaskGuard
import alphainterplanetary.thinker.tasks.TaskCompletionNotifier
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.tasks.provideBackgroundTaskGuard
import alphainterplanetary.thinker.tasks.provideTaskCompletionNotifier
import alphainterplanetary.thinker.tools.ProjectSimulator
import alphainterplanetary.thinker.tools.SampleProjectGenerator
import alphainterplanetary.thinker.util.runBestEffort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.tatarka.inject.annotations.Component
import me.tatarka.inject.annotations.KmpComponentCreate
import me.tatarka.inject.annotations.Provides

@AppScope
@Component
abstract class AppComponent(@get:Provides val platformContext: PlatformContext) {
  abstract val projectRepository: ProjectRepository

  abstract val exportRepository: ExportRepository

  abstract val settingsRepository: SettingsRepository

  abstract val engineRepository: EngineRepository

  abstract val engineRegistry: EngineRegistry

  abstract val projectWrites: ProjectWrites

  abstract val sampleProjectGenerator: SampleProjectGenerator

  abstract val projectSimulator: ProjectSimulator

  abstract val engineSelector: PlanningEngineSelector

  abstract val remoteModelCatalog: RemoteModelCatalog

  abstract val taskRunner: TaskRunner

  abstract val generationMetrics: GenerationMetrics

  abstract val activityLogger: ActivityLogger

  abstract val ollamaPullClient: OllamaPullClient

  abstract val modelDownloader: ModelDownloader

  abstract val appScope: CoroutineScope

  @AppScope
  @Provides
  fun providesStorage(): Storage = provideStorage(platformContext)

  @AppScope
  @Provides
  fun providesExportFileStore(): ExportFileStore = provideExportFileStore(platformContext)

  @AppScope
  @Provides
  fun providesPlatformExportActions(): PlatformExportActions =
    providePlatformExportActions(platformContext)

  @AppScope
  @Provides
  fun providesActivityDatabase(): ActivityDatabase =
    getActivityDatabase(provideActivityDatabaseBuilder(platformContext))

  @AppScope
  @Provides
  fun providesAppCoroutineScope(): CoroutineScope =
    CoroutineScope(SupervisorJob() + Dispatchers.Default)

  @AppScope
  @Provides
  fun providesActivityLogger(
    database: ActivityDatabase,
    storage: Storage,
    scope: CoroutineScope,
  ): ActivityLogger = RoomActivityLogger(database, storage).also { logger ->
    // The startup sweep is the composition root's call, not the constructor's:
    // anything constructing a logger directly (tests) gets an inert one.
    scope.launch { runBestEffort { logger.runStartupSweep() } }
  }

  @AppScope
  @Provides
  fun providesBackgroundTaskGuard(): BackgroundTaskGuard =
    provideBackgroundTaskGuard(platformContext)

  @AppScope
  @Provides
  fun providesTaskCompletionNotifier(): TaskCompletionNotifier =
    provideTaskCompletionNotifier(platformContext)

  @AppScope
  @Provides
  fun providesGenerationMetrics(database: ActivityDatabase): GenerationMetrics =
    RoomGenerationMetrics(database)

  @AppScope
  @Provides
  fun providesTaskRunner(
    scope: CoroutineScope,
    activityLogger: ActivityLogger,
    backgroundTaskGuard: BackgroundTaskGuard,
    generationMetrics: GenerationMetrics,
    taskCompletionNotifier: TaskCompletionNotifier,
    settingsRepository: SettingsRepository,
  ): TaskRunner = TaskRunner(
    scope = scope,
    activityLogger = activityLogger,
    backgroundTaskGuard = backgroundTaskGuard,
    generationMetrics = generationMetrics,
    taskCompletionNotifier = taskCompletionNotifier,
    backgroundNotificationsEnabled = { settingsRepository.backgroundNotificationsEnabled.value },
  )

  @AppScope
  @Provides
  fun providesRemoteModelCatalog(): RemoteModelCatalog = KoogRemoteModelCatalog()

  @AppScope
  @Provides
  fun providesOllamaPullClient(): OllamaPullClient = KoogOllamaPullClient()

  @AppScope
  @Provides
  fun providesModelDownloadManager(
    taskRunner: TaskRunner,
    ollamaPullClient: OllamaPullClient,
    activityLogger: ActivityLogger,
    scope: CoroutineScope,
  ): ModelDownloader = TaskBackedModelDownloader(
    taskRunner = taskRunner,
    ollamaPullClient = ollamaPullClient,
    activityLogger = activityLogger,
    scope = scope,
  )

  @AppScope
  @Provides
  fun providesEngineSelector(
    registry: EngineRegistry,
    repository: EngineRepository,
    settingsRepository: SettingsRepository,
    activityLogger: ActivityLogger,
  ): PlanningEngineSelector = PlanningEngineSelector {
    SlowDownPlanningEngine(
      delegate = LoggingPlanningEngine(
        delegate = registry.getEngine(
          repository.selected.value,
        ),
        log = activityLogger,
      ),
      config = settingsRepository.engineDelay,
    )
  }
}

@KmpComponentCreate
expect fun createAppComponent(platformContext: PlatformContext): AppComponent
