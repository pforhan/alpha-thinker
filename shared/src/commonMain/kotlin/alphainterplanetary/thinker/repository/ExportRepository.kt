package alphainterplanetary.thinker.repository

import alphainterplanetary.thinker.activitylog.ActivityLogger
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.database.Storage
import alphainterplanetary.thinker.di.AppScope
import alphainterplanetary.thinker.engine.core.PlanningEngineSelector
import alphainterplanetary.thinker.export.ExportFileStore
import alphainterplanetary.thinker.export.ManagedExportFile
import alphainterplanetary.thinker.export.ExportOpenCapability
import alphainterplanetary.thinker.export.ExportSnapshot
import alphainterplanetary.thinker.export.PlatformExportActions
import alphainterplanetary.thinker.export.ProjectExportRenderer
import alphainterplanetary.thinker.export.ProjectExportSummarizer
import alphainterplanetary.thinker.export.ProjectInterchange
import alphainterplanetary.thinker.export.gzipCompress
import alphainterplanetary.thinker.model.ExportArtifact
import alphainterplanetary.thinker.model.ExportConfig
import alphainterplanetary.thinker.model.ExportFormat
import alphainterplanetary.thinker.model.ExportStatus
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.util.now
import alphainterplanetary.thinker.util.randomUUID
import alphainterplanetary.thinker.util.runBestEffort
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import me.tatarka.inject.annotations.Inject

/** Result of a one-shot global/multi-project portable interchange export. */
data class GlobalInterchangeExport(
  val filename: String,
  /** Canonical managed-file ref (resolved via [ExportFileStore.resolve]). */
  val storageRef: String,
  val mimeType: String,
  val projectCount: Int,
)

/** A discovered automatic interchange backup file. */
data class AutoBackupFile(
  val ref: String,
  val filename: String,
  val createdAtEpochMs: Long,
  val sizeBytes: Long? = null,
)

@AppScope
class ExportRepository @Inject constructor(
  private val storage: Storage,
  private val engineSelector: PlanningEngineSelector,
  private val taskRunner: TaskRunner,
  private val activityLogger: ActivityLogger,
  private val platformExportActions: PlatformExportActions,
  private val exportFileStore: ExportFileStore,
  private val engineRepository: EngineRepository,
) {
  val supportsSave: Boolean get() = platformExportActions.supportsSave
  val supportsOpen: Boolean get() = platformExportActions.supportsOpen
  val supportsShare: Boolean get() = platformExportActions.supportsShare
  val saveActionLabel: String get() = platformExportActions.saveActionLabel

  private var autoBackupAttemptedThisSession: Boolean = false

  fun observeExports(projectId: String): Flow<List<ExportArtifact>> =
    storage.observeExportArtifacts(projectId)

  suspend fun getExports(projectId: String): List<ExportArtifact> =
    storage.getExportArtifacts(projectId)

  suspend fun getExport(id: String): ExportArtifact? =
    storage.getExportArtifact(id)

  /**
   * Reads rendered export bytes from the artifact's canonical managed file.
   * Returns failure if the artifact is missing, not completed, or its file is
   * unavailable, and records a visible error on the artifact in that case.
   */
  suspend fun readExportBytes(artifactId: String): Result<ByteArray> {
    val artifact = storage.getExportArtifact(artifactId)
      ?: return Result.failure(IllegalArgumentException("No export artifact with id $artifactId"))
    val ref = artifact.storageRef
    if (artifact.status != ExportStatus.Completed || ref == null) {
      return Result.failure(IllegalStateException("Export is not completed"))
    }
    val content = exportFileStore.readBytes(ref)
    return if (content != null) {
      Result.success(content)
    } else {
      val message = "Export file is missing or unreadable: ${exportFileStore.resolve(ref)}"
      markFileUnavailable(artifact, message)
      Result.failure(IllegalStateException(message))
    }
  }

  /**
   * Reads rendered export content as UTF-8 text (for document exports).
   */
  suspend fun readExportContent(artifactId: String): Result<String> =
    readExportBytes(artifactId).map { it.decodeToString() }

  /**
   * Deletes the artifact's managed file and DB record. File and DB are removed
   * best-effort; failures are surfaced rather than hidden.
   */
  suspend fun deleteExport(id: String): Result<Unit> {
    val artifact = storage.getExportArtifact(id)
      ?: return Result.failure(IllegalArgumentException("No export artifact with id $id"))
    val errors = mutableListOf<String>()
    artifact.storageRef?.let { ref ->
      val deleted = exportFileStore.delete(ref)
      if (!deleted) errors += "Failed to delete export file: ${exportFileStore.resolve(ref)}"
    }
    runCatching { storage.deleteExportArtifact(id) }
      .onFailure { errors += "Failed to delete export record: ${it.message ?: it}" }
    return if (errors.isEmpty()) Result.success(Unit)
    else Result.failure(IllegalStateException(errors.joinToString("; ")))
  }

  /**
   * Persists a [ExportStatus.Pending] artifact and enqueues generation as a task.
   * The task renders to a canonical managed file and transitions the artifact to
   * [ExportStatus.Completed] with [ExportArtifact.storageRef], or to
   * [ExportStatus.Failed] on error/cancellation. Completed artifacts are never
   * overwritten by a failure. Each call creates a new artifact+file (history).
   */
  suspend fun generateExport(projectId: String, config: ExportConfig): ExportArtifact {
    val project = storage.getProject(projectId)
      ?: throw IllegalArgumentException("No project with id $projectId")
    val artifact = pendingArtifact(project, config)
    storage.saveExportArtifact(artifact)

    taskRunner.enqueue(
      projectId = projectId,
      kind = TaskKind.Export,
      projectName = project.title.ifBlank { null },
    ) { taskId ->
      runExportTask(taskId, artifact.id, projectId, artifact.config)
    }
    return artifact
  }

  /**
   * Saves/copies a completed export to a user-chosen or platform destination.
   * Returns the destination ref/path/URI on success, or null if
   * cancelled/unavailable. The canonical internal [ExportArtifact.storageRef] is
   * never changed by this operation.
   */
  suspend fun saveExport(artifactId: String): String? =
    withCompletedContent(artifactId) { artifact, path, content ->
      platformExportActions.save(artifact.filename, artifact.format.mimeType, path, content)
    }

  /** Shares or opens a completed export via platform-native mechanisms. */
  suspend fun shareExport(artifactId: String): Boolean =
    withCompletedContent(artifactId) { artifact, path, content ->
      platformExportActions.share(artifact.filename, artifact.format.mimeType, path, content)
    } ?: false

  /** Opens a completed export in a viewer/default handler when supported. */
  suspend fun openExport(artifactId: String): Boolean =
    withCompletedContent(artifactId) { artifact, path, content ->
      platformExportActions.open(artifact.filename, artifact.format.mimeType, path, content)
    } ?: false

  /**
   * Returns how [openExport] can be handled for a completed export (viewer
   * availability and, when known, the handler label/count). Returns
   * [ExportOpenCapability.Unavailable] for missing or non-completed artifacts.
   */
  suspend fun openCapabilityForExport(artifactId: String): ExportOpenCapability {
    val artifact = storage.getExportArtifact(artifactId) ?: return ExportOpenCapability.Unavailable
    val ref = artifact.storageRef ?: return ExportOpenCapability.Unavailable
    if (artifact.status != ExportStatus.Completed) return ExportOpenCapability.Unavailable
    return platformExportActions.openCapability(
      filename = artifact.filename,
      mimeType = artifact.format.mimeType,
      internalPath = exportFileStore.resolve(ref),
    )
  }

  /**
   * Returns the resolved absolute path for a completed export's canonical file,
   * or null if the artifact is missing/not completed/unavailable.
   */
  suspend fun exportFilePath(artifactId: String): String? {
    val artifact = storage.getExportArtifact(artifactId) ?: return null
    val ref = artifact.storageRef ?: return null
    if (artifact.status != ExportStatus.Completed) return null
    return exportFileStore.resolve(ref)
  }

  private suspend fun <T> withCompletedContent(
    artifactId: String,
    block: suspend (ExportArtifact, String, ByteArray) -> T,
  ): T? {
    val artifact = storage.getExportArtifact(artifactId) ?: return null
    val ref = artifact.storageRef ?: return null
    val content = readExportBytes(artifactId).getOrNull() ?: return null
    return block(artifact, exportFileStore.resolve(ref), content)
  }

  private suspend fun markFileUnavailable(artifact: ExportArtifact, message: String) {
    // Keep state honest/visible: a completed record whose file is missing is failed.
    if (artifact.status == ExportStatus.Completed) {
      storage.saveExportArtifact(
        artifact.copy(
          status = ExportStatus.Failed,
          error = message,
          storageRef = artifact.storageRef,
          completedAt = now(),
        )
      )
    }
  }

  private suspend fun pendingArtifact(project: Project, config: ExportConfig): ExportArtifact {
    val resolved = config.snapshotFor(project)
    val filename = uniqueFilename(project.id, exportFilename(resolved))
    val createdAt = now()
    val id = randomUUID()
    return ExportArtifact(
      id = id,
      projectId = project.id,
      createdAt = createdAt,
      filename = filename,
      format = resolved.format,
      config = resolved,
      status = ExportStatus.Pending,
    )
  }

  private suspend fun uniqueFilename(projectId: String, filename: String): String {
    val existing = storage.getExportArtifacts(projectId).map { it.filename }.toSet()
    if (filename !in existing) return filename
    val base = filename.substringBeforeLast('.', filename)
    val ext = filename.substringAfterLast('.', "")
    var i = 2
    while (true) {
      val candidate = if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext"
      if (candidate !in existing) return candidate
      i++
    }
  }

  private fun ExportConfig.snapshotFor(project: Project): ExportConfig {
    val baseName = outputName.ifBlank { project.title.ifBlank { project.synopsis } }
      .ifBlank { "export" }
    return copy(outputName = sanitizeExportName(baseName))
  }

  private suspend fun runExportTask(
    taskId: String,
    artifactId: String,
    projectId: String,
    config: ExportConfig,
  ) {
    val log = activityLogger.context(
      activityId = taskId,
      topic = LogTopic.Export,
      source = LogSource.App,
      projectId = projectId,
    )
    var writtenPath: String? = null
    try {
      val current = storage.getExportArtifact(artifactId) ?: return
      if (current.status == ExportStatus.Completed) return
      storage.saveExportArtifact(current.copy(status = ExportStatus.Generating, error = null))
      taskRunner.setProgress(taskId, 0.05f)
      val maybeSummarized = if (current.config.includeSummaries) " (summarized)" else ""
      log.append("Generating export: ${current.filename}$maybeSummarized")

      val project = storage.getProject(projectId)
        ?: throw IllegalStateException("Project $projectId no longer exists")

      // Build canonical snapshot in-memory for this revision.
      val snapshot = ExportSnapshot.from(project)
      taskRunner.setProgress(taskId, 0.15f)

      val bytes = if (current.format == ExportFormat.Interchange) {
        taskRunner.setProgress(taskId, 0.5f)
        log.append("Encoding portable interchange")
        val envelope = ProjectInterchange.envelopeOf(snapshot)
        val json = ProjectInterchange.encode(envelope)
        taskRunner.setProgress(taskId, 0.85f)
        gzipCompress(json.encodeToByteArray())
      } else {
        val summaries = if (config.includeSummaries) {
          taskRunner.setProgress(taskId, 0.2f)
          log.append("Summarizing phases for export")
          ProjectExportSummarizer.summarizePhases(
            project = project,
            engine = engineSelector.selectedEngine(),
            activityId = taskId,
            storage = storage,
            engineIdentity = engineRepository.selectedConfiguredIdentity,
          ).also { taskRunner.setProgress(taskId, 0.7f) }
        } else {
          emptyMap()
        }

        taskRunner.setProgress(taskId, 0.85f)
        ProjectExportRenderer(config).render(snapshot, phaseSummaries = summaries)
          .encodeToByteArray()
      }

      val ref = exportFileStore.filenameFor(artifactId, current.format.extension)
      exportFileStore.writeBytes(ref, bytes).getOrElse { throw it }
      writtenPath = ref

      val completed = (storage.getExportArtifact(artifactId) ?: current).copy(
        status = ExportStatus.Completed,
        storageRef = ref,
        error = null,
        completedAt = now(),
      )
      runCatching { storage.saveExportArtifact(completed) }.getOrElse { dbError ->
        // DB failed after file was written: best-effort cleanup, but surface failure.
        exportFileStore.delete(ref)
        throw IllegalStateException(
          "Export file written but metadata save failed: ${dbError.message ?: dbError}",
          dbError,
        )
      }
      writtenPath = null
      taskRunner.setProgress(taskId, 1f)
      log.append("Export saved: ${completed.filename}")
      taskRunner.reportCompletionMessage(
        taskId,
        "Export ready for ${project.title.ifBlank { "your project" }} (${completed.filename}).",
      )
    } catch (e: CancellationException) {
      writtenPath?.let { exportFileStore.delete(it) }
      markFailedUnlessCompleted(artifactId, "Cancelled")
      throw e
    } catch (e: Exception) {
      // If file was written but we failed before marking completed, remove orphan file.
      writtenPath?.let { exportFileStore.delete(it) }
      markFailedUnlessCompleted(artifactId, e.message ?: e.toString())
      throw e
    }
  }

  /**
   * Generates a single compressed portable interchange file containing [projectIds]
   * as a multi-project envelope. Produces snapshots without creating per-project
   * export library artifacts. The resulting managed file is written for immediate
   * save/share and is not tracked as an [ExportArtifact].
   */
  suspend fun generateGlobalInterchangeExport(
    projectIds: List<String>,
    outputName: String = "projects-export",
  ): Result<GlobalInterchangeExport> = runCatching {
    require(projectIds.isNotEmpty()) { "Select at least one project to export" }
    val projects = projectIds.map { id ->
      storage.getProject(id) ?: throw IllegalArgumentException("No project with id $id")
    }
    val snapshots = projects.map { ExportSnapshot.from(it) }
    val envelope = ProjectInterchange.envelopeOf(snapshots)
    val bytes = gzipCompress(ProjectInterchange.encode(envelope).encodeToByteArray())

    val safeName = sanitizeExportName(outputName.ifBlank { "projects-export" })
    val filename = "$safeName.thinker"
    // Reuse a single managed file to avoid accumulating orphaned global exports.
    val ref = exportFileStore.filenameFor(GLOBAL_INTERCHANGE_FILE_ID, "thinker")
    exportFileStore.writeBytes(ref, bytes).getOrElse { throw it }

    GlobalInterchangeExport(
      filename = filename,
      storageRef = ref,
      mimeType = ExportFormat.Interchange.mimeType,
      projectCount = projects.size,
    )
  }

  suspend fun listAutoBackups(): List<AutoBackupFile> {
    return exportFileStore.listFiles()
      .mapNotNull { file -> parseAutoBackupFile(file) }
      .sortedByDescending { it.createdAtEpochMs }
  }

  /**
   * Creates an automatic global interchange backup when needed.
   *
   * Backup recency is derived from backup file naming/metadata (no DB rows).
   * Returns the created backup, or null when skipped (no projects, already backed
   * up recently this session/day, or another run won the session guard).
   */
  suspend fun maybeCreateAutomaticBackup(): Result<AutoBackupFile?> = runCatching {
    if (autoBackupAttemptedThisSession) return@runCatching null

    val projects = storage.getAllProjects()
    if (projects.isEmpty()) return@runCatching null

    val latest = listAutoBackups().firstOrNull()
    val nowMs = now().toEpochMilliseconds()
    if (latest != null && nowMs - latest.createdAtEpochMs < AUTO_BACKUP_MIN_INTERVAL_MS) {
      autoBackupAttemptedThisSession = true
      return@runCatching null
    }

    autoBackupAttemptedThisSession = true

    val ref = autoBackupRefFor(nowMs)
    val snapshots = projects.map { ExportSnapshot.from(it) }
    val envelope = ProjectInterchange.envelopeOf(snapshots)
    val bytes = gzipCompress(ProjectInterchange.encode(envelope).encodeToByteArray())
    exportFileStore.writeBytes(ref, bytes).getOrElse { throw it }

    pruneAutoBackups(keep = AUTO_BACKUP_KEEP_COUNT)

    val file = exportFileStore.listFiles().firstOrNull { it.ref == ref }
    parseAutoBackupFile(
      file ?: alphainterplanetary.thinker.export.ManagedExportFile(
        ref = ref,
        name = ref,
        lastModifiedEpochMs = nowMs,
        sizeBytes = bytes.size.toLong(),
      )
    )
  }

  suspend fun pruneAutoBackups(keep: Int = AUTO_BACKUP_KEEP_COUNT) {
    val backups = listAutoBackups()
    backups.drop(keep).forEach { old ->
      runBestEffort { exportFileStore.delete(old.ref) }
    }
  }

  /** Reads bytes for a non-artifact managed export ref (e.g. global interchange). */
  suspend fun readManagedBytes(ref: String): Result<ByteArray> {
    val bytes = exportFileStore.readBytes(ref)
    return if (bytes != null) Result.success(bytes)
    else Result.failure(
      IllegalStateException(
        "Export file is missing or unreadable: ${
          exportFileStore.resolve(
            ref
          )
        }"
      )
    )
  }

  /** Resolves a managed export ref to an absolute path/location. */
  fun resolveManagedPath(ref: String): String = exportFileStore.resolve(ref)

  /** Deletes a non-artifact managed export ref (best-effort). */
  suspend fun deleteManaged(ref: String): Boolean = exportFileStore.delete(ref)

  /** Saves/copies a managed (non-artifact) export via platform actions. */
  suspend fun saveManagedExport(filename: String, mimeType: String, ref: String): String? {
    val bytes = readManagedBytes(ref).getOrNull() ?: return null
    return platformExportActions.save(filename, mimeType, exportFileStore.resolve(ref), bytes)
  }

  /** Shares a managed (non-artifact) export via platform actions. */
  suspend fun shareManagedExport(filename: String, mimeType: String, ref: String): Boolean {
    val bytes = readManagedBytes(ref).getOrNull() ?: return false
    return platformExportActions.share(filename, mimeType, exportFileStore.resolve(ref), bytes)
  }

  /** Opens a managed (non-artifact) export via platform actions. */
  suspend fun openManagedExport(filename: String, mimeType: String, ref: String): Boolean {
    val bytes = readManagedBytes(ref).getOrNull() ?: return false
    return platformExportActions.open(filename, mimeType, exportFileStore.resolve(ref), bytes)
  }

  private suspend fun markFailedUnlessCompleted(artifactId: String, message: String) {
    val current = storage.getExportArtifact(artifactId) ?: return
    if (current.status == ExportStatus.Completed) return
    storage.saveExportArtifact(
      current.copy(
        status = ExportStatus.Failed,
        error = message,
        storageRef = null,
        completedAt = now(),
      )
    )
  }
}

private fun exportFilename(config: ExportConfig): String =
  "${config.outputName}.${config.format.extension}"

private const val GLOBAL_INTERCHANGE_FILE_ID = "global-interchange"
private const val AUTO_BACKUP_PREFIX = "autobackup-"
private const val AUTO_BACKUP_EXTENSION = "thinker"
private const val AUTO_BACKUP_KEEP_COUNT = 10
private const val AUTO_BACKUP_MIN_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L

private fun autoBackupRefFor(epochMs: Long): String =
  "$AUTO_BACKUP_PREFIX$epochMs.$AUTO_BACKUP_EXTENSION"

internal fun parseAutoBackupFile(file: ManagedExportFile): AutoBackupFile? {
  val name = file.name
  if (!name.startsWith(AUTO_BACKUP_PREFIX) || !name.endsWith(".$AUTO_BACKUP_EXTENSION")) return null
  val ts = name
    .removePrefix(AUTO_BACKUP_PREFIX)
    .removeSuffix(".$AUTO_BACKUP_EXTENSION")
    .toLongOrNull()
    ?: return null
  val createdAt = ts.takeIf { it > 0L } ?: (file.lastModifiedEpochMs ?: return null)
  return AutoBackupFile(
    ref = file.ref,
    filename = name,
    createdAtEpochMs = createdAt,
    sizeBytes = file.sizeBytes,
  )
}

private fun sanitizeExportName(name: String): String {
  val cleaned = name
    .trim()
    .replace(Regex("[^A-Za-z0-9._ -]+"), "_")
    .replace(Regex("\\s+"), " ")
    .trim(' ', '.', '_')
    .take(80)
  return cleaned.ifBlank { "export" }
}
