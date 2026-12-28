package alphainterplanetary.thinker.database

import alphainterplanetary.thinker.di.PlatformContext
import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.EngineSelectionState
import alphainterplanetary.thinker.engine.core.CachedPhaseSummary
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.model.ExportArtifact
import alphainterplanetary.thinker.model.Project
import kotlinx.coroutines.flow.Flow

/** Which projects a list/read should include. */
enum class ProjectFilter {
  Active,
  Deleted,
  All,
}

/**
 * Well-known app-wide setting keys. The durable [storageKey] string is what's
 * persisted in the settings table, so renames are safe.
 */
enum class SettingsKey(val storageKey: String) {
  PhaseTheme("phase-theme"),
  SlowDownPlanningEngine("slow-down-planning-engine"),
  EngineTitleRecommendationDelay("engine-delay-recommend-title"),
  EngineQuestionGenerationDelay("engine-delay-question-generation"),
  EngineChatDelay("engine-delay-chat"),
  ActivityLoggerRetentionDays("activity-log-retention-days"),
  AnnouncedFailureActivityId("announced-failure-activity-id"),

  /**
   * The id of the project the simulator last created, so a later run
   * replaces it. A setting rather than a marker on the project, because the
   * thing being remembered is "which project this tool made", not a state of
   * the project — the same reasoning as [AnnouncedFailureActivityId].
   */
  SimulatedProjectId("simulated-project-id"),

  /** One-time hint shown in the project notes editor. */
  ProjectNotesHintDismissed("project-notes-hint-dismissed"),

  /** Whether the Engine sheet help has been dismissed. */
  EnginePickerHelpDismissed("engine-picker-help-dismissed"),

  /** Whether the first-LLM-engine manual chat hint has been dismissed. */
  ManualChatHintDismissed("manual-chat-hint-dismissed"),

  /** Whether to post system notifications when long-running tasks finish in the background. */
  BackgroundNotificationsEnabled("background-notifications-enabled"),
}

interface Storage {
  suspend fun saveProject(project: Project)
  suspend fun getProject(id: String): Project?
  suspend fun getAllProjects(filter: ProjectFilter = ProjectFilter.Active): List<Project>
  suspend fun hasDeletedProjects(): Boolean
  suspend fun deletedProjectCount(): Int
  suspend fun softDeleteProject(id: String, deletedAtEpochMs: Long)
  suspend fun softDeleteAllActive(deletedAtEpochMs: Long)
  suspend fun restoreSoftDeletedProject(id: String)
  suspend fun deleteProject(id: String)
  suspend fun deleteAllProjects()
  suspend fun saveQuestionOrder(projectId: String, order: List<String>)

  /** Reads an app-wide string setting by key, returning [default] when unset. */
  suspend fun getSetting(key: SettingsKey, default: String): String

  /** Persists an app-wide string setting by key. */
  suspend fun saveSetting(key: SettingsKey, value: String)

  /** All user-created engine instances. Code-defined built-ins are not rows. */
  suspend fun getEngineInstances(): List<EngineInstance>

  /** Inserts or replaces one engine instance, addressed by its id. */
  suspend fun upsertEngineInstance(instance: EngineInstance)

  /** Deletes the engine instance with [id], if it exists. */
  suspend fun deleteEngineInstance(id: String)

  /** The selection/usage state of every engine that has one. */
  suspend fun getEngineSelectionStates(): List<EngineSelectionState>

  /** Inserts or replaces one engine's selection state row, addressed by its ref. */
  suspend fun upsertEngineSelectionState(state: EngineSelectionState)

  /** Deletes the selection state row for [ref], if it exists. */
  suspend fun deleteEngineSelectionState(ref: EngineRef)

  /** Marks [ref] as the sole selected engine, clearing every other selection. */
  suspend fun setSelectedEngine(ref: EngineRef)

  suspend fun saveExportArtifact(artifact: ExportArtifact)
  suspend fun getExportArtifact(id: String): ExportArtifact?
  fun observeExportArtifacts(projectId: String): Flow<List<ExportArtifact>>
  suspend fun getExportArtifacts(projectId: String): List<ExportArtifact>
  suspend fun deleteExportArtifact(id: String)

  /** Persists a cached phase summary (intent-aware, input-fingerprint-keyed). */
  suspend fun saveCachedPhaseSummary(entry: CachedPhaseSummary)

  /**
   * Returns a cached summary matching the phase, intent, engine identity, and
   * summary input fingerprint, or null when no valid cache entry exists.
   */
  suspend fun getCachedPhaseSummary(
    projectId: String,
    phaseKey: String,
    intent: PhaseSummaryIntent,
    engineIdentity: String,
    inputFingerprint: String,
  ): CachedPhaseSummary?

  /** Deletes all cached summaries for [projectId]. */
  suspend fun deletePhaseSummaryCacheForProject(projectId: String)
}

/**
 * The app's [Storage] over the shared Room database. DI memoizes it under
 * `@AppScope`, so this builds the whole persistence stack exactly once.
 */
fun provideStorage(context: PlatformContext): Storage =
  RoomStorage(getRoomDatabase(provideDatabaseBuilder(context)))
