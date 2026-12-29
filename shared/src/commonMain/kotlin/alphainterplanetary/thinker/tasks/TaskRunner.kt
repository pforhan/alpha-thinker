package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.activitylog.ActivityLogger
import alphainterplanetary.thinker.activitylog.GenerationMetric
import alphainterplanetary.thinker.activitylog.GenerationMetricOutcome
import alphainterplanetary.thinker.activitylog.GenerationMetrics
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.util.now
import alphainterplanetary.thinker.util.randomUUID
import alphainterplanetary.thinker.util.runBestEffort
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * App-scoped executor for long-running generation work. [enqueue] wraps a
 * suspend [body] and transitions it through `Queued -> Running ->
 * Succeeded | Failed`, publishing every change on the observable [tasks] flow
 * so the UI can reload the affected project and surface progress. One instance
 * owns the injected, app-lifetime [scope]; bodies are cancellable like any
 * launched coroutine.
 *
 * Bodies are scheduled by **resource group** ([ConcurrencyGroup], defaulting to the
 * task's [TaskKind.group]): engine work serializes (limit 1, FIFO among tasks
 * already at the gate), while remote groups run with bounded parallelism.
 * Grouping is a scheduling policy, not a fixed property of a run.
 *
 * Ordering between tasks is a property of *enqueue order*, not of grouping: a
 * title recommendation and the initial batch both land in the serial engine
 * group, so the recommendation is enqueued first and normally lands first. That
 * is a convention, not a dependency the runner enforces — the recommendation and
 * the batch that reads the title are launched as independent coroutines, so on a
 * multi-threaded dispatcher either can reach the gate first. A body that must
 * observe another task's output has to say so (wait on it, or fold the work into
 * its own body) rather than rely on enqueue order.
 *
 * On top of the group limit, tasks for the **same project never run
 * concurrently**: task bodies re-read and re-persist the whole `Project`
 * aggregate, so two writers for one project would clobber each other's write.
 * Parallelism is safe across projects; within one project every task rewrites
 * the whole `Project` aggregate, so they stay serialized.
 *
 * When an [ActivityLogger] is injected, each lifecycle transition is appended as
 * an immutable [LogEntry] via a [LogContext] scoped to the task's [activityId]
 * (`TaskRun` category, `TaskRunner` source, the task's project): a "started:"
 * row when the body begins and a terminal
 * `succeeded`/`failed: <msg>`/`cancelled` row when it resolves. Appends happen
 * synchronously inside the task coroutine, so a task's log rows are always in
 * transition order and no extra coroutines are kept alive. The body receives
 * its [taskId] so it can pass it to engine calls as `activityId`, joining the
 * `LoggingPlanningEngine` detail rows to the same activity.
 */
class TaskRunner(
  private val scope: CoroutineScope,
  private val activityLogger: ActivityLogger? = null,
  private val backgroundTaskGuard: BackgroundTaskGuard = NoOpBackgroundTaskGuard,
  private val generationMetrics: GenerationMetrics? = null,
  private val taskCompletionNotifier: TaskCompletionNotifier = NoOpTaskCompletionNotifier,
  private val backgroundNotificationsEnabled: () -> Boolean = { true },
) {
  private val _tasks = MutableStateFlow<List<GenerationTask>>(emptyList())

  /** Per-resource concurrency gate; see [ConcurrencyGroup]. */
  private val groupGates: Map<ConcurrencyGroup, Gate> =
    ConcurrencyGroup.entries.associateWith { Gate(it.concurrency) }

  /** Guards the [projectGuards] map so lookups are safe on any dispatcher. */
  private val projectGuardsLock = Mutex()

  /** Serializes bodies that touch the same project (they rewrite the whole aggregate). */
  private val projectGuards = mutableMapOf<String, Mutex>()

  private val activeGuardCountLock = Mutex()
  private var activeGuardCount: Int = 0
  private var guardToken: Any? = null

  /** Live tasks in insertion order; [GenerationTask.status] is the read model. */
  val tasks: StateFlow<List<GenerationTask>> = _tasks.asStateFlow()

  /**
   * The coroutine each task id runs in, kept so [cancel] can reach work that is
   * still queued or in flight. Entries are left behind like the tasks they
   * belong to; cancelling a finished job is a no-op.
   */
  private val jobs = MutableStateFlow<Map<String, Job>>(emptyMap())

  /**
   * Cancels [taskId]'s coroutine; a no-op when it already finished.
   *
   * A task that never started has no body to observe the cancellation, so its
   * row is marked here and its activity is closed. A running task reports
   * itself from the body's cancellation handler, which also closes its activity
   * log; logging here for running tasks would duplicate that terminal row.
   */
  fun cancel(taskId: String) {
    jobs.value[taskId]?.cancel()
    val current = _tasks.value.firstOrNull { it.id == taskId } ?: return
    if (current.isFinished) return
    // A queued task has no running body to close its activity; log here so the
    // Activity Log records the cancellation even if the job never reaches its
    // terminal handler. Running tasks are closed by the body/job handlers.
    if (current.status == TaskStatus.Queued) {
      val finishedAt = now()
      _tasks.update { list ->
        list.replace(list.first { it.id == taskId }.asFailed(finishedAt, "Task cancelled"))
      }
      scope.launch {
        activityLogger?.append(
          alphainterplanetary.thinker.activitylog.LogEntry(
            projectId = current.projectId,
            activityId = taskId,
            topic = LogTopic.TaskRun,
            source = LogSource.TaskRunner,
            step = alphainterplanetary.thinker.activitylog.LogStep.Cancelled,
            log = "cancelled",
            timestamp = finishedAt,
          ),
        )
      }
    }
  }

  /** Cancels every queued or running task for [projectId]. */
  fun cancelForProject(projectId: String) {
    _tasks.value
      .filter { it.projectId == projectId && !it.isFinished }
      .forEach { cancel(it.id) }
  }

  /** Live tasks for one project, in insertion order. */
  fun tasksFor(projectId: String): Flow<List<GenerationTask>> =
    _tasks.map { list -> list.filter { it.projectId == projectId } }

  /**
   * Enqueues [body] as a [kind] generation task for [projectId], returning the
   * task immediately (still [TaskStatus.Queued]); the body runs later on the
   * injected scope. [body] receives the task's id so it can thread it into
   * engine calls as `activityId`. [group] selects the concurrency pool,
   * defaulting to the kind's [TaskKind.group]; pass an explicit group when the
   * body competes for a different resource (e.g. a remote HTTP lookup).
   */
  fun enqueue(
    projectId: String,
    kind: TaskKind,
    group: ConcurrencyGroup = kind.group,
    engineId: String? = null,
    modelId: String? = null,
    promptChars: Int? = null,
    contextChars: Int? = null,
    contextQuestionCount: Int? = null,
    projectName: String? = null,
    body: suspend (taskId: String) -> Unit,
  ): GenerationTask {
    val task = newTask(
      projectId = projectId,
      kind = kind,
      group = group,
      engineId = engineId,
      modelId = modelId,
      promptChars = promptChars,
      contextChars = contextChars,
      contextQuestionCount = contextQuestionCount,
      projectName = projectName,
    )
    return launchTask(task) { body(it) }
  }

  fun reportResponseSize(taskId: String, responseChars: Int?) {
    _tasks.update { list ->
      list.map { if (it.id == taskId) it.copy(responseChars = responseChars) else it }
    }
  }

  fun reportCompletionMessage(taskId: String, message: String?) {
    _tasks.update { list ->
      list.map { if (it.id == taskId) it.copy(completionMessage = message) else it }
    }
  }

  fun reportProjectName(taskId: String, projectName: String?) {
    _tasks.update { list ->
      list.map { if (it.id == taskId) it.copy(projectName = projectName) else it }
    }
  }

  fun reportMetricHint(
    taskId: String,
    promptChars: Int? = null,
    contextChars: Int? = null,
    contextQuestionCount: Int? = null,
  ) {
    _tasks.update { list ->
      list.map {
        if (it.id == taskId) {
          it.copy(
            promptChars = promptChars ?: it.promptChars,
            contextChars = contextChars ?: it.contextChars,
            contextQuestionCount = contextQuestionCount ?: it.contextQuestionCount,
          )
        } else {
          it
        }
      }
    }
  }

  private fun newTask(
    projectId: String,
    kind: TaskKind,
    group: ConcurrencyGroup,
    engineId: String? = null,
    modelId: String? = null,
    promptChars: Int? = null,
    contextChars: Int? = null,
    contextQuestionCount: Int? = null,
    projectName: String? = null,
  ): GenerationTask =
    GenerationTask(
      id = randomUUID(),
      projectId = projectId,
      kind = kind,
      group = group,
      status = TaskStatus.Queued,
      createdAt = now(),
      engineId = engineId,
      modelId = modelId,
      promptChars = promptChars,
      contextChars = contextChars,
      contextQuestionCount = contextQuestionCount,
      projectName = projectName,
    )

  private suspend fun projectGuard(projectId: String): Mutex {
    projectGuardsLock.withLock {
      return projectGuards.getOrPut(projectId) { Mutex() }
    }
  }

  private suspend fun beginBackgroundGuard(label: String, projectId: String? = null) {
    activeGuardCountLock.withLock {
      if (activeGuardCount == 0) {
        guardToken = runCatching { backgroundTaskGuard.onTaskStarted(label, projectId) }.getOrNull()
      }
      activeGuardCount++
    }
  }

  private suspend fun endBackgroundGuard() {
    activeGuardCountLock.withLock {
      activeGuardCount = (activeGuardCount - 1).coerceAtLeast(0)
      if (activeGuardCount == 0) {
        val token = guardToken
        guardToken = null
        runBestEffort { backgroundTaskGuard.onTaskFinished(token) }
      }
    }
  }

  private fun launchTask(
    task: GenerationTask,
    produce: suspend (taskId: String) -> Unit,
  ): GenerationTask {
    _tasks.update { it + task }
    val logContext = activityLogger?.context(
      activityId = task.id,
      topic = LogTopic.TaskRun,
      source = LogSource.TaskRunner,
      projectId = task.projectId,
    )
    val job = scope.launch {
      try {
        val guard = projectGuard(task.projectId)
        val groupGate = groupGates.getValue(task.group)
        guard.withLock {
          groupGate.withLock {
            val startedAt = now()
            // Start from the current row, not the enqueue-time snapshot: metadata
            // (e.g. a download's model) may have been set while the task queued.
            _tasks.update { list ->
              list.replace(
                list.first { it.id == task.id }.copy(
                  status = TaskStatus.Running,
                  startedAt = startedAt,
                ),
              )
            }
            val currentTask = _tasks.value.first { it.id == task.id }
            logContext?.started(taskStartLabel(currentTask.kind, currentTask.modelId))
            beginBackgroundGuard(taskStartLabel(currentTask.kind, currentTask.modelId), currentTask.projectId)
            try {
              var cancelled = false
              var failure: String? = null
              try {
                // Installed for the body only — and only once both locks are held,
                // which is exactly the window [await] refuses to suspend in.
                withContext(TaskBodyContext(projectId = task.projectId, group = task.group)) {
                  produce(task.id)
                }
              } catch (e: CancellationException) {
                cancelled = true
              } catch (e: Exception) {
                failure = e.message ?: e.toString()
              }
              val finishedAt = now()
              val terminal: (GenerationTask) -> GenerationTask = when {
                cancelled -> { t -> t.asFailed(finishedAt, "Task cancelled") }
                failure != null -> { t -> t.asFailed(finishedAt, failure) }
                else -> { t -> t.asSucceeded(finishedAt) }
              }
              // The body may have streamed progress via [setProgress]; the durable
              // log keeps just the terminal row (transient ticks are UI-only).
              // Terminal logging must outlive cancellation: the Room DAO is a cancellable
              // suspend point and would drop the row if the coroutine is already cancelled.
              withContext(NonCancellable) {
                when {
                  cancelled -> logContext?.closeCancelled()
                  failure != null -> logContext?.closeFailed(failure)
                  else -> logContext?.closeSucceeded()
                }
                val completedTask = _tasks.value.firstOrNull { it.id == task.id } ?: currentTask
                generationMetrics?.record(
                  GenerationMetric(
                    taskKind = completedTask.kind,
                    engineId = completedTask.engineId,
                    modelId = completedTask.modelId,
                    outcome = when {
                      cancelled -> GenerationMetricOutcome.Cancelled
                      failure != null -> GenerationMetricOutcome.Failed
                      else -> GenerationMetricOutcome.Succeeded
                    },
                    durationMs = (finishedAt - startedAt).inWholeMilliseconds.coerceAtLeast(0),
                    promptChars = completedTask.promptChars,
                    contextChars = completedTask.contextChars,
                    responseChars = completedTask.responseChars,
                    contextQuestionCount = completedTask.contextQuestionCount,
                    timestamp = finishedAt,
                  )
                )
                // Fold any progress/error published via [setProgress] into the terminal
                // state instead of clobbering it with a stale local read.
                _tasks.update { list -> list.replace(terminal(list.first { it.id == task.id })) }
                val finishedTask = _tasks.value.firstOrNull { it.id == task.id } ?: completedTask
                if (!cancelled && backgroundNotificationsEnabled()) {
                  taskCompletionNotifier.notifyTaskCompleted(finishedTask)
                }
              }
            } finally {
              withContext(NonCancellable) { endBackgroundGuard() }
            }
          }
        }
      } catch (e: CancellationException) {
        // Cancelled before the body could mark the row itself (e.g. while waiting
        // for a lock/gate, or by an external cancel racing the inner handler).
        val current = _tasks.value.firstOrNull { it.id == task.id }
        val alreadyCancelled =
          current?.status == TaskStatus.Failed && current.error == "Task cancelled"
        if (!alreadyCancelled) {
          withContext(NonCancellable) {
            val finishedAt = now()
            logContext?.closeCancelled()
            _tasks.update { list ->
              list.replace(
                list.first { it.id == task.id }.asFailed(finishedAt, "Task cancelled"),
              )
            }
          }
        }
      }
    }
    jobs.update { it + (task.id to job) }
    return task
  }

  /**
   * Suspends until [taskId] finishes, returning the finished task — or throwing
   * [TaskFailed] carrying its failure. The counterpart to [enqueue]'s
   * fire-and-forget return: [enqueue] hands the body to the runner's scope, so
   * nothing a task produces exists yet when it returns, and a caller that needs
   * one generation to land before it starts the next had no way to say so.
   *
   * Failures are raised rather than returned so a caller cannot accidentally
   * read a failed task's output as a result — a task that failed has none, and
   * the storage it left behind is the failure's, not a partial success.
   *
   * Cancellation of the *awaiting* coroutine is not a task failure: it throws
   * [kotlinx.coroutines.CancellationException] out of the suspension without
   * touching the task, which keeps running. A task cancelled in its own right
   * lands [TaskStatus.Failed] like any other failure, so it surfaces as
   * [TaskFailed] carrying the runner's "Task cancelled" message.
   *
   * **Not callable from inside a task body for the same project.** A body runs
   * while holding that project's mutex (see [launchTask]), and every task for
   * the project needs it, so awaiting there would wait on a task that can never
   * reach its gate. Sequence from outside the runner, as the UI does.
   */
  @Throws(TaskFailed::class, CancellationException::class)
  suspend fun await(taskId: String): GenerationTask {
    // Checked against the current value rather than by suspending on the flow,
    // so an unknown id fails here instead of hanging on one that will never
    // carry it.
    val task = tasks.value.firstOrNull { it.id == taskId }
      ?: throw IllegalArgumentException("No task with id $taskId")
    checkAwaitIsReachable(task)
    val finished = tasks.first { list -> list.any { it.id == taskId && it.isFinished } }
      .single { it.id == taskId }
    if (finished.status == TaskStatus.Failed) {
      throw TaskFailed(finished)
    }
    return finished
  }

  /**
   * Fails fast when this coroutine is itself running as a task body that would
   * have to release its own lock before [task] could start — the deadlock the
   * KDoc on [await] describes, caught at the call instead of as a hang.
   *
   * The check is context-based rather than a flag on the runner, so it holds
   * across suspensions and dispatcher hops: [TaskBodyContext] is installed
   * around the body (see [launchTask]) and travels with the coroutine
   * everywhere it goes.
   *
   * Only an *unfinished* target deadlocks, and the two locks fail differently:
   * the project mutex serializes every task for a project regardless of group,
   * while a group's gate serializes only tasks in that group. So awaiting a
   * finished task is always safe, awaiting a task in a different group is
   * always safe, and awaiting a live task is safe exactly when neither lock
   * would be contended.
   */
  private suspend fun checkAwaitIsReachable(task: GenerationTask) {
    if (task.isFinished) return
    val body = coroutineContext[TaskBodyContext] ?: return
    val sameProject = task.projectId == body.projectId
    val sameGate = task.group == body.group
    if (!sameProject && !sameGate) return
    val held = if (sameProject) {
      "the project mutex for ${task.projectId}"
    } else {
      "the ${task.group} gate, which admits one task at a time"
    }
    throw IllegalStateException(
      "await(${task.id}) would deadlock: this coroutine is a ${body.group} task body " +
        "for project ${body.projectId} and is holding $held, which the awaited task " +
        "needs before it can start. Await from outside a task body.",
    )
  }

  /** Reports streaming progress (0..1) for a running task, e.g. a synthesis. */
  fun setProgress(taskId: String, progress: Float) {
    _tasks.update { list ->
      list.map { task -> if (task.id == taskId) task.copy(progress = progress) else task }
    }
  }

  /** Updates download-specific identity metadata for a task. */
  fun setDownloadMetadata(
    taskId: String,
    modelId: String? = null,
    source: String? = null,
    downloadId: String? = null,
  ) {
    _tasks.update { list ->
      list.map { task ->
        if (task.id == taskId) {
          task.copy(
            modelId = modelId ?: task.modelId,
            source = source ?: task.source,
            downloadId = downloadId ?: task.downloadId,
          )
        } else {
          task
        }
      }
    }
  }

  /** Updates download progress and metadata (bytes/throughput) for a running task. */
  fun setDownloadProgress(
    taskId: String,
    bytesDone: Long,
    bytesTotal: Long? = null,
    throughputBps: Long? = null,
  ) {
    val progress = bytesTotal?.let { total ->
      if (total <= 0L) null else (bytesDone.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
    _tasks.update { list ->
      list.map { task ->
        if (task.id == taskId) {
          task.copy(
            progress = progress ?: task.progress,
            bytesDone = bytesDone,
            bytesTotal = bytesTotal ?: task.bytesTotal,
            throughputBps = throughputBps,
          )
        } else {
          task
        }
      }
    }
  }
}

/**
 * Marks a coroutine as running as a [TaskRunner] task body, carrying the two
 * locks that body holds for its whole duration: the project's mutex and its
 * [group]'s gate. Installed by the runner around the body and read by
 * [TaskRunner.await] to refuse a self-deadlocking wait.
 *
 * A context element rather than runner state because the question "is this
 * coroutine a task body?" is asked from inside a deeply nested suspend call
 * that may have hopped dispatchers, where no shared field would still be
 * reachable — but the coroutine context is, by construction.
 */
private class TaskBodyContext(
  val projectId: String,
  val group: ConcurrencyGroup,
) : AbstractCoroutineContextElement(TaskBodyContext) {
  companion object Key : CoroutineContext.Key<TaskBodyContext>
}

/**
 * A task reached [TaskStatus.Failed] while [TaskRunner.await] was waiting on it.
 * Carries the whole task so a caller can report its [GenerationTask.error] or
 * inspect [GenerationTask.kind] without going back to the runner.
 */
class TaskFailed(val task: GenerationTask) : Exception(
  task.error ?: "Task ${task.kind.name} failed",
)

/**
 * One concurrency gate: a fair FIFO [Mutex] when the limit is one (so serial
 * groups preserve enqueue order), a counting [Semaphore] otherwise.
 */
private class Gate(concurrency: Int) {
  private val mutex: Mutex? = if (concurrency == 1) Mutex() else null
  private val semaphore: Semaphore? = if (concurrency > 1) Semaphore(concurrency) else null

  suspend fun <T> withLock(block: suspend () -> T): T {
    val runningMutex = mutex
    if (runningMutex != null) {
      runningMutex.lock()
      try {
        return block()
      } finally {
        runningMutex.unlock()
      }
    }
    val permit = requireNotNull(semaphore) { "concurrency must be at least 1" }
    permit.acquire()
    try {
      return block()
    } finally {
      permit.release()
    }
  }
}

/**
 * The lifecycle start label. The TaskKind enum name must remain the leading token so
 * [ActivityRecord.taskKind] can parse it from persisted `started:` rows; a model ID
 * or other detail may follow for tasks (e.g. Ollama pulls) where the kind alone is
 * not useful in the activity log.
 */
private fun taskStartLabel(kind: TaskKind, modelId: String?): String =
  if (modelId.isNullOrBlank()) kind.name else "${kind.name} $modelId"

private fun List<GenerationTask>.replace(task: GenerationTask): List<GenerationTask> =
  map { if (it.id == task.id) task else it }
