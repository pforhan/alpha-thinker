package alphainterplanetary.thinker.repository

import alphainterplanetary.thinker.ProjectUpdateMode
import alphainterplanetary.thinker.activitylog.ActivityLogger
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.database.ProjectFilter
import alphainterplanetary.thinker.database.Storage
import alphainterplanetary.thinker.di.AppScope
import alphainterplanetary.thinker.engine.core.CachedPhaseSummary
import alphainterplanetary.thinker.engine.core.PhaseSummarization
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningContext
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.PlanningEngineSelector
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.export.ExportFileStore
import alphainterplanetary.thinker.export.ExportSnapshot
import alphainterplanetary.thinker.export.ImportExecutionResult
import alphainterplanetary.thinker.export.ImportPlan
import alphainterplanetary.thinker.export.ImportProjectAction
import alphainterplanetary.thinker.export.ImportProjectResult
import alphainterplanetary.thinker.export.ProjectExportRenderer
import alphainterplanetary.thinker.export.ProjectInterchangeImport
import alphainterplanetary.thinker.model.Answer
import alphainterplanetary.thinker.model.AnswerState
import alphainterplanetary.thinker.model.ExportConfig
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.model.Round
import alphainterplanetary.thinker.model.RoundOrigin
import alphainterplanetary.thinker.model.RoundOutcome
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.tasks.GenerationTask
import alphainterplanetary.thinker.tasks.TaskFailed
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.util.TokenEstimator
import alphainterplanetary.thinker.util.now
import alphainterplanetary.thinker.util.randomUUID
import alphainterplanetary.thinker.util.runBestEffort
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import me.tatarka.inject.annotations.Inject

const val TITLE_LIMIT = 256

@AppScope
class ProjectRepository @Inject constructor(
  private val storage: Storage,
  private val engineSelector: PlanningEngineSelector,
  private val taskRunner: TaskRunner,
  private val activityLogger: ActivityLogger,
  private val exportFileStore: ExportFileStore,
  private val engineRepository: EngineRepository,
  private val projectWrites: ProjectWrites = ProjectWrites(),
) {

  /**
   * Persists the project shell immediately and returns it. When no [title] is
   * supplied, the shell ships with an empty title and a [TaskKind.TitleRecommendation]
   * task fills it in from the synopsis. That task is enqueued *before* the
   * [TaskKind.QuestionGeneration] batch, which reads the title, so the
   * recommendation normally lands first — but nothing in the runner orders the
   * two, and on a multi-threaded dispatcher the batch can win the race and
   * generate against an empty title. Treat the title as best-effort for this
   * batch, not as a precondition it may rely on.
   */
  suspend fun createProject(synopsis: String, title: String? = null): Project =
    createProject(synopsis, title, awaitRound = false)

  /**
   * [createProject], then suspends until the opening round's generation has
   * finished.
   *
   * For a caller that has to sequence one generation against the next — a
   * simulator walking the phase library, say. Every other caller wants the
   * opposite: to hand the project back and watch the task arrive on
   * [TaskRunner.tasks], which is what [createProject] is for. The two differ only
   * in whether they wait, so they share this body rather than each owning a copy
   * of it.
   *
   * Throws [TaskFailed] if the round failed, rather than returning a project whose
   * questions are quietly missing: a caller sequencing rounds would otherwise
   * read the failure as "this phase produced nothing" and advance past it.
   */
  @Throws(TaskFailed::class, CancellationException::class)
  suspend fun createProjectAndWait(synopsis: String, title: String? = null): Project =
    createProject(synopsis, title, awaitRound = true)

  private suspend fun createProject(
    synopsis: String,
    title: String?,
    awaitRound: Boolean,
  ): Project {
    val now = now()
    val projectId = randomUUID()

    val trimmedTitle = title.orEmpty().trim()
    val resolvedTitle = trimmedTitle.takeIf { it.isNotEmpty() }
      ?.substring(0, trimmedTitle.length.coerceAtMost(TITLE_LIMIT))
      .orEmpty()

    val roundId = randomUUID()
    val round = Round(
      id = roundId,
      projectId = projectId,
      phase = Phase.first,
      roundNumber = 1,
      origin = RoundOrigin.Initial,
      startedAt = now,
    )

    val project = Project(
      id = projectId,
      synopsis = synopsis.trim(),
      title = resolvedTitle,
      status = "Draft",
      questions = emptyList(),
      rounds = listOf(round),
      createdAt = now,
      updatedAt = now,
    )
    // Save the initial version of the project, in case generation fails.
    projectWrites.announce { storage.saveProject(project) }
    if (resolvedTitle.isEmpty()) {
      enqueueTitleRecommendation(projectId)
    }
    val task = enqueueQuestionGeneration(project.id, roundId, ContextCompaction.DropEarlierAnswers)
    if (awaitRound) taskRunner.await(task.id)
    return project
  }

  /**
   * Re-runs the title recommendation for an existing project, which is how the
   * user retries a title that never landed. Does nothing if the project already
   * has a title (a recommendation never overwrites one), so it is safe to call
   * on any project.
   */
  fun recommendTitle(projectId: String) {
    enqueueTitleRecommendation(projectId)
  }

  /**
   * Regenerates the project's title from its current synopsis, even when a
   * title is already present. Used by the manual "Regenerate title" affordance.
   */
  fun regenerateTitle(projectId: String) {
    enqueueTitleRecommendation(projectId, force = true)
  }

  /**
   * Fills in the project's recommended title on the task runner, re-reading first.
   * The engine is frozen via [engineSelector] at enqueue time, so a queued task
   * runs the engine it was created under even if settings change before it runs.
   *
   * When [force] is false, an existing non-blank title is left alone (a
   * recommendation never overwrites one). When [force] is true, the recommendation
   * replaces the current title — the manual regenerate path.
   */
  private fun enqueueTitleRecommendation(projectId: String, force: Boolean = false) {
    val engine = engineSelector.selectedEngine()
    val engineId = engineRepository.selected.value.storageKey
    taskRunner.enqueue(projectId, TaskKind.TitleRecommendation, engineId = engineId) { taskId ->
      val reloaded = storage.getProject(projectId) ?: return@enqueue
      taskRunner.reportProjectName(taskId, reloaded.title.ifBlank { null })
      // Re-checked here, not just at the call site: the project may have been
      // titled (by the user, or by a recommendation that did land) between the
      // enqueue and the run. Forced regeneration intentionally replaces it.
      if (!force && reloaded.title.isNotBlank()) return@enqueue
      val recommended = try {
        engine.recommendTitle(reloaded.synopsis, activityId = taskId)
      } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
      } catch (_: Exception) {
        // Automatic one-time retry on title generation failure.
        engine.recommendTitle(reloaded.synopsis, activityId = taskId)
      }
      taskRunner.reportResponseSize(taskId, recommended.length)
      taskRunner.reportMetricHint(taskId, promptChars = reloaded.synopsis.length)
      if (recommended.isNotBlank()) {
        val newTitle = recommended.take(TITLE_LIMIT)
        projectWrites.announce {
          storage.saveProject(
            reloaded.copy(
              title = newTitle,
              questions = renameProjectTitleInContent(reloaded.questions, reloaded.title, newTitle),
              updatedAt = now(),
            )
          )
        }
        taskRunner.reportProjectName(taskId, newTitle)
        taskRunner.reportCompletionMessage(taskId, "Your project is called \"$newTitle\".")
      }
    }
  }

  /**
   * The single generation seam every "request new questions" touchpoint flows
   * through: generate for [roundId] with the project's questions as context
   * (compacted to the configured budget by [PlanningContext], which is also
   * where the engine's own rendering lives), dedupe against what was already
   * asked, shuffle, and persist as a [TaskKind.QuestionGeneration] task on the
   * [taskRunner] so the caller returns immediately and the UI can surface
   * progress (and navigate away freely) while it runs. Every kind of round — a
   * project's opening batch, "Get more questions", a wrap-up advance into a new
   * phase — is this one call; what varies is the round, not the interaction.
   *
   * [compaction] is the user's answer to [checkContext]'s near-limit question,
   * and it is taken here rather than decided at this seam because the seam runs
   * on the task runner, after the user has long since been asked: a question
   * asked from inside a background task could only be asked by blocking on it.
   * [ContextCompaction.SummarizeEarlierPhases] therefore summarizes *inside*
   * the task, where the summarize requests are ordinary log rows under the same
   * activity as the batch they feed.
   *
   * The enqueued [GenerationTask] comes back so a caller that has to wait can,
   * without reconstructing which task this call produced — the fire-and-forget
   * entry points discard it, and [createProjectAndWait] and [advanceToPhaseAndWait]
   * pass it to [TaskRunner.await].
   *
   * The batch's [QuestionBatch.done] is latched onto the round as its
   * [RoundOutcome], which is what the "Get more questions" affordances read
   * (see `Project.currentPhaseExhausted`) — a phase is exhausted only because
   * a generation said so, never because a capability probe guessed. A batch
   * that yields nothing while claiming more is available is a dead end, not a
   * success: it latches [RoundOutcome.Failed] and fails the task so the
   * affordance stays available and the failure is visible and retryable.
   */
  private fun enqueueQuestionGeneration(
    projectId: String,
    roundId: String,
    compaction: ContextCompaction,
  ): GenerationTask {
    val engine = engineSelector.selectedEngine()
    val engineId = engineRepository.selected.value.storageKey
    return taskRunner.enqueue(projectId, TaskKind.QuestionGeneration, engineId = engineId) { taskId ->
      val reloaded = storage.getProject(projectId) ?: return@enqueue
      taskRunner.reportProjectName(taskId, reloaded.title.ifBlank { null })
      val round = reloaded.rounds.find { it.id == roundId } ?: return@enqueue
      val logContext = activityLogger.taskContext(
        activityId = taskId,
        projectId = reloaded.id,
      )
      logContext.round(round)
      // The engine renders whatever transcript it is handed, so the budget is
      // applied here: an over-long project reaches it with the earlier phases'
      // compacted away — the current phase's answers always intact, whether
      // they were dropped or summarized. Dedupe still reads the whole project
      // below — a compacted answer never costs a question its place in the
      // "already asked" set.
      val context = buildContext(reloaded, engine, compaction, budgetTokens(engine), taskId)
      val contextChars = context.questions.sumOf { q ->
        q.text.length + (q.currentAnswer?.text?.length ?: 0) + (q.draftText?.length ?: 0)
      } + context.summaries.sumOf { it.summary.length + it.phase.label.length }
      taskRunner.reportMetricHint(
        taskId = taskId,
        contextChars = contextChars,
        contextQuestionCount = context.questions.size,
      )
      if (context.droppedAnswers > 0) {
        logContext.contextCompacted(context.droppedAnswers)
      }
      val generated = try {
        engine.generateQuestions(
          title = reloaded.title,
          synopsis = reloaded.synopsis,
          previousQuestions = context.questions,
          roundId = round.id,
          phase = round.phase,
          activityId = taskId,
          priorSummaries = context.summaries,
        )
      } catch (e: CancellationException) {
        // Cancellation covers user cancel, app close/background interruption, and
        // process-scope teardown. Persist a retryable round outcome so the UI never
        // falls back to a stuck pending/empty state after the in-memory task is gone.
        runBestEffort {
          projectWrites.announce {
            storage.saveProject(
              reloaded.withRoundOutcome(round.id) { it.withFailed(InterruptedGenerationMessage) }
                .copy(updatedAt = now())
            )
          }
        }
        throw e
      } catch (e: Exception) {
        // Record why the round came up empty before the task fails, so the UI
        // can explain itself on the next read. Best-effort, and deliberately so:
        // the engine's own failure is the one that has to reach the task, so a
        // failed write here must not replace it with a storage error.
        val detail = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
        runBestEffort {
          projectWrites.announce {
            storage.saveProject(
              reloaded.withRoundOutcome(round.id) { it.withFailed(detail) }.copy(updatedAt = now())
            )
          }
        }
        throw e
      }
      taskRunner.reportResponseSize(taskId, generated.questions.sumOf { it.text.length })
      val fresh = generated.questions
        .filterNot { newQuestion -> reloaded.questions.any { it.text == newQuestion.text } }
        .shuffled()
      val phaseRoundIds = reloaded.rounds.asSequence()
        .filter { it.phase == round.phase }
        .map { it.id }
        .toSet()
      val phaseHasQuestions = reloaded.questions.any { it.roundId in phaseRoundIds }
      // A batch that came back empty (or only with questions already asked) while
      // claiming more are available is a dead end, not a success, so the round
      // records why and the task fails instead of quietly landing nothing.
      val noNewQuestions = fresh.isEmpty() && !generated.done
      // An explicit "done" with no new questions is only meaningful when the
      // phase already has questions ("nothing more to ask"). When the phase is
      // still empty, treat it as a failed generation so the UI can offer retry.
      val emptyDoneWithNoPhaseQuestions = fresh.isEmpty() && generated.done && !phaseHasQuestions
      projectWrites.announce {
        storage.saveProject(
          reloaded
            .withRoundOutcome(round.id) { current ->
              when {
                emptyDoneWithNoPhaseQuestions -> current.withFailed(NoQuestionsGeneratedMessage)
                // The engine's explicit stop condition wins even when it answered
                // with questions, so the phase reads exhausted either way.
                generated.done -> current.withExhausted()
                noNewQuestions -> current.withFailed(NoNewQuestionsMessage)
                else -> current.withMoreAvailable()
              }
            }
            .copy(
              questions = reloaded.questions + fresh,
              updatedAt = now(),
            )
        )
      }
      if (emptyDoneWithNoPhaseQuestions) {
        throw PlanningEngine.AnalysisFailure(NoQuestionsGeneratedMessage)
      }
      if (noNewQuestions) throw PlanningEngine.AnalysisFailure(NoNewQuestionsMessage)
      val projectName = reloaded.title.ifBlank { "your project" }
      taskRunner.reportCompletionMessage(
        taskId,
        if (fresh.isEmpty()) {
          "No more questions needed for $projectName."
        } else {
          "Generated ${fresh.size} ${if (fresh.size == 1) "question" else "questions"} for $projectName."
        },
      )
    }
  }

  /** Moves a project to Trash. Cancels any in-progress tasks for it. */
  suspend fun softDeleteProject(id: String) {
    taskRunner.cancelForProject(id)
    val deletedAt = now().toEpochMilliseconds()
    projectWrites.announce { storage.softDeleteProject(id, deletedAt) }
  }

  /** Restores a trashed project to the active list. */
  suspend fun restoreSoftDeletedProject(id: String) {
    projectWrites.announce { storage.restoreSoftDeletedProject(id) }
  }

  /** Permanently removes a project and its export files. */
  suspend fun permanentlyDeleteProject(id: String) {
    taskRunner.cancelForProject(id)
    deleteExportFilesForProject(id)
    projectWrites.announce { storage.deleteProject(id) }
  }

  suspend fun getProject(id: String): Project? {
    return storage.getProject(id)
  }

  suspend fun getAllProjects(filter: ProjectFilter = ProjectFilter.Active): List<Project> {
    return storage.getAllProjects(filter)
  }

  suspend fun hasDeletedProjects(): Boolean = storage.hasDeletedProjects()

  suspend fun deletedProjectCount(): Int = storage.deletedProjectCount()

  suspend fun saveQuestionOrder(projectId: String, order: List<String>) {
    storage.saveQuestionOrder(projectId, order)
  }

  /**
   * Restores a deleted project to its original state. Used for undo.
   * [Storage] is responsible for putting it back together.
   */
  suspend fun restoreProject(project: Project) {
    projectWrites.announce { storage.saveProject(project) }
  }

  suspend fun updateProject(
    id: String,
    title: String,
    synopsis: String,
    mode: ProjectUpdateMode,
    renameTitleInContent: Boolean = false,
  ): Project? {
    val project = storage.getProject(id) ?: return null
    val now = now()
    val newTitle = title.trim().take(TITLE_LIMIT)

    val updatedQuestions = when (mode) {
      ProjectUpdateMode.CLEAR -> project.questions.map { it.resetState() }

      ProjectUpdateMode.CLEAR_QUESTIONS -> emptyList()

      ProjectUpdateMode.REVALIDATE -> {
        // TODO: AI revalidation logic
        project.questions
      }

      ProjectUpdateMode.KEEP -> project.questions
    }
    val renamedQuestions = if (renameTitleInContent) {
      renameProjectTitleInContent(updatedQuestions, project.title, newTitle)
    } else {
      updatedQuestions
    }

    val updatedProject = project.copy(
      synopsis = synopsis.trim(),
      title = newTitle,
      questions = renamedQuestions,
      updatedAt = now,
    )
    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  suspend fun updateProjectNotes(id: String, notes: String?): Project? {
    val project = storage.getProject(id) ?: return null
    val normalized = notes?.trim()?.takeIf { it.isNotBlank() }
    if (project.notes == normalized) return project
    val updatedProject = project.copy(notes = normalized, updatedAt = now())
    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  /**
   * Adds a user-authored question to the project's current phase, bypassing the
   * engine. The question is attached to the in-progress round so it lands in the
   * current phase without disturbing the round's generation outcome (a manual
   * addition says nothing about whether the engine has more to give).
   *
   * [answerText], when non-blank, is stored as the initial answer in [completed]
   * state (draft when false, committed when true). A blank question is a no-op.
   */
  suspend fun addManualQuestion(
    projectId: String,
    questionText: String,
    answerText: String = "",
    completed: Boolean = false,
  ): Project? {
    val trimmedQuestion = questionText.trim()
    if (trimmedQuestion.isBlank()) return null
    val project = storage.getProject(projectId) ?: return null
    val round = project.currentRound
      ?: project.rounds.maxByOrNull { it.roundNumber }
      ?: nextRound(project, RoundOrigin.UserRequested, now())
    val now = now()
    val questionId = randomUUID()
    val base = Question(
      id = questionId,
      text = trimmedQuestion,
      timestamp = now,
      roundId = round.id,
    )
    val trimmedAnswer = answerText.trim()
    val question = when {
      trimmedAnswer.isBlank() -> base
      completed -> base.withAnswer(
        Answer(
          id = randomUUID(),
          questionId = questionId,
          text = trimmedAnswer,
          createdAt = now,
        ),
      )

      else -> base.withDraft(
        Answer(
          id = randomUUID(),
          questionId = questionId,
          text = trimmedAnswer,
          createdAt = now,
        ),
      )
    }
    val rounds = if (project.rounds.any { it.id == round.id }) {
      project.rounds
    } else {
      project.rounds + round
    }
    val updatedProject = project.copy(
      questions = project.questions + question,
      rounds = rounds,
      updatedAt = now,
    )
    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  /**
   * Persists the answer state for a question. This is the only way a question's
   * committed/draft state changes.
   *
   * [completed] is the toggle: `true` commits [text] as an immutable [Answer]
   * version (a no-op when the committed text is unchanged); `false` stores
   * [text] as a draft, clearing the draft entirely when the text is blank. A
   * question is always either committed or a draft, never both, so saving a
   * draft demotes any current answer out of "answered".
   *
   * [questionText], when provided and meaningfully edited, replaces the question's
   * text in the same save as the answer action.
   *
   * Saving an answer never advances the project phase — rounds move on only through
   * [advanceToPhase].
   */
  suspend fun saveAnswer(
    projectId: String,
    questionId: String,
    text: String,
    completed: Boolean,
    questionText: String? = null,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    val question = project.questions.find { it.id == questionId } ?: return null
    val now = now()
    val trimmed = text.trim()
    val editedQuestionText = questionText?.trim()?.takeIf { it.isNotBlank() && it != question.text }
    val questionWithText = if (editedQuestionText != null) {
      question.copy(text = editedQuestionText)
    } else {
      question
    }

    val updatedQuestion = if (completed) {
      val current = questionWithText.currentAnswer
      if (current != null && current.text == trimmed) {
        questionWithText
      } else {
        val newAnswer = Answer(
          id = randomUUID(),
          questionId = questionId,
          text = trimmed,
          createdAt = now,
        )
        questionWithText.withAnswer(newAnswer)
      }
    } else {
      if (trimmed.isNotBlank()) {
        val currentDraft = questionWithText.currentDraft
        if (currentDraft != null && currentDraft.text == trimmed) {
          questionWithText
        } else {
          questionWithText.withDraft(
            Answer(
              id = randomUUID(),
              questionId = questionId,
              text = trimmed,
              createdAt = now,
            )
          )
        }
      } else {
        questionWithText.withoutAnswer()
      }
    }

    if (updatedQuestion == question) return project

    val updatedQuestions = project.questions.map { q ->
      if (q.id == questionId) updatedQuestion else q
    }

    val updatedProject = project.copy(
      questions = updatedQuestions,
      updatedAt = now
    )

    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  /**
   * Restores a historical answer snapshot as a new immutable snapshot.
   *
   * [restoreAsDraft] selects the target state: true creates a new draft snapshot,
   * false creates a new committed answer version. History is never rewritten.
   */
  suspend fun restoreAnswerRevision(
    projectId: String,
    questionId: String,
    revisionAnswerId: String,
    restoreAsDraft: Boolean,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    val question = project.questions.find { it.id == questionId } ?: return null
    val revision = question.answers.find { it.id == revisionAnswerId } ?: return null
    return saveAnswer(
      projectId = projectId,
      questionId = questionId,
      text = revision.text,
      completed = !restoreAsDraft,
    )
  }

  /** Records a lightweight research handoff (browser launch) for a question. */
  suspend fun logResearchHandoff(projectId: String, query: String) {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return
    activityLogger.context(
      topic = LogTopic.Lookup,
      source = LogSource.Tool,
      projectId = projectId,
    ).append("research handoff: $trimmed")
  }

  /**
   * The project rendered as a chat-context block: title, synopsis, current
   * phase, and the (possibly compacted/summarized) Q&A transcript. Reuses the
   * same compaction and phase-summary cache as question generation.
   */
  suspend fun buildProjectChatContext(
    projectId: String,
    compaction: ContextCompaction,
    activityId: String,
  ): String? {
    val project = storage.getProject(projectId) ?: return null
    val engine = engineSelector.selectedEngine()
    val trim = buildContext(project, engine, compaction, budgetTokens(engine), activityId)
    val transcript = PlanningContext.render(trim.questions, trim.summaries)
    val title = project.title.ifBlank { "Untitled project" }
    return buildString {
      appendLine("Project: $title")
      appendLine("Current phase: ${project.currentPhase.label}")
      appendLine()
      appendLine("Synopsis:")
      appendLine(project.synopsis)
      if (transcript.isNotBlank()) {
        appendLine()
        appendLine("Project Q&A so far:")
        append(transcript)
      }
    }.trim()
  }

  /**
   * How much planning context a project would send with its next round, and
   * whether that is worth putting to the user first.
   *
   * Read before anything is enqueued, because that is the only moment the
   * answer can be acted on: the near-limit choice is a dialog, and a dialog
   * asked from a background task is a dialog nobody sees. Null when the project
   * is gone, which the caller treats as "don't ask, there's nothing to ask
   * about".
   */
  suspend fun checkContext(projectId: String): ContextCheck? {
    val project = storage.getProject(projectId) ?: return null
    val engine = engineSelector.selectedEngine()
    val estimatedTokens = PlanningContext.estimateTokens(project.questions)
    // Everything below is about a prompt window. An engine that composes no
    // prompt has no window to overrun, so it is never asked the question — the
    // measurement is kept because it is true, but every action the answer would
    // enable is reported as unavailable rather than offered and then performed
    // for an engine that was never going to read the result.
    val window = engine.contextWindowTokens
    val check = if (window == null) {
      ContextCheck(
        estimatedTokens = estimatedTokens,
        windowTokens = null,
        budgetTokens = null,
        nearLimit = false,
        droppableAnswers = 0,
        summarizablePhases = emptyList(),
        canSummarize = false,
      )
    } else {
      val budgetTokens = PlanningContext.budgetTokens(window)
      val summarizablePhases = project.allPhaseContent()
        .asSequence()
        .filter { it.phase != project.currentPhase && it.summarizableQuestions.isNotEmpty() }
        .sortedBy { it.phase.order }
        .map { it.phase }
        .toList()
      ContextCheck(
        estimatedTokens = estimatedTokens,
        windowTokens = window,
        budgetTokens = budgetTokens,
        nearLimit = PlanningContext.nearLimit(
          estimatedTokens = estimatedTokens,
          budgetTokens = budgetTokens,
        ),
        droppableAnswers = PlanningContext.trim(project, budgetTokens).droppedAnswers,
        summarizablePhases = summarizablePhases,
        canSummarize = engine.canSummarize(PhaseSummaryIntent.Compaction) && summarizablePhases.isNotEmpty(),
      )
    }
    // Filed as its own standalone step: taken before any task is enqueued, so
    // it has no task activity to join, and a fresh context gives each check one
    // line rather than folding unrelated checks into one activity.
    activityLogger.context(
      topic = LogTopic.Info,
      source = LogSource.App,
      projectId = projectId,
    ).contextChecked(check)
    return check
  }

  /**
   * The token budget for the engine as it currently resolves: its window's
   * [PlanningContext.TranscriptSharePercent], or null when there is no window to
   * take a share of.
   *
   * Nothing to configure here — the window is read from the model, and the share
   * is a constant — so this is the whole of the "budget" as far as settings are
   * concerned.
   */
  private fun budgetTokens(engine: PlanningEngine): Int? =
    engine.contextWindowTokens?.let { window -> PlanningContext.budgetTokens(window) }

  /**
   * The transcript one generation sends: the user's [compaction] applied to
   * [project], measured against [budgetTokens].
   *
   * [ContextCompaction.SummarizeEarlierPhases] walks the past phases oldest
   * first and asks the engine for a summary of each, re-measuring after every
   * one and stopping as soon as the transcript fits — so a project that only
   * just crossed the line spends one request, and one that is far over it
   * spends one per phase it takes, each of which the engine and the log both
   * see as its own interaction. Whatever it doesn't manage, [PlanningContext.trim]
   * still has to drop: summarization is a model that may return nothing useful,
   * and the budget is a hard limit rather than a target.
   *
   * An engine that doesn't read the answers short-circuits all of it: its
   * budget is not this method's to enforce, and compacting text it would
   * discard would file a "context compacted" note about a loss the model never
   * saw.
   */
  private suspend fun buildContext(
    project: Project,
    engine: PlanningEngine,
    compaction: ContextCompaction,
    budgetTokens: Int?,
    taskId: String,
  ): PlanningContext.TrimResult = when {
    // No window, or nothing to spend: the project goes over whole. An engine
    // that composes no prompt has no budget, and "keep everything" is that
    // answer without having to know why.
    budgetTokens == null || compaction == ContextCompaction.KeepEverything ->
      PlanningContext.TrimResult(project.questions)

    compaction == ContextCompaction.DropEarlierAnswers ->
      PlanningContext.trim(project, budgetTokens)

    else -> {
      val summaries = mutableListOf<SummarizedPhase>()
      var questions = project.questions
      val engineIdentity = engineRepository.selectedConfiguredIdentity
      for (transcript in PhaseSummarization.compactionTranscripts(project)) {
        if (summaries.isNotEmpty() &&
          PlanningContext.estimateTokens(questions, summaries) <= budgetTokens
        ) {
          break
        }
        val inputFingerprint = transcript.inputFingerprint
        val cached = storage.getCachedPhaseSummary(
          projectId = project.id,
          phaseKey = transcript.phase.key,
          intent = PhaseSummaryIntent.Compaction,
          engineIdentity = engineIdentity,
          inputFingerprint = inputFingerprint,
        )
        val summary = cached?.summaryText
          ?: PhaseSummarization.summarize(
            engine = engine,
            title = project.title,
            synopsis = project.synopsis,
            transcript = transcript,
            intent = PhaseSummaryIntent.Compaction,
            activityId = taskId,
          ).also { generated ->
            storage.saveCachedPhaseSummary(
              CachedPhaseSummary(
                projectId = project.id,
                phaseKey = transcript.phase.key,
                intent = PhaseSummaryIntent.Compaction,
                engineIdentity = engineIdentity,
                inputFingerprint = inputFingerprint,
                coveredQuestionIds = transcript.coveredQuestionIds,
                summaryText = generated,
                createdAtEpochMs = now().toEpochMilliseconds(),
              )
            )
          }
        summaries += transcript.toSummarizedPhase(summary)
        // The phase's answers are replaced by the summary, which is what the
        // next re-measurement has to see — the summary only costs anything once
        // the verbatim answers it stands in for are actually gone.
        questions = questions.map { question ->
          if (question.id in transcript.coveredQuestionIds) question.asCompacted() else question
        }
        activityLogger.taskContext(
          activityId = taskId,
          projectId = project.id,
        ).contextCompacted(
          phaseLabel = transcript.phase.label,
          count = transcript.questions.size,
          oldEstTokens = transcript.estimatedTokens,
          newEstTokens = TokenEstimator.estimateTokens(summary),
        )
      }
      PlanningContext.trim(project.copy(questions = questions), budgetTokens, summaries)
    }
  }

  /**
   * Opens a new [RoundOrigin.UserRequested] round in the project's current
   * phase and enqueues its follow-up generation as a task, returning
   * immediately with the round in place. When the phase is exhausted (its
   * newest round latched `RoundOutcome.Exhausted`) no round is opened and the
   * project is returned untouched; the "Get more questions" affordance gates on
   * the same derived answer to reach here.
   *
   * [compaction] is the answer to [checkContext], which the caller is expected
   * to have asked about first; [ContextCompaction.DropEarlierAnswers] is the
   * default for anything that didn't (a project's opening round, or a caller
   * that skipped the check).
   */
  suspend fun generateMoreQuestions(
    projectId: String,
    compaction: ContextCompaction = ContextCompaction.DropEarlierAnswers,
  ): Project? = generateMoreQuestions(projectId, compaction, awaitRound = false)

  /**
   * [generateMoreQuestions], then suspends until the new round's generation has
   * finished. The awaiting counterpart to [createProjectAndWait], and part of why
   * that one exists: a caller walking phases needs each round to land before it
   * can decide what the next phase's context is.
   *
   * Throws [TaskFailed] if the round failed. A project that no longer exists, or a
   * phase with nothing left to give, still returns as [generateMoreQuestions]
   * does — there was no round to wait on.
   */
  @Throws(TaskFailed::class, CancellationException::class)
  suspend fun generateMoreQuestionsAndWait(
    projectId: String,
    compaction: ContextCompaction = ContextCompaction.DropEarlierAnswers,
  ): Project? = generateMoreQuestions(projectId, compaction, awaitRound = true)

  private suspend fun generateMoreQuestions(
    projectId: String,
    compaction: ContextCompaction,
    awaitRound: Boolean,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    if (project.currentPhaseExhausted) return project
    val now = now()
    val round = nextRound(project, RoundOrigin.UserRequested, now)
    val updated = project.copy(
      questions = project.questions,
      rounds = project.rounds + round,
      updatedAt = now,
    )
    projectWrites.announce { storage.saveProject(updated) }
    val task = enqueueQuestionGeneration(project.id, round.id, compaction)
    if (awaitRound) taskRunner.await(task.id)
    return updated
  }

  /**
   * Wraps up the round(s) currently in progress and advances the project to
   * [nextPhase], opening its first `Initial` round immediately; the round's
   * fresh batch is generated on the [taskRunner] (deduped against everything
   * already asked in the project, new questions shuffled) so the phase swap
   * lands instantly and questions stream in when the task succeeds.
   *
   * A phase advance is the moment a project's transcript is most likely to need
   * compacting, so [compaction] carries the [checkContext] answer the same way
   * [generateMoreQuestions] does.
   */
  suspend fun advanceToPhase(
    projectId: String,
    nextPhase: Phase,
    compaction: ContextCompaction = ContextCompaction.DropEarlierAnswers,
  ): Project? = advanceToPhase(projectId, nextPhase, compaction, awaitRound = false)

  /**
   * [advanceToPhase], then suspends until the new phase's first round has
   * finished — the awaiting counterpart to [createProjectAndWait], and the one the
   * project simulator walks the phase library with.
   *
   * Throws [TaskFailed] if the round failed, which for a phase walk is the
   * difference between "this phase is empty" and "this phase's generation broke" —
   * two things that lead to different next steps.
   */
  @Throws(TaskFailed::class, CancellationException::class)
  suspend fun advanceToPhaseAndWait(
    projectId: String,
    nextPhase: Phase,
    compaction: ContextCompaction = ContextCompaction.DropEarlierAnswers,
  ): Project? = advanceToPhase(projectId, nextPhase, compaction, awaitRound = true)

  private suspend fun advanceToPhase(
    projectId: String,
    nextPhase: Phase,
    compaction: ContextCompaction,
    awaitRound: Boolean,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    val now = now()

    val completedRounds = project.rounds.map { round ->
      if (round.isCompleted) round else round.complete(now)
    }

    val round = Round(
      id = randomUUID(),
      projectId = project.id,
      phase = nextPhase,
      roundNumber = nextRoundNumber(project),
      origin = RoundOrigin.Initial,
      startedAt = now,
    )

    val updatedProject = project.copy(
      questions = project.questions,
      rounds = completedRounds + round,
      updatedAt = now,
    )
    projectWrites.announce { storage.saveProject(updatedProject) }
    val task = enqueueQuestionGeneration(project.id, round.id, compaction)
    if (awaitRound) taskRunner.await(task.id)
    return updatedProject
  }

  /** The next sequential round number in the project. */
  private fun nextRoundNumber(project: Project): Int =
    (project.rounds.maxOfOrNull { it.roundNumber } ?: 0) + 1

  /** The next sequential round in the project's current phase, or [Phase.first] if none is in progress. */
  private fun nextRound(project: Project, origin: RoundOrigin, startedAt: Instant): Round = Round(
    id = randomUUID(),
    projectId = project.id,
    phase = project.currentPhase,
    roundNumber = nextRoundNumber(project),
    origin = origin,
    startedAt = startedAt,
  )

  suspend fun ignoreQuestion(
    projectId: String,
    questionId: String,
    questionText: String? = null,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    val now = now()
    val updatedQuestions = project.questions.map { q ->
      if (q.id == questionId) applyQuestionTextEdit(q, questionText).withIgnored(now) else q
    }

    val updatedProject = project.copy(
      questions = updatedQuestions,
      updatedAt = now
    )
    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  suspend fun unignoreQuestion(
    projectId: String,
    questionId: String,
    questionText: String? = null,
  ): Project? {
    val project = storage.getProject(projectId) ?: return null
    val now = now()
    val updatedQuestions = project.questions.map { q ->
      if (q.id == questionId) applyQuestionTextEdit(q, questionText).withoutIgnored() else q
    }

    val updatedProject = project.copy(
      questions = updatedQuestions,
      updatedAt = now
    )
    projectWrites.announce { storage.saveProject(updatedProject) }
    return updatedProject
  }

  private fun applyQuestionTextEdit(
    question: alphainterplanetary.thinker.model.Question,
    questionText: String?,
  ) =
    questionText?.trim()?.takeIf { it.isNotBlank() && it != question.text }?.let { edited ->
      question.copy(text = edited)
    } ?: question

  private fun renameProjectTitleInContent(
    questions: List<Question>,
    oldTitle: String,
    newTitle: String,
  ): List<Question> {
    val old = oldTitle.trim()
    val replacement = newTitle.trim()
    if (old.isBlank() || replacement.isBlank() || old == replacement) return questions
    return questions.map { question ->
      val renamedText = question.text.replace(old, replacement)
      val renamedAnswers =
        if (question.answerState == alphainterplanetary.thinker.model.AnswerState.Unanswered ||
          question.answers.isEmpty()
        ) {
          question.answers
        } else {
          question.answers.mapIndexed { index, answer ->
            if (index == 0) answer.copy(text = answer.text.replace(old, replacement)) else answer
          }
        }
      if (renamedText == question.text && renamedAnswers == question.answers) {
        question
      } else {
        question.copy(text = renamedText, answers = renamedAnswers)
      }
    }
  }

  /** Moves all active projects to Trash. */
  suspend fun softDeleteAllActiveProjects() {
    val active = storage.getAllProjects(ProjectFilter.Active)
    active.forEach { taskRunner.cancelForProject(it.id) }
    val deletedAt = now().toEpochMilliseconds()
    projectWrites.announce { storage.softDeleteAllActive(deletedAt) }
  }

  /** Moves selected projects to Trash. Cancels any in-progress tasks for them. */
  suspend fun softDeleteProjects(ids: List<String>) {
    if (ids.isEmpty()) return
    ids.forEach { taskRunner.cancelForProject(it) }
    val deletedAt = now().toEpochMilliseconds()
    projectWrites.announce {
      ids.forEach { storage.softDeleteProject(it, deletedAt) }
    }
  }

  suspend fun permanentlyDeleteProjects(ids: List<String>) {
    ids.forEach { id ->
      taskRunner.cancelForProject(id)
      deleteExportFilesForProject(id)
      storage.deleteProject(id)
    }
    projectWrites.announce()
  }

  private suspend fun deleteExportFilesForProject(projectId: String) {
    storage.getExportArtifacts(projectId).forEach { artifact ->
      artifact.storageRef?.let { ref -> runBestEffort { exportFileStore.delete(ref) } }
    }
  }

  /**
   * Exports [project] as a detailed, human-readable Markdown document using a
   * default [ExportConfig]. Rendering is phase-grouped with a phase-trail summary
   * and shares transcript state semantics/phase grouping via [ProjectExportRenderer].
   */
  fun exportProject(project: Project): String {
    val outputName = (project.title.ifBlank { project.synopsis })
      .trim()
      .lowercase()
      .replace(Regex("\\s+"), "-")
      .ifBlank { "export" }
    return ProjectExportRenderer(ExportConfig(outputName = outputName))
      .render(ExportSnapshot.from(project))
  }

  /**
   * Executes an import [plan] (stage 3). Each candidate's
   * [alphainterplanetary.thinker.export.ImportProjectCandidate.action]
   * determines behavior: [ImportProjectAction.ImportAsNew] remaps IDs and creates a
   * new project, [ImportProjectAction.Overwrite] replaces an existing project with the
   * same source ID (preserving IDs), and [ImportProjectAction.Skip] is ignored.
   */
  suspend fun executeImportPlan(plan: ImportPlan): ImportExecutionResult {
    val results = mutableListOf<ImportProjectResult>()
    plan.projects.forEach { candidate ->
      when (candidate.action) {
        ImportProjectAction.Skip -> {
          results += ImportProjectResult(
            index = candidate.index,
            sourceProjectId = candidate.snapshot.projectId,
            action = candidate.action,
          )
        }

        ImportProjectAction.Overwrite -> {
          if (!candidate.isImportable) {
            results += ImportProjectResult(
              index = candidate.index,
              sourceProjectId = candidate.snapshot.projectId,
              action = candidate.action,
              error = "Project is not importable",
            )
            return@forEach
          }
          val existingId = candidate.existingProjectId ?: candidate.snapshot.projectId
          val result = runCatching {
            val project =
              ProjectInterchangeImport.toProject(candidate.snapshot, newProjectId = null)
            // Ensure overwrite targets the existing/local project id when matched.
            val toSave = if (project.id != existingId) project.copy(id = existingId) else project
            storage.saveProject(toSave)
            toSave.id
          }
          results += ImportProjectResult(
            index = candidate.index,
            sourceProjectId = candidate.snapshot.projectId,
            action = candidate.action,
            importedProjectId = result.getOrNull(),
            error = result.exceptionOrNull()?.message,
          )
        }

        ImportProjectAction.ImportAsNew -> {
          if (!candidate.isImportable) {
            results += ImportProjectResult(
              index = candidate.index,
              sourceProjectId = candidate.snapshot.projectId,
              action = candidate.action,
              error = "Project is not importable",
            )
            return@forEach
          }
          val result = runCatching {
            val project =
              ProjectInterchangeImport.toProject(candidate.snapshot, newProjectId = randomUUID())
            storage.saveProject(project)
            project.id
          }
          results += ImportProjectResult(
            index = candidate.index,
            sourceProjectId = candidate.snapshot.projectId,
            action = candidate.action,
            importedProjectId = result.getOrNull(),
            error = result.exceptionOrNull()?.message,
          )
        }
      }
    }
    if (results.any { it.action != ImportProjectAction.Skip && it.importedProjectId != null && it.error == null }) {
      projectWrites.announce()
    }
    return ImportExecutionResult(results)
  }

  /**
   * Marks generation rounds left [RoundOutcome.Pending] as retryable failures.
   * A pending round with no in-memory task means the previous app run ended
   * mid-generation (process death, background/lock kill, force-close) before the
   * round reached a terminal outcome. Runs once at startup, while [TaskRunner]
   * has no tasks yet, so it only repairs orphaned work and never interrupts a
   * live generation.
   */
  suspend fun reconcileInterruptedGenerations() {
    val projects = storage.getAllProjects()
    val interruptedAt = now()
    for (project in projects) {
      val pendingRoundIds = project.rounds
        .filter { it.outcome == RoundOutcome.Pending }
        .map { it.id }
      if (pendingRoundIds.isEmpty()) continue
      val updated = pendingRoundIds.fold(project) { current, roundId ->
        current.withRoundOutcome(roundId) { round ->
          if (round.outcome == RoundOutcome.Pending) {
            round.withFailed(InterruptedGenerationMessage)
          } else {
            round
          }
        }
      }.copy(updatedAt = interruptedAt)
      projectWrites.announce { storage.saveProject(updated) }
    }
  }

  /** Parses, validates, and plans an import from compressed `.thinker` bytes (stage 1). */
  suspend fun analyzeInterchangeImport(bytes: ByteArray): ImportPlan =
    ProjectInterchangeImport.analyze(bytes, existingProjects = getAllProjects())

  internal companion object {
    /**
     * Why a generation that produced nothing new is reported as a failure:
     * user-facing on the task row, and the round's [RoundOutcome.Failed]
     * detail. An engine that returns an empty batch (or only questions already
     * asked) while claiming more is available is a dead end, not a success.
     */
    const val NoNewQuestionsMessage =
      "The planner came back with no new questions for this phase. Try again."

    /**
     * A "done" / empty response is only meaningful when the phase already has
     * questions ("nothing more to ask"). When the phase is still empty, the same
     * response means generation produced nothing usable.
     */
    const val NoQuestionsGeneratedMessage =
      "The planner didn't generate any questions for this phase. Try again, or add more detail to the project."

    /**
     * Recorded when generation was interrupted (user cancel, app close, process
     * death, or a background/network interruption). The round stays retryable.
     */
    const val InterruptedGenerationMessage =
      "Question generation was interrupted before it finished. Try again when you're ready."
  }
}
