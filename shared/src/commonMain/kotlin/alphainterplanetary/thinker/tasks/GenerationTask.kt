package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.util.formatTaskDuration
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * The kind of long-running planning-engine work a task performs.
 */
enum class TaskKind {
  /**
   * A batch of questions for one round — a project's opening round, a
   * "Get more questions" round, or the opening round of a later phase. The
   * engine takes the same call for all three (see
   * [alphainterplanetary.thinker.engine.core.PlanningEngine.generateQuestions]); what
   * distinguishes them is the round's [alphainterplanetary.thinker.model.RoundOrigin].
   */
  QuestionGeneration,

  /** Recommending an editable title from the synopsis when the user didn't type one. */
  TitleRecommendation,

  /** Rewriting the project synopsis / title from the accumulated answers. */
  SynopsisRewrite,

  /** Deciding whether older questions should be auto-archived/deselected. */
  AutoArchive,

  /** Generating and persisting a project export. */
  Export,

  /** Server-side model pull streamed from an Ollama instance. */
  OllamaModelPull,

  /** Interactive chat prompt (general or project-contextual). */
  Chat;

  /** User-visible label for notifications and task UI. */
  val displayLabel: String
    get() = when (this) {
      QuestionGeneration -> "Question generation"
      TitleRecommendation -> "Title suggestion"
      SynopsisRewrite -> "Synopsis rewrite"
      AutoArchive -> "Question review"
      Export -> "Export"
      OllamaModelPull -> "Model download"
      Chat -> "Chat response"
    }

  /** Whether completion deserves a background system notification. */
  val isUserFacingNotification: Boolean
    get() = when (this) {
      QuestionGeneration,
      TitleRecommendation,
      SynopsisRewrite,
      AutoArchive,
      Export,
      OllamaModelPull,
      Chat,
        -> true
    }

  /**
   * The resource group this kind lands in by default ([TaskRunner] schedules
   * against [ConcurrencyGroup]). Every current kind drives the planning engine
   * and stays serial; a future kind that doesn't (e.g. `Lookup`) opts into
   * [ConcurrencyGroup.Remote] here so it runs in parallel, or a call site passes
   * an explicit group to [TaskRunner.enqueue] instead. This is a per-kind
   * default, not a statement about where the engine runs — see [ConcurrencyGroup].
   */
  val group: ConcurrencyGroup
    get() = when (this) {
      QuestionGeneration,
      TitleRecommendation,
      SynopsisRewrite,
      AutoArchive,
      Export,
      Chat,
        -> ConcurrencyGroup.Engine

      OllamaModelPull -> ConcurrencyGroup.Download
    }
}

enum class TaskStatus {
  Queued,
  Running,
  Succeeded,
  Failed,
}

/**
 * An observable unit of long-running generation work (see ENG-DESIGN.md
 * "Generation Task Framework"). The live set stays in memory for the Task
 * Manager; every lifecycle transition is also appended to the durable app-wide
 * activity log ([LogEntry] via [TaskRunner]) so the System/Debug workspace can
 * replay what ran.
 */
data class GenerationTask(
  val id: String,
  val projectId: String,
  val kind: TaskKind,
  /** The resource group the task runs in; drives [TaskRunner] scheduling. */
  val group: ConcurrencyGroup = ConcurrencyGroup.Engine,
  val status: TaskStatus,
  /** Streaming progress 0..1; `null` means indeterminate (e.g. discrete question rounds). */
  val progress: Float? = null,
  /** Set when [status] is [TaskStatus.Failed]. */
  val error: String? = null,
  val createdAt: Instant,
  val startedAt: Instant? = null,
  val finishedAt: Instant? = null,
  // Download-specific metadata (optional, backwards compatible)
  val modelId: String? = null,
  val source: String? = null,
  val bytesTotal: Long? = null,
  val bytesDone: Long? = null,
  val throughputBps: Long? = null,
  val downloadId: String? = null,
  /** Engine id used for this task, when known (for timing actuals). */
  val engineId: String? = null,
  /** Prompt size hint (chars), when known. */
  val promptChars: Int? = null,
  /** Context size hint (chars), when known. */
  val contextChars: Int? = null,
  /** Response size hint (chars), when known. */
  val responseChars: Int? = null,
  /** Number of prior context questions, when known. */
  val contextQuestionCount: Int? = null,
  /** Human-readable project name at enqueue time, for notifications/UI. */
  val projectName: String? = null,
  /** Human-readable completion summary, reported by the task body for notifications. */
  val completionMessage: String? = null,
) {
  val isFinished: Boolean
    get() = status == TaskStatus.Succeeded || status == TaskStatus.Failed

  val isActive: Boolean
    get() = status == TaskStatus.Queued || status == TaskStatus.Running

  fun asStarted(at: Instant): GenerationTask = copy(
    status = TaskStatus.Running,
    startedAt = at,
  )

  fun asSucceeded(at: Instant): GenerationTask = copy(
    status = TaskStatus.Succeeded,
    error = null,
    finishedAt = at,
  )

  fun asFailed(at: Instant, message: String): GenerationTask = copy(
    status = TaskStatus.Failed,
    error = message,
    finishedAt = at,
  )

  /**
   * Elapsed time to show for a task: wall-clock while [TaskStatus.Running], the
   * total execution time once finished (from [GenerationTask.startedAt]). Tasks
   * that never started have no duration yet.
   */
  fun durationText(at: Instant): String? {
    if (status == TaskStatus.Queued || startedAt == null) return null
    val end = finishedAt ?: at
    return formatTaskDuration((end - startedAt).coerceAtLeast(Duration.ZERO))
  }
}