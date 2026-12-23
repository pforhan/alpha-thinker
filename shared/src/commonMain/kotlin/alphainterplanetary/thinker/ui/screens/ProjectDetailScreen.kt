package alphainterplanetary.thinker.ui.screens

import alphainterplanetary.thinker.ProjectUpdateMode
import alphainterplanetary.thinker.di.AppComponent
import alphainterplanetary.thinker.model.PhaseQuestions
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.tasks.TaskStatus
import alphainterplanetary.thinker.ui.chrome.AppChromeState
import alphainterplanetary.thinker.ui.chrome.AppScaffold
import alphainterplanetary.thinker.ui.components.AddQuestionDialog
import alphainterplanetary.thinker.ui.components.AnswerDialog
import alphainterplanetary.thinker.ui.components.AnswerDialogResult
import alphainterplanetary.thinker.ui.components.ContextCompactionDialog
import alphainterplanetary.thinker.ui.components.EditProjectDialog
import alphainterplanetary.thinker.ui.components.EmptyState
import alphainterplanetary.thinker.ui.components.ExportConfigDialog
import alphainterplanetary.thinker.ui.components.ExportLibraryDialog
import alphainterplanetary.thinker.ui.components.PhaseAdvanceDialog
import alphainterplanetary.thinker.ui.components.PhaseBadgeCell
import alphainterplanetary.thinker.ui.components.PhasePill
import alphainterplanetary.thinker.ui.components.PhaseSectionHeader
import alphainterplanetary.thinker.ui.components.ProjectNotesDialog
import alphainterplanetary.thinker.ui.components.QuestionItem
import alphainterplanetary.thinker.ui.components.QuestionViewMode
import alphainterplanetary.thinker.ui.components.QuestionViewModeBar
import alphainterplanetary.thinker.ui.components.ScrollableOverflowText
import alphainterplanetary.thinker.ui.components.SpinnerLabel
import alphainterplanetary.thinker.ui.components.SwipeRevealFrame
import alphainterplanetary.thinker.ui.components.activeTaskSummary
import alphainterplanetary.thinker.ui.components.rememberSwipeRevealState
import alphainterplanetary.thinker.ui.format.UntitledProjectLabel
import alphainterplanetary.thinker.ui.platform.rememberExportSaveAction
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.viewmodel.ProjectDetailUiState
import alphainterplanetary.thinker.ui.viewmodel.ProjectDetailViewModel
import alphainterplanetary.thinker.util.formatDuration
import alphainterplanetary.thinker.util.normalizeWhitespace
import alphainterplanetary.thinker.util.normalizeInlineWhitespace
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import kotlin.time.Clock
import kotlinx.coroutines.launch

private const val SubtleCheckIntensity = 10

private const val SubtleCheckDurationMs = 1000

/** Scale the completed-phase badge pops in from, before its confetti burst. */
private const val CelebratedHeaderStartScale = 0.82f

private const val UnansweredBatchSize = 3

@Composable
fun ProjectDetailScreen(
  appComponent: AppComponent,
  chrome: AppChromeState,
  projectId: String,
) {
  val viewModel = remember {
    ProjectDetailViewModel(
      appComponent.projectRepository,
      appComponent.taskRunner,
      appComponent.projectWrites,
      appComponent.appScope,
    )
  }

  LaunchedEffect(projectId) {
    viewModel.loadProject(projectId)
  }

  DisposableEffect(Unit) {
    onDispose { viewModel.close() }
  }

  val uiState by viewModel.uiState.collectAsState()
  val pendingUndo by viewModel.pendingUndo.collectAsState()
  val phaseSuggestions by viewModel.nextPhaseSuggestions.collectAsState()
  val contextPrompt by viewModel.contextPrompt.collectAsState()
  val tasks by viewModel.tasks.collectAsState()
  // Reconnects to tasks that are already in flight (or finished) when the
  // screen (re)enters composition — the VM's collector replays the current
  // list, so an extant task shows here even if it outlived a previous visit.
  val activeTasksLabel = activeTaskSummary(tasks)
  val titleGenerating = tasks.any { it.isActive && it.kind == TaskKind.TitleRecommendation }
  val activeQuestionGeneration = remember(tasks, projectId) {
    tasks.any { it.projectId == projectId && it.kind == TaskKind.QuestionGeneration && it.isActive }
  }
  val questionGenerationTaskError = remember(tasks, projectId) {
    tasks.lastOrNull {
      it.projectId == projectId && it.kind == TaskKind.QuestionGeneration && it.isFinished
    }?.takeIf { it.status == TaskStatus.Failed }
      ?.let { it.error?.takeIf(String::isNotBlank) ?: "The task did not complete." }
  }

  // The title has a retry affordance of its own because nothing else on this
  // screen could ask for one: the question list's "Get more questions" covers a
  // missing batch, but an untitled project has no list to retry from. Read off
  // the state already here — blank title, nothing in flight — rather than from a
  // derived failure, so it also covers a title that came back empty.
  val untitled = (uiState as? ProjectDetailUiState.Success)
    ?.project
    ?.title
    ?.isBlank() == true

  var selectedView by remember { mutableStateOf(QuestionViewMode.Unanswered) }
  var showEditDialog by remember { mutableStateOf(false) }
  var showPhaseAdvanceDialog by remember { mutableStateOf(false) }
  var showExportDialog by remember { mutableStateOf(false) }
  var showExportLibrary by remember { mutableStateOf(false) }
  var showNotesDialog by remember { mutableStateOf(false) }
  var showAddQuestionDialog by remember { mutableStateOf(false) }
  var selectedQuestion by remember { mutableStateOf<Question?>(null) }
  val notesHintDismissed by chrome.settings.projectNotesHintDismissed.collectAsState()

  LaunchedEffect(uiState) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project ?: return@LaunchedEffect
    val qid = chrome.chat.consumeExplainReturn(projectId) ?: return@LaunchedEffect
    selectedQuestion = project.questions.firstOrNull { it.id == qid }
  }
  val scope = rememberCoroutineScope()
  val exports by appComponent.exportRepository.observeExports(projectId).collectAsState(emptyList())
  val saveExport = rememberExportSaveAction(appComponent.exportRepository) { message ->
    scope.launch { chrome.showMessage(message) }
  }

  LaunchedEffect(pendingUndo) {
    val undo = pendingUndo ?: return@LaunchedEffect
    val result = chrome.showMessage(
      text = undo.message,
      actionLabel = "Undo",
      duration = SnackbarDuration.Long,
    )
    when (result) {
      SnackbarResult.ActionPerformed -> viewModel.undo(undo)
      SnackbarResult.Dismissed -> Unit
    }
  }

  AppScaffold(
    title = {
      val title = when (val ui = uiState) {
        ProjectDetailUiState.Loading -> "Loading..."
        is ProjectDetailUiState.Success -> {
          if (titleGenerating && ui.project.title.isBlank()) {
            "Generating title…"
          } else {
            ui.project.title.ifBlank { UntitledProjectLabel }
          }
        }

        is ProjectDetailUiState.Error -> "Error"
      }
      Text(
        text = title.normalizeWhitespace(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    },
    chrome = chrome,
    actions = {
      // Only while the project has no title and nothing is producing one: once a
      // title lands (or a retry is running) the action has nothing to do.
      if (untitled && !titleGenerating) {
        IconButton(onClick = { viewModel.retryTitle(projectId) }) {
          Icon(Icons.Default.Refresh, contentDescription = "Suggest a title")
        }
      }
    },
  ) { paddingValues ->
    when (val ui = uiState) {
      ProjectDetailUiState.Loading -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues),
          contentAlignment = Alignment.Center
        ) {
          CircularProgressIndicator()
        }
      }

      is ProjectDetailUiState.Success -> {
        val now = remember { Clock.System.now() }
        val phaseStatsAll = remember(ui.project, now) { ui.project.allPhaseContent(now) }
        val phaseStatsCurrent = remember(phaseStatsAll, ui.project.currentPhase) {
          phaseStatsAll.firstOrNull { it.phase == ui.project.currentPhase }
        }
        ProjectDetailContent(
          project = ui.project,
          phaseStatsAll = phaseStatsAll,
          phaseStatsCurrent = phaseStatsCurrent,
          selectedView = selectedView,
          canGenerateMore = ui.canGenerateMoreInPhase,
          activeTaskLabel = activeTasksLabel,
          questionGenerationError = if (activeQuestionGeneration) {
            null
          } else {
            questionGenerationTaskError ?: ui.project.currentPhaseFailure
          },
          nextPhases = phaseSuggestions.orEmpty(),
          onViewSelected = { selectedView = it },
          onShuffle = { viewModel.shuffle() },
          onAskLater = { viewModel.askLater(it) },
          onIgnore = { viewModel.ignoreQuestion(projectId, it) },
          onUnignore = { viewModel.unignoreQuestion(projectId, it) },
          onAnswerClick = { selectedQuestion = it },
          onDeleteAnswer = { viewModel.saveAnswer(projectId, it.id, "", completed = false) },
          onGenerateMore = { viewModel.requestMoreQuestions(projectId) },
          onBeginWrapUp = { showPhaseAdvanceDialog = true },
          onEditNotes = { showNotesDialog = true },
          onEditProject = { showEditDialog = true },
          onExport = { showExportDialog = true },
          onChat = { chrome.navigate(alphainterplanetary.thinker.ui.navigation.AppRoute.ManualChat(projectId)) },
          onAddQuestion = { showAddQuestionDialog = true },
          modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
        )
      }

      is ProjectDetailUiState.Error -> {
        ProjectDetailError(
          message = ui.message,
          onRetry = { viewModel.loadProject(projectId) },
          modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
        )
      }
    }
  }

  if (showEditDialog) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project
    if (project != null) {
      EditProjectDialog(
        project = project,
        onDismiss = { showEditDialog = false },
        onSave = { title, synopsis, mode, renameTitleInContent ->
          viewModel.updateProject(projectId, title, synopsis, mode, renameTitleInContent)
          showEditDialog = false
          viewModel.loadProject(projectId)
          if (mode == ProjectUpdateMode.CLEAR || mode == ProjectUpdateMode.CLEAR_QUESTIONS) {
            selectedView = QuestionViewMode.Unanswered
          }
        },
        onRegenerateTitle = {
          viewModel.regenerateTitle(projectId)
          showEditDialog = false
        },
      )
    }
  }

  if (showNotesDialog) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project
    if (project != null) {
      ProjectNotesDialog(
        notes = project.notes,
        hintDismissed = notesHintDismissed,
        onDismissHint = { chrome.settings.dismissProjectNotesHint() },
        onDismiss = { showNotesDialog = false },
        onSave = { notes ->
          viewModel.updateProjectNotes(projectId, notes)
          showNotesDialog = false
        },
      )
    }
  }

  if (showAddQuestionDialog) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project
    AddQuestionDialog(
      onDismiss = { showAddQuestionDialog = false },
      onAdd = { questionText, answerText, completed ->
        viewModel.addManualQuestion(projectId, questionText, answerText, completed)
        showAddQuestionDialog = false
        if (completed && project != null) {
          scope.launch {
            val result = chrome.showMessage(
              text = "Added to ${project.currentPhase.label} and saved as answered.",
              actionLabel = "Show answered",
            )
            if (result == SnackbarResult.ActionPerformed) {
              selectedView = QuestionViewMode.Answered
            }
          }
        }
      },
    )
  }

  if (showPhaseAdvanceDialog) {
    val state = uiState
    if (state is ProjectDetailUiState.Success) {
      val nowDialog = remember { Clock.System.now() }
      val dialogStats =
        remember(state.project, nowDialog) { state.project.allPhaseContent(nowDialog) }
      PhaseAdvanceDialog(
        phaseStats = dialogStats,
        completedPhase = state.project.currentPhase,
        suggestions = phaseSuggestions.orEmpty(),
        suggestionsLoading = phaseSuggestions == null,
        onAdvance = { viewModel.requestPhaseAdvance(projectId, it) },
        onDismiss = { showPhaseAdvanceDialog = false },
      )
    }
  }

  // The near-limit choice. Its state lives in the view model rather than here
  // because the request behind it is parked there too: answering the question
  // has to know whether it was "get more questions" or a wrap-up into a
  // particular phase, and that is not something a composable can recover.
  contextPrompt?.let { prompt ->
    ContextCompactionDialog(
      check = prompt.check,
      onChoose = { viewModel.resolveContextPrompt(it) },
      onDismiss = { viewModel.dismissContextPrompt() },
    )
  }

  if (showExportDialog) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project
    if (project != null) {
      ExportConfigDialog(
        project = project,
        onDismiss = { showExportDialog = false },
        onViewExports = if (exports.isNotEmpty()) {
          {
            showExportDialog = false
            showExportLibrary = true
          }
        } else {
          null
        },
        onConfirm = { config ->
          showExportDialog = false
          showExportLibrary = true
          scope.launch {
            runCatching {
              appComponent.exportRepository.generateExport(project.id, config)
            }.onFailure { error ->
              chrome.showMessage(
                "Couldn't prepare export: ${error.message ?: "Unknown error"}"
              )
            }
          }
        },
      )
    }
  }

  if (showExportLibrary) {
    ExportLibraryDialog(
      exports = exports,
      showOpen = appComponent.exportRepository.supportsOpen,
      showShare = appComponent.exportRepository.supportsShare,
      showSave = saveExport.supported,
      saveLabel = saveExport.label,
      openCapability = { artifact -> appComponent.exportRepository.openCapabilityForExport(artifact.id) },
      onDismiss = { showExportLibrary = false },
      onShare = { artifact ->
        scope.launch {
          val ok = appComponent.exportRepository.shareExport(artifact.id)
          if (!ok) chrome.showMessage("Sharing isn't available on this platform")
        }
      },
      onSave = { saveExport(it) },
      onOpen = { artifact ->
        scope.launch {
          val ok = appComponent.exportRepository.openExport(artifact.id)
          if (!ok) chrome.showMessage("No app can open this file")
        }
      },
      onDelete = { artifact ->
        scope.launch {
          appComponent.exportRepository.deleteExport(artifact.id)
            .onFailure { chrome.showMessage(it.message ?: "Failed to delete prepared export") }
        }
      },
    )
  }

  val questionToShow = selectedQuestion
  if (questionToShow != null) {
    val project = (uiState as? ProjectDetailUiState.Success)?.project
    if (project != null) {
      AnswerDialog(
        question = questionToShow,
        phase = project.phaseForQuestion(questionToShow),
        onDismiss = { selectedQuestion = null },
        onResearch = { query -> viewModel.logResearchHandoff(projectId, query) },
        onExplain = { prompt ->
          chrome.chat.setDraft(alphainterplanetary.thinker.ui.tools.ChatScope.Project(projectId), prompt)
          chrome.chat.setExplainReturn(projectId, questionToShow.id)
          selectedQuestion = null
          chrome.navigate(alphainterplanetary.thinker.ui.navigation.AppRoute.ManualChat(projectId))
        },
        onAutoSave = { text, completed, questionText ->
          viewModel.saveAnswer(
            projectId,
            questionToShow.id,
            text,
            completed = completed,
            questionText = questionText,
          )
        },
        onResult = { result, text, questionText ->
          when (result) {
            AnswerDialogResult.Submitted -> {
              viewModel.saveAnswer(
                projectId,
                questionToShow.id,
                text,
                completed = true,
                questionText = questionText,
              )
            }

            AnswerDialogResult.SavedDraft -> {
              viewModel.saveAnswer(
                projectId,
                questionToShow.id,
                text,
                completed = false,
                questionText = questionText,
              )
            }

            AnswerDialogResult.DeletedAnswer -> {
              viewModel.saveAnswer(
                projectId,
                questionToShow.id,
                "",
                completed = false,
                questionText = questionText,
              )
            }

            AnswerDialogResult.Unignored -> {
              viewModel.unignoreQuestion(projectId, questionToShow.id, questionText = questionText)
            }
          }
          selectedQuestion = null
        }
      )
    }
  }
}

@Composable
private fun ProjectDetailContent(
  project: Project,
  phaseStatsAll: List<PhaseQuestions>,
  phaseStatsCurrent: PhaseQuestions?,
  selectedView: QuestionViewMode,
  canGenerateMore: Boolean,
  /** Short label of the active generation task(s), e.g. "Generating title…"; null when idle. */
  activeTaskLabel: String?,
  questionGenerationError: String?,
  nextPhases: List<Phase>,
  onViewSelected: (QuestionViewMode) -> Unit,
  onShuffle: () -> Unit,
  onAskLater: (String) -> Unit,
  onIgnore: (String) -> Unit,
  onUnignore: (String) -> Unit,
  onAnswerClick: (Question) -> Unit,
  onDeleteAnswer: (Question) -> Unit,
  onGenerateMore: () -> Unit,
  onBeginWrapUp: () -> Unit,
  onEditNotes: () -> Unit,
  onEditProject: () -> Unit,
  onExport: () -> Unit,
  onChat: () -> Unit,
  onAddQuestion: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showPhaseOverview by remember { mutableStateOf(false) }
  val phaseSummaries =
    remember(project, phaseStatsAll) { project.priorPhaseQuestions(phaseStatsAll) }
  // Round → phase resolved once for the whole screen: the sections below and
  // every row's card tint read the same lookup rather than each scanning rounds.
  val phaseForQuestion = remember(project) { project.phaseLookup() }
  val unansweredCount = remember(project) { project.unansweredCount }

  BoxWithConstraints(modifier = modifier) {
    val landscape = maxWidth > maxHeight
    if (landscape) {
      Row(modifier = Modifier.fillMaxSize()) {
        ProjectInfoPane(
          project = project,
          phaseSummaries = phaseSummaries,
          showPhaseOverview = showPhaseOverview,
          onShowPhaseOverviewChange = { showPhaseOverview = it },
          onEditNotes = onEditNotes,
          onEditProject = onEditProject,
          onExport = onExport,
          onChat = onChat,
          landscape = true,
          modifier = Modifier
            .weight(0.38f)
            .fillMaxHeight(),
        )
        VerticalDivider()
        QuestionPane(
          project = project,
          phaseStatsCurrent = phaseStatsCurrent,
          selectedView = selectedView,
          canGenerateMore = canGenerateMore,
          activeTaskLabel = activeTaskLabel,
          questionGenerationError = questionGenerationError,
          nextPhases = nextPhases,
          unansweredCount = unansweredCount,
          phaseForQuestion = phaseForQuestion,
          onViewSelected = onViewSelected,
          onShuffle = onShuffle,
          onAskLater = onAskLater,
          onIgnore = onIgnore,
          onUnignore = onUnignore,
          onAnswerClick = onAnswerClick,
          onDeleteAnswer = onDeleteAnswer,
          onGenerateMore = onGenerateMore,
          onBeginWrapUp = onBeginWrapUp,
          onAddQuestion = onAddQuestion,
          modifier = Modifier
            .weight(0.62f)
            .fillMaxHeight(),
        )
      }
    } else {
      Column(modifier = Modifier.fillMaxSize()) {
        ProjectInfoPane(
          project = project,
          phaseSummaries = phaseSummaries,
          showPhaseOverview = showPhaseOverview,
          onShowPhaseOverviewChange = { showPhaseOverview = it },
          onEditNotes = onEditNotes,
          onEditProject = onEditProject,
          onExport = onExport,
          onChat = onChat,
          landscape = false,
          modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider()
        QuestionPane(
          project = project,
          phaseStatsCurrent = phaseStatsCurrent,
          selectedView = selectedView,
          canGenerateMore = canGenerateMore,
          activeTaskLabel = activeTaskLabel,
          questionGenerationError = questionGenerationError,
          nextPhases = nextPhases,
          unansweredCount = unansweredCount,
          phaseForQuestion = phaseForQuestion,
          onViewSelected = onViewSelected,
          onShuffle = onShuffle,
          onAskLater = onAskLater,
          onIgnore = onIgnore,
          onUnignore = onUnignore,
          onAnswerClick = onAnswerClick,
          onDeleteAnswer = onDeleteAnswer,
          onGenerateMore = onGenerateMore,
          onBeginWrapUp = onBeginWrapUp,
          onAddQuestion = onAddQuestion,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}

@Composable
private fun ProjectInfoPane(
  project: Project,
  phaseSummaries: List<PhaseQuestions>,
  showPhaseOverview: Boolean,
  onShowPhaseOverviewChange: (Boolean) -> Unit,
  onEditNotes: () -> Unit,
  onEditProject: () -> Unit,
  onExport: () -> Unit,
  onChat: () -> Unit,
  landscape: Boolean,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier) {
    ProjectPhaseOverviewHeader(
      currentPhase = project.currentPhase,
      resolved = project.currentPhaseResolvedCount,
      total = project.currentPhaseQuestionCount,
      phaseSummaries = phaseSummaries,
      showPhaseOverview = showPhaseOverview,
      onShowPhaseOverviewChange = onShowPhaseOverviewChange,
    )

    ProjectActionButtons(
      onEditProject = onEditProject,
      onExport = onExport,
      onChat = onChat,
    )

    val notes = project.notes
    Text(
      text = if (notes.isNullOrBlank()) {
        "+ Add notes"
      } else {
        val wordCount = notesWordCount(notes)
        "Edit notes · $wordCount ${if (wordCount == 1) "word" else "words"}"
      },
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.primary,
      textDecoration = TextDecoration.Underline,
      modifier = Modifier
        .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.TightGap)
        .clickable(onClick = onEditNotes),
    )

    ProjectSynopsis(
      synopsis = project.synopsis,
      expanded = landscape,
      modifier = if (landscape) {
        Modifier
          .weight(1f)
          .fillMaxWidth()
      } else {
        Modifier.fillMaxWidth()
      },
    )
  }
}

@Composable
private fun ProjectActionButtons(
  onEditProject: () -> Unit,
  onExport: () -> Unit,
  onChat: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = Dimens.ScreenPadding),
    horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
  ) {
    OutlinedButton(
      onClick = onEditProject,
      modifier = Modifier.weight(1f),
    ) {
      Text("Edit Project")
    }
    OutlinedButton(
      onClick = onExport,
      modifier = Modifier.weight(1f),
    ) {
      Text("Export")
    }
    OutlinedButton(
      onClick = onChat,
    ) {
      Text("Chat")
    }
  }
}

@Composable
private fun ProjectPhaseOverviewHeader(
  currentPhase: Phase,
  resolved: Int,
  total: Int,
  phaseSummaries: List<PhaseQuestions>,
  showPhaseOverview: Boolean,
  onShowPhaseOverviewChange: (Boolean) -> Unit,
) {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = Dimens.SectionGap)
      .clickable(enabled = phaseSummaries.isNotEmpty()) { onShowPhaseOverviewChange(true) },
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(
        start = Dimens.ScreenPadding,
        end = Dimens.ScreenPadding,
      ),
    ) {
      PhaseSummaryRow(
        phase = currentPhase,
        resolved = resolved,
        total = total,
      )
      if (phaseSummaries.isNotEmpty()) {
        Spacer(modifier = Modifier.width(Dimens.TightGap))
        Icon(
          Icons.Default.ArrowDropDown,
          contentDescription = null,
          modifier = Modifier.size(Dimens.IconSizeSmall),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (phaseSummaries.isNotEmpty()) {
      DropdownMenu(
        expanded = showPhaseOverview,
        onDismissRequest = { onShowPhaseOverviewChange(false) },
      ) {
        phaseSummaries.forEach { summary ->
          DropdownMenuItem(
            text = {
              PhaseSummaryRow(
                phase = summary.phase,
                resolved = summary.resolved,
                total = summary.total,
                modifier = Modifier.fillMaxWidth(),
                endAligned = true,
              )
            },
            onClick = { onShowPhaseOverviewChange(false) },
          )
        }
      }
    }
  }
}

@Composable
private fun QuestionPane(
  project: Project,
  phaseStatsCurrent: PhaseQuestions?,
  selectedView: QuestionViewMode,
  canGenerateMore: Boolean,
  activeTaskLabel: String?,
  questionGenerationError: String?,
  nextPhases: List<Phase>,
  unansweredCount: Int,
  phaseForQuestion: (Question) -> Phase,
  onViewSelected: (QuestionViewMode) -> Unit,
  onShuffle: () -> Unit,
  onAskLater: (String) -> Unit,
  onIgnore: (String) -> Unit,
  onUnignore: (String) -> Unit,
  onAnswerClick: (Question) -> Unit,
  onDeleteAnswer: (Question) -> Unit,
  onGenerateMore: () -> Unit,
  onBeginWrapUp: () -> Unit,
  onAddQuestion: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier) {
    QuestionViewModeBar(
      selectedView = selectedView,
      onViewSelected = onViewSelected,
    )

    AnimatedContent(
      targetState = selectedView,
      transitionSpec = {
        fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 4 } togetherWith
          fadeOut(tween(200))
      },
      contentKey = { it },
      label = "FilterContent",
    ) { view ->
      // One filter+sort pass per (project, view). Everything below reads off
      // these: the visible rows, the phase sections, and the shuffle row's
      // remaining count. `applied` stays whole because the sections group it;
      // only the unanswered view trims to the visible batch.
      val applied = remember(project, view) { view.apply(project.questions) }
      val visibleQuestions = remember(applied, view) {
        if (view == QuestionViewMode.Unanswered) applied.take(UnansweredBatchSize) else applied
      }
      val sections = remember(applied, view) {
        view.sections(applied, phaseForQuestion)
      }
      val recommendedViews = remember(project, view) {
        view.recommendedViews(project.questions)
      }

      val showShuffle = remember(view, unansweredCount, canGenerateMore) {
        view == QuestionViewMode.Unanswered && (unansweredCount > UnansweredBatchSize || canGenerateMore)
        // With a full batch (more than 3 unanswered) shuffle rotates the
        // visible cards; when the batch is exhausted (<= 3 unanswered) the
        // same affordance becomes "synthesize a fresh batch" via the
        // follow-up generation task when the pool still has questions.
      }
      val allowAskLater = !(view == QuestionViewMode.Unanswered && unansweredCount <= UnansweredBatchSize)

      Box(modifier = Modifier.fillMaxSize()) {
        if (visibleQuestions.isEmpty()) {
          val unansweredGenerating = activeTaskLabel.takeIf { view == QuestionViewMode.Unanswered }
          val noQuestionsInPhase = (phaseStatsCurrent?.total ?: 0) == 0
          val unansweredGenerationError =
            questionGenerationError.takeIf { view == QuestionViewMode.Unanswered && unansweredGenerating == null }
          QuestionEmptyState(
            title = when {
              view == QuestionViewMode.Unanswered && noQuestionsInPhase && unansweredGenerating != null ->
                "Generating questions for this phase…"

              view == QuestionViewMode.Unanswered && noQuestionsInPhase && unansweredGenerating == null ->
                "No questions for this phase yet."

              else -> view.emptyMessage
            },
            subtitle = if (view == QuestionViewMode.Unanswered && noQuestionsInPhase && unansweredGenerating != null) {
              "Reading your project details and drafting a few starting questions. This can take about 30 seconds."
            } else {
              null
            },
            recommendedViews = recommendedViews,
            onViewSelected = onViewSelected,
            onGenerateMore = if (view == QuestionViewMode.Unanswered) onGenerateMore else null,
            canGenerateMore = view == QuestionViewMode.Unanswered && canGenerateMore,
            generatingLabel = unansweredGenerating,
            generationError = unansweredGenerationError,
            nextPhases = if (view == QuestionViewMode.Unanswered) nextPhases else emptyList(),
            onBeginWrapUp = if (view == QuestionViewMode.Unanswered) onBeginWrapUp else null,
            completedStats = phaseStatsCurrent,
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap)
          ) {
            if (sections.isNotEmpty()) {
              sections.forEach { section ->
                item(key = "phase-${section.phase.key}") {
                  PhaseSectionHeader(
                    phase = section.phase,
                    count = section.questions.size,
                    countLabel = view.resolvedCountLabel,
                  )
                }
                items(section.questions, key = { it.id }) { question ->
                  QuestionListRow(
                    project = project,
                    question = question,
                    view = view,
                    onAskLater = onAskLater,
                    onIgnore = onIgnore,
                    onUnignore = onUnignore,
                    onDeleteAnswer = onDeleteAnswer,
                    onAnswerClick = onAnswerClick,
                    phaseForQuestion = phaseForQuestion,
                    allowAskLater = allowAskLater,
                  )
                }
              }
            } else {
              items(visibleQuestions, key = { it.id }) { question ->
                QuestionListRow(
                  project = project,
                  question = question,
                  view = view,
                  onAskLater = onAskLater,
                  onIgnore = onIgnore,
                  onUnignore = onUnignore,
                  onDeleteAnswer = onDeleteAnswer,
                  onAnswerClick = onAnswerClick,
                  phaseForQuestion = phaseForQuestion,
                  allowAskLater = allowAskLater,
                )
              }
            }
            if (showShuffle) {
              val shuffleGenerates = unansweredCount <= UnansweredBatchSize
              item {
                ShuffleRow(
                  remainingCount = if (shuffleGenerates) null else unansweredCount - visibleQuestions.size,
                  generatingLabel = activeTaskLabel,
                  generateFresh = shuffleGenerates,
                  onClick = if (shuffleGenerates) onGenerateMore else onShuffle,
                )
              }
            }
            item(key = "add-question-fab-clearance") {
              Spacer(modifier = Modifier.height(Dimens.FabContentClearance))
            }
          }
        }

        FloatingActionButton(
          onClick = onAddQuestion,
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(Dimens.ScreenPadding),
        ) {
          Icon(Icons.Default.Add, contentDescription = "Add question")
        }
      }
    }
  }
}

@Composable
private fun QuestionListRow(
  project: Project,
  question: Question,
  view: QuestionViewMode,
  onAskLater: (String) -> Unit,
  onIgnore: (String) -> Unit,
  onUnignore: (String) -> Unit,
  onDeleteAnswer: (Question) -> Unit,
  onAnswerClick: (Question) -> Unit,
  phaseForQuestion: (Question) -> Phase,
  allowAskLater: Boolean = true,
) {
  val revealState = rememberSwipeRevealState()
  val phase = phaseForQuestion(question)
  val actions = listOfNotNull(
    view.startAction
      ?.takeIf { allowAskLater || view != QuestionViewMode.Unanswered }
      ?.bind {
        when (view) {
          QuestionViewMode.Unanswered -> onAskLater(question.id)
          QuestionViewMode.Answered,
          QuestionViewMode.Draft,
            -> onIgnore(question.id)

          QuestionViewMode.Ignored -> onUnignore(question.id)
        }
      },
    view.endAction
      ?.takeIf { it != view.startAction }
      ?.bind {
        when (view) {
          QuestionViewMode.Unanswered -> onIgnore(question.id)
          QuestionViewMode.Answered,
          QuestionViewMode.Draft,
            -> onDeleteAnswer(question)

          QuestionViewMode.Ignored -> onUnignore(question.id)
        }
      },
  )
  SwipeRevealFrame(
    state = revealState,
    actions = actions,
  ) { toggleReveal, unrevealOrRun ->
    QuestionItem(
      question = question,
      view = view,
      phase = phase,
      showPhasePill = view == QuestionViewMode.Unanswered && project.currentPhase != phase,
      onRevealActions = toggleReveal?.let { unrevealOrRun(it) },
      onAnswerClick = unrevealOrRun { onAnswerClick(question) },
    )
  }
}

@Composable
private fun QuestionEmptyState(
  title: String,
  subtitle: String? = null,
  recommendedViews: List<QuestionViewMode>,
  onViewSelected: (QuestionViewMode) -> Unit,
  onGenerateMore: (() -> Unit)?,
  canGenerateMore: Boolean,
  /** Non-null while a generation task is in flight; replaces the button. */
  generatingLabel: String?,
  generationError: String?,
  nextPhases: List<Phase>,
  onBeginWrapUp: (() -> Unit)?,
  completedStats: PhaseQuestions?,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier,
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier
        .verticalScroll(rememberScrollState())
        .padding(Dimens.EmptyStatePadding),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = title,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (subtitle != null) {
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Text(
          text = subtitle,
          textAlign = TextAlign.Center,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (generationError != null) {
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Text(
          text = "Couldn't generate questions.",
          textAlign = TextAlign.Center,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
        )
        Text(
          text = generationError,
          textAlign = TextAlign.Center,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (onGenerateMore != null) {
        Spacer(modifier = Modifier.height(Dimens.EmptyStateActionGap))
        if (generatingLabel != null) {
          SpinnerLabel(text = generatingLabel, expectedMs = 30_000L)
        } else if (canGenerateMore) {
          Button(onClick = onGenerateMore) {
            Text("Get more questions")
          }
        }
      }
      val hasPhaseQuestions = (completedStats?.total ?: 0) > 0
      if (onBeginWrapUp != null && nextPhases.isNotEmpty() && generatingLabel == null && hasPhaseQuestions) {
        Spacer(modifier = Modifier.height(Dimens.SectionGap))
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
          Column(
            modifier = Modifier.padding(
              horizontal = Dimens.ScreenPadding,
              vertical = Dimens.ScreenPadding,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(
              Dimens.ContentGap,
              Alignment.CenterVertically
            ),
          ) {
            if (completedStats != null) {
              CelebratedPhaseHeader(stats = completedStats)
              Text(
                text = "Answered ${completedStats.answered} of ${completedStats.total} over ${
                  formatDuration(
                    completedStats.spent
                  )
                }",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Button(onClick = onBeginWrapUp) {
              Text("Choose the next phase (${nextPhases.size} options)")
            }
          }
        }
      }
      if (recommendedViews.isNotEmpty()) {
        Spacer(modifier = Modifier.height(Dimens.SectionGap))
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Text(
            text = "You have questions in:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          recommendedViews.forEachIndexed { index, view ->
            if (index > 0) {
              Text(
                text = "•",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            TextButton(
              onClick = { onViewSelected(view) },
              contentPadding = PaddingValues(horizontal = Dimens.ButtonHorizontalPadding),
            ) {
              Text(
                text = view.displayName,
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CelebratedPhaseHeader(stats: PhaseQuestions) {
  val scale = remember { Animatable(CelebratedHeaderStartScale) }
  var showBurst by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    scale.animateTo(
      targetValue = 1f,
      animationSpec = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium / 2f,
      ),
    )
    showBurst = true
  }

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    PhaseBadgeCell(
      phase = stats.phase,
      burstVisible = showBurst,
      intensity = SubtleCheckIntensity,
      durationMs = SubtleCheckDurationMs,
      cellWidth = Dimens.ConfettiBurstWidth,
      modifier = Modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = scale.value.coerceAtMost(1f)
      },
    )
    Text(
      text = "${stats.phase.label} complete",
      textAlign = TextAlign.Center,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun ProjectDetailError(
  message: String,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  EmptyState(
    message = message,
    actionLabel = "Retry",
    onAction = onRetry,
    modifier = modifier,
  )
}

@Composable
private fun ProjectSynopsis(
  synopsis: String,
  modifier: Modifier = Modifier,
  expanded: Boolean = false,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(
        start = Dimens.ScreenPadding,
        end = Dimens.ScreenPadding,
        bottom = Dimens.ScreenPadding,
      ),
  ) {
    Text("Synopsis:", style = MaterialTheme.typography.titleSmall)
    ScrollableOverflowText(
      text = synopsis.normalizeInlineWhitespace(),
      collapsedMaxLines = if (expanded) Int.MAX_VALUE else 5,
      fillViewportHeight = expanded,
      style = MaterialTheme.typography.bodyMedium,
      modifier = if (expanded) {
        Modifier
          .fillMaxWidth()
          .weight(1f)
      } else {
        Modifier
      },
    )
  }
}

@Composable
private fun ShuffleRow(
  remainingCount: Int?,
  /** Non-null while a generation task is in flight: the row becomes the spinner-and-label. */
  generatingLabel: String?,
  generateFresh: Boolean,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = Dimens.ScreenPadding)
      .clip(MaterialTheme.shapes.medium)
      .clickable(enabled = generatingLabel == null, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      modifier = Modifier.padding(vertical = Dimens.ActionRowVerticalPadding),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (generatingLabel != null) {
        SpinnerLabel(text = generatingLabel, expectedMs = 30_000L)
      } else {
        Icon(
          Icons.Default.Shuffle,
          contentDescription = null,
          modifier = Modifier.size(Dimens.IconSizeMedium),
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(Dimens.IconLabelGap))
        Text(
          text = if (generateFresh) "Get fresh questions" else "Shuffle questions",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        if (!generateFresh && remainingCount != null && remainingCount > 0) {
          Text(
            text = " · $remainingCount more available",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

/**
 * The "phase pill + N of M completed" summary line, shared by the project
 * detail header (current phase) and the prior-phase overview popup so both
 * render exactly the same widget.
 */
@Composable
private fun PhaseSummaryRow(
  phase: Phase,
  resolved: Int,
  total: Int,
  modifier: Modifier = Modifier,
  endAligned: Boolean = false,
) {
  Row(
    modifier = modifier,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    PhasePill(phase = phase)
    if (endAligned) {
      Spacer(modifier = Modifier.weight(1f))
    } else {
      Spacer(modifier = Modifier.width(Dimens.LabelChipGap))
    }
    Text(
      text = "$resolved of $total completed",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/**
 * Stats for the phases the project has already entered, newest first, for the
 * current phase's overview popup. Only visited phases (those with a round) and
 * only phases before the current one are included — future phases never
 * appear. Counts mirror the current-phase summary line (resolved = answered or
 * ignored).
 */
private fun Project.priorPhaseQuestions(allStats: List<PhaseQuestions>): List<PhaseQuestions> {
  val currentOrder = currentPhase.order
  return allStats
    .filter { it.phase.order < currentOrder }
    .sortedByDescending { it.phase.order }
}

private fun notesWordCount(notes: String): Int =
  notes.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0
