package alphainterplanetary.thinker.activitylog

import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.tasks.title
import kotlin.time.Duration

/**
 * One logical activity from the log: the [LogEntry] rows sharing an
 * [LogEntry.activityId], ordered by id. Entries without an activity id each
 * become their own single-row activity.
 *
 * This is the read model the viewer builds from (see
 * [groupByActivity]); the "interesting bits" — category, source, a synthesized
 * summary, an elapsed duration, whether anything failed — are derived here so
 * the view stays a thin projection over the raw log. Rows are interpreted by
 * their typed [LogStep] (set by the writers, e.g. [LogContext]/[TaskRunner]);
 * response/batch counts and round-note action/phase remain prose payloads read
 * from [LogEntry.log].
 */
class ActivityRecord private constructor(
  val activityId: String,
  val entries: List<LogEntry>,
) {
  /** The newest row in the activity (highest id), for the headline. */
  val latest: LogEntry
    get() = entries.maxBy { it.id ?: 0L }

  /**
   * The activity's topics as a display string: the distinct work categories its
   * rows carry, in the order they first appear, joined by `" • "`. The
   * [LogTopic.TaskRun] lifecycle wrapper is omitted (every task has one), so
   * a generation activity reads "Question generation" or, for a fan-out,
   * "Prior-phase summary • Question generation"; a pure lifecycle activity
   * falls back to "Task" unless the task kind implies a more specific label.
   */
  val topic: String
    get() = workCategories().joinToString(CATEGORY_SEPARATOR) { it.label }
      .ifEmpty { taskKind()?.displayCategory ?: entries.first().topic.label }

  /** The distinct, non-lifecycle categories the activity's rows carry, in order. */
  private fun workCategories(): List<LogTopic> =
    entries.map { it.topic }.filter { it != LogTopic.TaskRun }.distinct()

  private val TaskKind.displayCategory: String?
    get() = when (this) {
      TaskKind.OllamaModelPull -> LogTopic.ModelDownload.label
      TaskKind.Export -> LogTopic.Export.label
      else -> null
    }

  /** The activity's project — the first populated project id across its rows, if any. */
  val projectId: String?
    get() = entries.firstNotNullOfOrNull { it.projectId }

  /**
   * The producer behind the activity. Task-runner lifecycle rows bracket every
   * task (the started/terminal rows, and the repository's compaction notes),
   * so the first populated source would always read "Task runner"; prefer the
   * first non-[LogSource.TaskRunner] source — the engine that did the work —
   * falling back to the task kind's implied source (e.g. an Ollama pull is
   * attributed to Ollama even before any milestone row lands) and finally the
   * wrapper when the activity has no engine rows.
   */
  val source: LogSource?
    get() = entries.firstNotNullOfOrNull { row ->
      row.source?.takeIf { it != LogSource.TaskRunner }
    } ?: taskKind()?.impliedSource ?: entries.firstNotNullOfOrNull { it.source }

  private val TaskKind.impliedSource: LogSource?
    get() = when (this) {
      TaskKind.OllamaModelPull -> LogSource.Ollama
      else -> null
    }

  /**
   * Elapsed time across the activity, derived solely from the clumped rows'
   * timestamps: null for a single-row activity or one whose rows all share a
   * timestamp (e.g. a synchronous pair written back-to-back).
   */
  val duration: Duration?
    get() {
      val stamps = entries.map { it.timestamp }
      if (stamps.size < 2) return null
      return (stamps.max() - stamps.min()).takeIf { it > Duration.ZERO }
    }

  /** Whether any row failed or was cancelled. */
  val hasError: Boolean
    get() = entries.any { it.isFailureLine() }

  /**
   * A human one-line summary of the activity's outcome, synthesized from the
   * rows: a terminal failure headlines with its topic ("Question generation
   * failed: model exploded"), a known interaction reads as a canned message
   * ("Generated 4 questions", "Recommended title: Rocketship"), and anything
   * unrecognized falls back to the last
   * response/terminal row's text — or the newest row when no response surfaced
   * (a plain or in-progress activity). The expanded rows stay verbatim; only
   * this headline is reworded.
   */
  val summary: String
    get() {
      failureHeadline()?.let { return it }

      val kind = taskKind()
      if (kind?.isGeneration == true || entries.any { it.topic == LogTopic.QuestionGeneration }) {
        batchCount()?.let { count ->
          advancedToPhase()?.let { phase -> return "Advanced to $phase — ${generatedClause(count)}" }
          return batchSummary(count)
        }
      }

      titleSummary()?.let { return it }

      if (kind == TaskKind.OllamaModelPull) {
        val model = startedModelName()
        if (succeededRow() != null) return if (model != null) "Pulled $model" else "Model pull succeeded"
        if (model != null) return "Pulling $model"
      }

      if (kind != null && succeededRow() != null) {
        return "${kind.title} succeeded"
      }

      chatSummary()?.let { return it }

      return lastResponseLine()?.log ?: latest.log
    }

  /** The question count a batch response row reports (`N questions`), if any. */
  private fun batchCount(): Int? {
    val count = batchCountRegex
      .find(entries.lastOrNull { it.isDetailResponse() }?.log.orEmpty())
      ?.groupValues
      ?.get(1)
      ?.toIntOrNull() ?: return null
    return count
  }

  /**
   * The phase an `Action: advance phase` note names on its `Phase:` line, if the
   * activity carries one: a generation that opened a new phase rather than
   * adding questions to the current one. Null for any other action ("more
   * questions") or a round note without an advance action, so only a real
   * advance changes the headline. The action/phase remain prose payloads in the
   * note's [LogEntry.log].
   */
  private fun advancedToPhase(): String? {
    val note = entries.lastOrNull { it.step == LogStep.Note && it.log.startsWith(ACTION_PREFIX) }
      ?: return null
    val action = note.log.substringBefore('\n').removePrefix(ACTION_PREFIX).trim()
    if (action != ACTION_ADVANCE_PHASE) return null
    return note.log.lineSequence()
      .firstOrNull { it.startsWith(PHASE_PREFIX) }
      ?.removePrefix(PHASE_PREFIX)
      ?.trim()
  }

  /**
   * The last terminal failure/cancellation as a headline — the topic's phrase
   * when known, the raw line otherwise.
   */
  private fun failureHeadline(): String? {
    val line = entries.lastOrNull { it.isFailureLine() } ?: return null
    val kind = taskKind()
    val model = if (kind == TaskKind.OllamaModelPull) startedModelName() else null
    val subject = model?.let { "Pull $it" } ?: kind?.title
    return when (line.step) {
      LogStep.Cancelled -> if (subject != null) "$subject cancelled" else line.log
      LogStep.Failed -> {
        val message = line.log.removePrefix("failed:").trimStart()
        if (subject != null) "$subject failed: $message" else line.log
      }

      else -> null
    }
  }

  /** The last outcome row (a response or terminal marker), for the fallback headline. */
  private fun lastResponseLine(): LogEntry? = entries.lastOrNull { it.isResponseLine() }

  /** The last success terminal row, when the activity resolved cleanly. */
  private fun succeededRow(): LogEntry? = entries.lastOrNull { it.isSucceededRow() }

  /**
   * The kind of task this activity carries, read from its started lifecycle row;
   * null when the activity has no lifecycle rows (a standalone detail). The
   * started row's display text may carry a human detail after the enum name
   * (e.g. `started: OllamaModelPull qwen2.5:7b`), so the name is matched by
   * prefix.
   */
  private fun taskKind(): TaskKind? {
    val label = startedLabel() ?: return null
    return TaskKind.entries.firstOrNull { kind ->
      label == kind.name || label.startsWith("${kind.name} ")
    }
  }

  /** The detail after the task kind in the started row (e.g. a model name), if any. */
  private fun startedModelName(): String? {
    val label = startedLabel() ?: return null
    val kind = TaskKind.entries.firstOrNull { candidate ->
      label == candidate.name || label.startsWith("${candidate.name} ")
    } ?: return null
    return label.removePrefix(kind.name).trim().ifEmpty { null }
  }

  private fun startedLabel(): String? = entries.firstNotNullOfOrNull { row ->
    if (row.step == LogStep.Started) row.log.removePrefix("started:").trim() else null
  }

  /** A chat headline with round-trip count and the latest response. */
  private fun chatSummary(): String? {
    val count = entries.count { it.topic == LogTopic.Chat && it.step == LogStep.Response }
    if (count == 0) return null
    val latestResponse = entries.lastOrNull { it.topic == LogTopic.Chat && it.isDetailResponse() }
      ?.log
      ?.removePrefix("response:")
      ?.trim()
      .orEmpty()
    val label = if (count == 1) "exchange" else "exchanges"
    return if (latestResponse.isNotEmpty()) {
      "Chat ($count $label): $latestResponse"
    } else {
      "Chat ($count $label)"
    }
  }

  /** A title recommendation headline from the activity's response row, if any. */
  private fun titleSummary(): String? {
    val isTitleActivity = taskKind() == TaskKind.TitleRecommendation ||
      entries.any { it.topic == LogTopic.TitleRecommendation }
    if (!isTitleActivity) return null
    val text = entries.lastOrNull { it.isDetailResponse() }
      ?.log
      ?.removePrefix("response:")
      ?.trim()
      .orEmpty()
    if (text.isEmpty()) return null
    return "Recommended title: $text"
  }

  companion object {
    /**
     * Groups [entries] by [LogEntry.activityId] into activities ordered newest
     * first. Entries without an activity id become single-row activities (keyed
     * by their own id) so they still surface as individual log lines.
     */
    fun groupByActivity(entries: List<LogEntry>): List<ActivityRecord> {
      val grouped = LinkedHashMap<String, MutableList<LogEntry>>()
      entries.forEach { entry ->
        val key = entry.activityId ?: "line:${entry.id ?: standaloneKey(entries, entry)}"
        grouped.getOrPut(key) { mutableListOf() }.add(entry)
      }
      return grouped
        .map { (key, rows) -> ActivityRecord(key, rows.sortedBy { it.id ?: 0L }) }
        .sortedByDescending { it.latest.timestamp }
    }

    /**
     * A stable in-memory key for an entry with neither an activity id nor a
     * persisted id yet (test fixtures): the index it appears at in [entries].
     */
    private fun standaloneKey(entries: List<LogEntry>, entry: LogEntry): String =
      "standalone-${entries.indexOf(entry)}"
  }
}

/** Joins an activity's distinct topic labels into its [ActivityRecord.topic]. */
private const val CATEGORY_SEPARATOR = " • "

/** Round-note action line prefix (prose payload, see Phase 3.8). */
private const val ACTION_PREFIX = "Action:"

/** Round-note phase line prefix (prose payload). */
private const val PHASE_PREFIX = "Phase:"

/** Round-note action meaning "wrap up into a new phase". */
private const val ACTION_ADVANCE_PHASE = "advance phase"

/** A row that reads as an outcome: a response or a terminal marker. */
private fun LogEntry.isResponseLine(): Boolean = when (step) {
  LogStep.Response, LogStep.Succeeded, LogStep.Failed, LogStep.Cancelled -> true
  LogStep.Started, LogStep.Prompt, LogStep.Note -> false
}

/** A row that reads as a failure or cancellation. */
private fun LogEntry.isFailureLine(): Boolean =
  step == LogStep.Failed || step == LogStep.Cancelled

/** An engine-produced detail row, not a lifecycle terminal. */
private fun LogEntry.isDetailResponse(): Boolean = step == LogStep.Response

/** A plain success terminal row. */
private fun LogEntry.isSucceededRow(): Boolean = step == LogStep.Succeeded

private val TaskKind.isGeneration: Boolean
  get() = this == TaskKind.QuestionGeneration

/** Canned summary for a produced batch, e.g. "Generated 3 questions". */
private fun batchSummary(count: Int): String =
  generatedClause(count).replaceFirstChar { it.uppercaseChar() }

/** [batchSummary]'s outcome mid-sentence, e.g. after "Advanced to Design — ". */
private fun generatedClause(count: Int): String = when {
  count == 0 -> "no further questions generated"
  count == 1 -> "generated 1 question"
  else -> "generated $count questions"
}

private val batchCountRegex = Regex("""(\d+) questions?""")
