package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.activitylog.ActivityRecord
import alphainterplanetary.thinker.activitylog.GenerationMetrics
import alphainterplanetary.thinker.di.AppComponent
import alphainterplanetary.thinker.engine.config.EngineAvailability.Unavailable
import alphainterplanetary.thinker.engine.config.EngineCatalog
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.repository.ExportRepository
import alphainterplanetary.thinker.repository.ProjectRepository
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.ui.navigation.AppRoute
import alphainterplanetary.thinker.ui.navigation.NavStack
import alphainterplanetary.thinker.ui.navigation.Navigation
import alphainterplanetary.thinker.ui.tools.ManualChatStore
import alphainterplanetary.thinker.ui.tools.ToolsViewModel
import alphainterplanetary.thinker.ui.viewmodel.EngineViewModel
import alphainterplanetary.thinker.ui.viewmodel.SettingsViewModel
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The settings subscreens reachable from the header flyout. Each is presented
 * as a modal sheet over the current screen (see `AppScaffold`).
 *
 * A sheet is an entry in the back stack rather than a route of its own, so back
 * closes it and a sheet that replaced another sheet returns to the one it came
 * from. What they are *not* is destinations in the sense the Activity Log is: a
 * sheet is always modal over whatever screen is beneath it, and opening one
 * never changes which screen that is.
 */
enum class ChromeSheet {
  /** The phase-color theme picker. */
  PhaseColors,

  /** The planning-backend picker, with last activity and connection editing. */
  Intelligence,

  /** The Task-Manager testing controls (artificial engine delay). */
  Testing,

  /** The tools index: activity log, task manager, export, and import. */
  Tools,

  /** Multi-project portable interchange export (selection and generate/save). */
  ExportProjects,

  /** Portable interchange import (pick, preview/validate, and apply). */
  ImportProjects,
}

/**
 * App-wide header state, owned by the navigation root and threaded into every
 * screen's `AppScaffold`.
 *
 * It exists because three things outlive any single screen: the open settings
 * sheet, the app-wide snackbar (so there is exactly one host), and the settings,
 * engine, and tools ViewModels — hoisted here so a long-running tool action's
 * progress survives navigating away from the screen that started it.
 *
 * It also carries the [stack], and delegates its [Navigation] API to it: a sheet
 * is an entry in the stack, so the flyout's rows and the header's status cluster
 * open one without knowing how the stack is stored, and back means the same
 * thing on every screen. The stack is the single owner of the logic — nothing
 * here mirrors its members; screens just say `chrome.navigate(...)` instead of
 * reaching through to it.
 *
 * It carries the one piece of live data the header reflects, the latest
 * activity, so the status dot can react to a failure. That flow is
 * `WhileSubscribed`; the nav root subscribes for the life of the app.
 */
@Stable
class AppChromeState internal constructor(
  /** The hoisted settings: the phase-color theme and failure announcement. */
  val settings: SettingsViewModel,
  /** The hoisted engines: selection, connection fields, instance CRUD. */
  val engines: EngineViewModel,
  /** The hoisted tools: the sample generator, the simulator, the engine delay. */
  val tools: ToolsViewModel,
  /** In-memory manual LLM chat history, kept until the app restarts. */
  val chat: ManualChatStore,
  /** Project data access for chrome-level flows (e.g. global export). */
  val projects: ProjectRepository,
  /** Export generation and file actions for chrome-level flows. */
  val exports: ExportRepository,
  /** Active generation tasks, so the chrome can show the global task bar. */
  val taskRunner: TaskRunner,
  /** The newest logged activity, or null on an empty log. */
  val latestActivity: StateFlow<ActivityRecord?>,
  /**
   * The status the chrome displays right now: the selected engine and the remote
   * connection settings, run through the pure [engineStatus] derivation.
   *
   * A [StateFlow] rather than a composable helper because it has exactly one
   * derivation for the app, not one per place that reads it. The header cluster,
   * the flyout row, and the Status sheet are all composed at once on every
   * screen, and each of them needs the status, so deriving it at each of them
   * built the same three slots three times per frame; the derivation now runs
   * once per change of the three settings it reads, and [AppScaffold] — which
   * owns all three of those call sites — is the single collector.
   */
  val engineStatus: StateFlow<EngineStatus>,
  /** Durable generation timing actuals (for averages/expectations). */
  val generationMetrics: GenerationMetrics,
  /**
   * The app's back stack, delegated onto the chrome as its [Navigation] surface
   * and otherwise private — the one owner of where the user is and how they got
   * there, reached only through the methods the chrome exposes.
   */
  private val stack: NavStack,
) : Navigation by stack {
  /** The app's single snackbar host (undo on ProjectDetail, tool results). */
  val snackbarHostState = SnackbarHostState()

  /**
   * Puts [projectId]'s detail in front of the user with nothing behind it but
   * the project list: any open sheet, any other screen, and the way in are all
   * gone, so back from the project returns to the list.
   *
   * For a destination the user is going to want regardless of where they were —
   * the project a simulator run just finished making. The run's own surface is
   * either long gone by the time it lands (a run is minutes of real latency) or
   * deliberately holding the result instead (see the tools'
   * `ToolsViewModel.OpenSimulatedProject`),
   * and reaching the project through a list that may not even be showing it —
   * the run deleted the previous one — is a worse outcome than losing the place
   * they were standing.
   */
  internal fun openProjectFromList(projectId: String) {
    stack.resetTo(AppRoute.ProjectDetail(projectId))
  }

  /**
   * Shows an app-wide message, optionally with an undo-style action, and waits
   * for the user to act or dismiss it (so a caller can commit on dismissal).
   */
  suspend fun showMessage(
    text: String,
    actionLabel: String? = null,
    duration: SnackbarDuration = SnackbarDuration.Short,
    withDismissAction: Boolean = false,
  ): SnackbarResult = snackbarHostState.showSnackbar(
    message = text,
    actionLabel = actionLabel,
    withDismissAction = withDismissAction,
    duration = duration,
  )
}

/**
 * Builds the root-owned [AppChromeState] for a navigation host. The single nav
 * root calls this, so the back stack survives process death along with the
 * hoisted settings and tools ViewModels and the activity flow.
 */
@Composable
fun rememberAppChromeState(appComponent: AppComponent): AppChromeState {
  val settings = remember(appComponent) {
    SettingsViewModel(
      settingsRepository = appComponent.settingsRepository,
    )
  }
  val engines = remember(appComponent) {
    EngineViewModel(
      engineRepository = appComponent.engineRepository,
      modelCatalog = appComponent.remoteModelCatalog,
      engineRegistry = appComponent.engineRegistry,
      scope = appComponent.appScope,
      settingsRepository = appComponent.settingsRepository,
      modelDownloader = appComponent.modelDownloader,
    )
  }
  val tools = remember(appComponent) {
    ToolsViewModel(
      settingsRepository = appComponent.settingsRepository,
      sampleProjectGenerator = appComponent.sampleProjectGenerator,
      projectSimulator = appComponent.projectSimulator,
      scope = appComponent.appScope,
      generationMetrics = appComponent.generationMetrics,
    )
  }
  val chat = remember(appComponent) {
    ManualChatStore(
      engineSelector = appComponent.engineSelector,
      projectRepository = appComponent.projectRepository,
      scope = appComponent.appScope,
      generationMetrics = appComponent.generationMetrics,
      engineRepository = appComponent.engineRepository,
    )
  }
  val latestActivity = remember(appComponent) {
    appComponent.activityLogger.latestActivity()
      .stateIn(
        scope = appComponent.appScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
      )
  }
  val status = remember(appComponent, engines) {
    engineStatusFlow(appComponent.engineRepository)
      .stateIn(
        scope = appComponent.appScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = engineStatus(
          ref = engines.selectedRef.value,
          instance = null,
          availability = Unavailable("Loading..."),
        ),
      )
  }
  val stack = rememberSaveable(saver = NavStack.Saver) { NavStack() }
  val generationMetrics = remember(appComponent) { appComponent.generationMetrics }
  return remember(
    appComponent,
    settings,
    engines,
    tools,
    chat,
    latestActivity,
    status,
    stack,
    generationMetrics,
  ) {
    AppChromeState(
      settings = settings,
      engines = engines,
      tools = tools,
      chat = chat,
      projects = appComponent.projectRepository,
      exports = appComponent.exportRepository,
      taskRunner = appComponent.taskRunner,
      latestActivity = latestActivity,
      engineStatus = status,
      generationMetrics = generationMetrics,
      stack = stack,
    )
  }
}

/**
 * The status flow behind [AppChromeState.engineStatus]: one derivation per
 * change of the selected [EngineRef] or of the instance list it is resolved
 * against.
 *
 * Extracted from `rememberAppChromeState` so the re-derivation contract can be
 * tested without a composition: whenever the selection changes, or any field of
 * any instance changes (which re-derives availability too), a fresh
 * [EngineStatus] is emitted — nothing is cached across emissions, so a stale
 * status cannot outlive the configuration it describes.
 */
internal fun engineStatusFlow(engineRepository: EngineRepository): Flow<EngineStatus> =
  combine(
    engineRepository.selected,
    engineRepository.instances,
  ) { ref, instances ->
    val instance = if (ref is EngineRef.Instance) {
      instances.find { it.id == ref.id }
    } else null

    // Resolve availability from the catalog using the current repository state
    val entry = EngineCatalog.entries(instances).find { it.ref == ref }
    val availability = entry?.availability(engineRepository) ?: Unavailable("Unknown engine")

    engineStatus(ref, instance, availability)
  }

/**
 * Raises [ChromeSheet.Intelligence] over the app's first frames when no engine
 * has ever been chosen or run (ENGINE-CONFIG-PLAN.md 3d).
 *
 * The trigger is [EngineRepository.firstRunPending] — a pure function of the
 * `engine_selection_state` rows, with no separate first-run flag — and it starts false,
 * so this waits for the store to load and can only fire on truth. The first
 * frame that sees it marks it seen, which writes the default selection's
 * `engine_selection_state` row: from then on the trigger is false, so closing the picker
 * without choosing is final.
 *
 * This is not an onboarding gate. It raises the same picker every later
 * engine change uses (Decision 3), and it stands aside for any sheet already
 * up — a failure announced first keeps the top of the stack — leaving the
 * pending flag set for the next frame that can answer it.
 */
@Composable
internal fun AppChromeState.OpenPickerOnFirstRun() {
  val pending by engines.firstRunPending.collectAsState()

  LaunchedEffect(pending, sheet) {
    if (!pending || sheet != null) return@LaunchedEffect
    engines.markFirstRunSeen()
    openSheet(ChromeSheet.Intelligence)
  }
}

