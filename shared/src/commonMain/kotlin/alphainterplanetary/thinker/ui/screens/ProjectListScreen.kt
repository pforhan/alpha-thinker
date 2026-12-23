package alphainterplanetary.thinker.ui.screens

import alphainterplanetary.thinker.database.ProjectFilter
import alphainterplanetary.thinker.di.AppComponent
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.tasks.GenerationTask
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.ui.chrome.AppChromeState
import alphainterplanetary.thinker.ui.chrome.AppScaffold
import alphainterplanetary.thinker.ui.chrome.ChromeSheet
import alphainterplanetary.thinker.ui.components.CreateProjectDialog
import alphainterplanetary.thinker.ui.components.EmptyState
import alphainterplanetary.thinker.ui.components.ExportConfigDialog
import alphainterplanetary.thinker.ui.components.ExportLibraryDialog
import alphainterplanetary.thinker.ui.components.GenerationProblemKind
import alphainterplanetary.thinker.ui.components.PhaseBadge
import alphainterplanetary.thinker.ui.components.PhaseCard
import alphainterplanetary.thinker.ui.components.SpinnerLabel
import alphainterplanetary.thinker.ui.components.SwipeAction
import alphainterplanetary.thinker.ui.components.SwipeActionStyle
import alphainterplanetary.thinker.ui.components.SwipeRevealFrame
import alphainterplanetary.thinker.ui.components.activeTaskSummary
import alphainterplanetary.thinker.ui.components.generationProblemKind
import alphainterplanetary.thinker.ui.components.rememberSwipeRevealState
import alphainterplanetary.thinker.ui.format.UntitledProjectLabel
import alphainterplanetary.thinker.ui.navigation.PlatformBackHandler
import alphainterplanetary.thinker.ui.platform.rememberExportSaveAction
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.viewmodel.ProjectListUiState
import alphainterplanetary.thinker.ui.viewmodel.ProjectListViewModel
import alphainterplanetary.thinker.util.formatTokens
import alphainterplanetary.thinker.util.normalizeWhitespace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(
  appComponent: AppComponent,
  chrome: AppChromeState,
  onProjectClick: (Project) -> Unit,
  onProjectCreated: (Project) -> Unit,
) {
  var showCreateDialog by remember { mutableStateOf(false) }
  var projectToExport by remember { mutableStateOf<Project?>(null) }
  var projectForExportLibrary by remember { mutableStateOf<Project?>(null) }
  var projectIdsToDeletePermanently by remember { mutableStateOf<List<String>>(emptyList()) }
  val scope = rememberCoroutineScope()
  val exportConfigProjectId = projectToExport?.id
  val exportConfigExports by if (exportConfigProjectId != null) {
    appComponent.exportRepository.observeExports(exportConfigProjectId).collectAsState(emptyList())
  } else {
    remember { mutableStateOf(emptyList()) }
  }
  val exportLibraryProjectId = projectForExportLibrary?.id
  val exportLibraryExports by if (exportLibraryProjectId != null) {
    appComponent.exportRepository.observeExports(exportLibraryProjectId).collectAsState(emptyList())
  } else {
    remember { mutableStateOf(emptyList()) }
  }
  val saveExport = rememberExportSaveAction(appComponent.exportRepository) { message ->
    scope.launch { chrome.showMessage(message) }
  }

  val viewModel = remember {
    ProjectListViewModel(
      appComponent.projectRepository,
      appComponent.taskRunner,
      appComponent.projectWrites,
      appComponent.appScope,
    )
  }

  DisposableEffect(Unit) {
    onDispose { viewModel.close() }
  }

  LaunchedEffect(Unit) {
    viewModel.loadProjects()
  }

  val uiState by viewModel.uiState.collectAsState()
  val createdProject by viewModel.createdProject.collectAsState()
  val tasks by viewModel.tasks.collectAsState()
  val filter by viewModel.filter.collectAsState()
  val deletedProjectCount by viewModel.deletedProjectCount.collectAsState()
  var selectedTrashIds by remember { mutableStateOf(setOf<String>()) }
  var autoBackupCount by remember { mutableStateOf(0) }
  LaunchedEffect(Unit) {
    autoBackupCount = runCatching { appComponent.exportRepository.listAutoBackups().size }.getOrDefault(0)
  }
  val activeTasksByProject = remember(tasks) {
    tasks.filter { it.isActive }.groupBy { it.projectId }
  }
  // A failure is worth a marker on the card: the list is where the user is when
  // generation comes up empty, and a project with no questions and no
  // explanation just looks idle. The marker is the route to the engine status
  // sheet, which is where the engine's own explanation of the failure lives —
  // the retry stays on the project itself, so nothing about the engine reaches
  // into a project.
  val problemsByProject = remember(tasks, uiState) {
    (uiState as? ProjectListUiState.Success)
      ?.projects
      ?.associate { project -> project.id to generationProblemKind(project, tasks) }
      .orEmpty()
  }

  LaunchedEffect(createdProject) {
    val project = createdProject
    if (project != null) {
      viewModel.consumeCreatedProject()
      onProjectCreated(project)
    }
  }

  LaunchedEffect(filter) {
    selectedTrashIds = emptySet()
  }

  LaunchedEffect(deletedProjectCount, filter) {
    if (deletedProjectCount == 0 && filter == ProjectFilter.Deleted) {
      viewModel.setFilter(ProjectFilter.Active)
    }
  }

  val showingTrash = filter == ProjectFilter.Deleted
  PlatformBackHandler(enabled = showingTrash && !chrome.isSheetOpen) {
    viewModel.setFilter(ProjectFilter.Active)
  }
  AppScaffold(
    title = { Text(if (showingTrash) "Trash" else "Alpha Thinker") },
    chrome = chrome,
    backEnabled = showingTrash,
    onBack = { viewModel.setFilter(ProjectFilter.Active) },
    actions = {
      if (deletedProjectCount > 0 && !showingTrash) {
        IconButton(onClick = { viewModel.setFilter(ProjectFilter.Deleted) }) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Default.Delete,
              contentDescription = "View trash, $deletedProjectCount items",
            )
            Text(
              text = deletedProjectCount.coerceAtMost(9).toString(),
              style = MaterialTheme.typography.labelSmall,
              color = Color.Black,
              modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = (-1).dp),
            )
          }
        }
      }
    },
    floatingActionButton = {
      if (!showingTrash) {
        FloatingActionButton(onClick = { showCreateDialog = true }) {
          Icon(Icons.Default.Add, contentDescription = "Add Project")
        }
      }
    }
  ) { paddingValues ->
    Box(modifier = Modifier.padding(paddingValues)) {
      when (val ui = uiState) {
        ProjectListUiState.Loading -> {
          ProjectListLoading()
        }

        is ProjectListUiState.Success -> {
          val visibleIds = ui.projects.map { it.id }.toSet()
          val selectedVisibleIds = selectedTrashIds intersect visibleIds
          ProjectListSuccess(
            projects = ui.projects,
            activeTasksByProject = activeTasksByProject,
            problemsByProject = problemsByProject,
            filter = filter,
            selectedIds = selectedVisibleIds,
            onToggleSelected = { id ->
              selectedTrashIds =
                if (id in selectedTrashIds) selectedTrashIds - id else selectedTrashIds + id
            },
            onSelectAll = { selectedTrashIds = ui.projects.map { it.id }.toSet() },
            onUnselectAll = { selectedTrashIds = emptySet() },
            onRestoreSelected = {
              val ids = selectedVisibleIds.toList()
              if (ids.isNotEmpty()) {
                scope.launch {
                  viewModel.restoreSoftDeletedProjects(ids).join()
                  selectedTrashIds = emptySet()
                }
              }
            },
            onDeleteSelected = {
              val ids = selectedVisibleIds.toList()
              if (ids.isNotEmpty()) {
                projectIdsToDeletePermanently = ids
              }
            },
            onOpenEngineStatus = { chrome.openSheet(ChromeSheet.Intelligence) },
            onProjectClick = onProjectClick,
            onCreateClick = { showCreateDialog = true },
            onExportProject = { projectToExport = it },
            onDeleteProject = { project ->
              scope.launch {
                viewModel.softDeleteProject(project.id).join()
                if (uiState is ProjectListUiState.Error) return@launch
                val result = chrome.showMessage(
                  text = "\"${
                    project.title.normalizeWhitespace().take(50).ifBlank { UntitledProjectLabel }
                  }\" moved to Trash.",
                  actionLabel = "Undo",
                  withDismissAction = true,
                  duration = androidx.compose.material3.SnackbarDuration.Indefinite,
                )
                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                  viewModel.restoreSoftDeletedProject(project.id)
                }
              }.let {}
            },
            onRecoverBackup = if (autoBackupCount > 0) {
              { chrome.openSheet(ChromeSheet.ImportProjects) }
            } else {
              null
            },
          )
        }

        is ProjectListUiState.Error -> {
          ProjectListError(
            message = ui.message,
            onRetry = { viewModel.loadProjects() },
          )
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateProjectDialog(
      onDismiss = { showCreateDialog = false },
      onCreate = { title, synopsis ->
        if (synopsis.isNotBlank()) {
          viewModel.createProject(synopsis, title.ifBlank { null })
        }
        showCreateDialog = false
      }
    )
  }

  if (projectIdsToDeletePermanently.isNotEmpty()) {
    AlertDialog(
      onDismissRequest = { projectIdsToDeletePermanently = emptyList() },
      title = { Text("Delete permanently?") },
      text = {
        Text("This permanently deletes the selected project(s) and their exports. This cannot be undone.")
      },
      confirmButton = {
        TextButton(onClick = {
          val ids = projectIdsToDeletePermanently
          projectIdsToDeletePermanently = emptyList()
          scope.launch {
            viewModel.permanentlyDeleteProjects(ids).join()
            selectedTrashIds = selectedTrashIds - ids.toSet()
          }
        }) {
          Text("Delete permanently")
        }
      },
      dismissButton = {
        TextButton(onClick = { projectIdsToDeletePermanently = emptyList() }) {
          Text("Cancel")
        }
      },
    )
  }

  projectToExport?.let { project ->
    ExportConfigDialog(
      project = project,
      onDismiss = { projectToExport = null },
      onViewExports = if (exportConfigExports.isNotEmpty()) {
        {
          projectToExport = null
          projectForExportLibrary = project
        }
      } else {
        null
      },
      onConfirm = { config ->
        projectToExport = null
        projectForExportLibrary = project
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

  projectForExportLibrary?.let { project ->
    ExportLibraryDialog(
      exports = exportLibraryExports,
      showOpen = appComponent.exportRepository.supportsOpen,
      showShare = appComponent.exportRepository.supportsShare,
      showSave = saveExport.supported,
      saveLabel = saveExport.label,
      openCapability = { artifact -> appComponent.exportRepository.openCapabilityForExport(artifact.id) },
      onDismiss = { projectForExportLibrary = null },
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
}

@Composable
private fun ProjectListLoading() {
  Box(
    modifier = Modifier.fillMaxSize(),
    contentAlignment = Alignment.Center,
  ) {
    CircularProgressIndicator()
  }
}

@Composable
private fun ProjectListItem(
  project: Project,
  activeTasks: List<GenerationTask>,
  /** The generation failure to mark, or null when there is nothing to act on. */
  problem: GenerationProblemKind?,
  onOpenEngineStatus: () -> Unit,
  onClick: () -> Unit,
  onExport: () -> Unit,
  onDelete: () -> Unit,
) {
  val revealState = rememberSwipeRevealState()
  val actions = listOf(
    SwipeAction("Export", Icons.Default.IosShare, SwipeActionStyle.AskLater, onExport),
    SwipeAction("Trash", Icons.Default.Delete, SwipeActionStyle.Delete, onDelete),
  )
  SwipeRevealFrame(
    state = revealState,
    actions = actions,
  ) { toggleReveal, unrevealOrRun ->
    PhaseCard(
      phase = project.currentPhase,
      onClick = unrevealOrRun(onClick),
    ) {
      Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
          val titleGenerating = project.title.isBlank() &&
            activeTasks.any { it.kind == TaskKind.TitleRecommendation }
          Text(
            // A title that never landed would otherwise render the card blank;
            // the marker below carries the reason and the detail screen the fix.
            text = if (titleGenerating) {
              "Generating title…"
            } else {
              project.title.normalizeWhitespace().ifBlank { UntitledProjectLabel }
            },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.width(Dimens.LabelChipGap))
          PhaseBadge(
            phase = project.currentPhase,
            progressPercent = project.currentPhaseCompletionPercent,
          )
          Spacer(modifier = Modifier.width(Dimens.LabelChipGap))
          Text(
            text = "≈" + formatTokens(project.estimatedContentTokens),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        if (activeTasks.isNotEmpty()) {
          ActiveTaskChip(tasks = activeTasks)
          Spacer(modifier = Modifier.height(Dimens.ContentGap))
        } else if (problem != null) {
          GenerationProblemChip(kind = problem, onClick = onOpenEngineStatus)
          Spacer(modifier = Modifier.height(Dimens.ContentGap))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = project.synopsis.normalizeWhitespace(),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          if (toggleReveal != null) {
            IconButton(onClick = unrevealOrRun(toggleReveal)) {
              Icon(Icons.Default.MoreVert, contentDescription = "Project actions")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ProjectListSuccess(
  projects: List<Project>,
  activeTasksByProject: Map<String, List<GenerationTask>>,
  /** Per-project generation failures, absent where the project is fine. */
  problemsByProject: Map<String, GenerationProblemKind?>,
  filter: ProjectFilter,
  selectedIds: Set<String>,
  onToggleSelected: (String) -> Unit,
  onSelectAll: () -> Unit,
  onUnselectAll: () -> Unit,
  onRestoreSelected: () -> Unit,
  onDeleteSelected: () -> Unit,
  onProjectClick: (Project) -> Unit,
  onOpenEngineStatus: () -> Unit,
  onCreateClick: () -> Unit,
  onExportProject: (Project) -> Unit,
  onDeleteProject: (Project) -> Unit,
  onRecoverBackup: (() -> Unit)? = null,
) {
  Column(modifier = Modifier.fillMaxSize()) {
    if (filter == ProjectFilter.Deleted) {
      TrashActionsRow(
        selectedCount = selectedIds.size,
        totalCount = projects.size,
        onSelectAll = onSelectAll,
        onUnselectAll = onUnselectAll,
        onRestore = onRestoreSelected,
        onDeletePermanently = onDeleteSelected,
      )
    }

    if (projects.isEmpty()) {
      val canRecover = filter != ProjectFilter.Deleted && onRecoverBackup != null
      EmptyState(
        message = if (filter == ProjectFilter.Deleted) "Trash is empty." else "No projects yet.",
        actionLabel = if (filter == ProjectFilter.Deleted) null else "Create your first project",
        actionSupporting = if (filter == ProjectFilter.Deleted) null else "Start a new planning project.",
        onAction = if (filter == ProjectFilter.Deleted) ({}) else onCreateClick,
        secondaryActionLabel = if (canRecover) "Recover backup" else null,
        secondaryActionSupporting = if (canRecover) "A local automatic backup was found." else null,
        onSecondaryAction = if (canRecover) onRecoverBackup else null,
      )
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        items(projects, key = { it.id }) { project ->
          if (filter == ProjectFilter.Deleted) {
            TrashProjectRow(
              project = project,
              selected = project.id in selectedIds,
              onToggleSelected = { onToggleSelected(project.id) },
            )
          } else {
            ProjectListItem(
              project = project,
              activeTasks = activeTasksByProject[project.id].orEmpty(),
              problem = problemsByProject[project.id],
              onOpenEngineStatus = onOpenEngineStatus,
              onClick = { onProjectClick(project) },
              onExport = { onExportProject(project) },
              onDelete = { onDeleteProject(project) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TrashActionsRow(
  selectedCount: Int,
  totalCount: Int,
  onSelectAll: () -> Unit,
  onUnselectAll: () -> Unit,
  onRestore: () -> Unit,
  onDeletePermanently: () -> Unit,
) {
  val hasSelection = selectedCount > 0
  val allSelected = totalCount > 0 && selectedCount == totalCount
  Row(
    horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.padding(bottom = Dimens.ContentGap),
  ) {
    TextButton(onClick = if (allSelected) onUnselectAll else onSelectAll) {
      Text(if (allSelected) "Unselect all" else "Select all")
    }
    Spacer(modifier = Modifier.weight(1f))
    TextButton(onClick = onRestore, enabled = hasSelection) {
      Text("Restore")
    }
    TextButton(onClick = onDeletePermanently, enabled = hasSelection) {
      Text("Delete permanently")
    }
  }
}

@Composable
private fun TrashProjectRow(
  project: Project,
  selected: Boolean,
  onToggleSelected: () -> Unit,
) {
  PhaseCard(phase = project.currentPhase, onClick = onToggleSelected) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Checkbox(checked = selected, onCheckedChange = { onToggleSelected() })
      Spacer(modifier = Modifier.width(Dimens.IconLabelGap))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = project.title.normalizeWhitespace().ifBlank { UntitledProjectLabel },
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Text(
          text = project.synopsis.normalizeWhitespace(),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun ActiveTaskChip(tasks: List<GenerationTask>) {
  // Same wording as the floating task bar, so a card and the bar never describe
  // the same work two different ways. Non-null: the caller only shows this chip
  // when the project has active tasks.
  SpinnerLabel(
    text = activeTaskSummary(tasks).orEmpty(),
    textStyle = MaterialTheme.typography.labelSmall,
    textColor = MaterialTheme.colorScheme.primary,
    expectedMs = 30_000L,
  )
}

@Composable
private fun GenerationProblemChip(kind: GenerationProblemKind, onClick: () -> Unit) {
  // Tappable into the engine status sheet, which is where the engine's account of
  // the failure is — and one row from the picker. The card's own tap target still
  // opens the project, where the retry lives, so the marker and the card lead to
  // two different places by design: this one explains, that one fixes.
  Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier
      .clip(MaterialTheme.shapes.small)
      .clickable(onClick = onClick),
  ) {
    Icon(
      imageVector = Icons.Default.Warning,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.error,
      modifier = Modifier.size(Dimens.ProgressIndicatorSize),
    )
    Spacer(modifier = Modifier.width(Dimens.IconLabelGap))
    Text(
      text = kind.headline,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.error,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun ProjectListError(
  message: String,
  onRetry: () -> Unit,
) {
  EmptyState(
    message = message,
    actionLabel = "Retry",
    onAction = onRetry,
  )
}
