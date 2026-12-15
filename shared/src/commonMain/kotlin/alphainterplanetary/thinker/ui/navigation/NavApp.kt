package alphainterplanetary.thinker.ui.navigation

import alphainterplanetary.thinker.di.AppComponent
import alphainterplanetary.thinker.ui.chrome.AnnounceFailures
import alphainterplanetary.thinker.ui.chrome.OpenPickerOnFirstRun
import alphainterplanetary.thinker.ui.chrome.rememberAppChromeState
import alphainterplanetary.thinker.ui.components.GenerationTaskBar
import alphainterplanetary.thinker.ui.screens.ActivityLogScreen
import alphainterplanetary.thinker.ui.screens.ManualChatScreen
import alphainterplanetary.thinker.ui.screens.ProjectDetailScreen
import alphainterplanetary.thinker.ui.screens.ProjectListScreen
import alphainterplanetary.thinker.ui.screens.SimulatorScreen
import alphainterplanetary.thinker.ui.screens.TaskManagerScreen
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.tools.OpenSimulatedProject
import alphainterplanetary.thinker.ui.viewmodel.ActivityLogViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The app's one navigation root, on every target.
 *
 * It reads the top of the back stack and renders that route, and every way out —
 * a screen's back arrow, the flyout's Tools rows, a sheet's close glyph, the
 * platform's own back event — goes through the same stack, so where "back" lands
 * is one decision in one place. Settings sheets are stack entries too, so back
 * closes a sheet before it leaves a screen.
 *
 * This replaced a hand-rolled single-slot route variable (every non-Android
 * target) *and* a Jetpack Navigation graph (Android), which between them meant
 * two roots to keep in step and a real stack on only one platform. Adding a
 * destination now means adding a branch here and nothing else.
 *
 * It is also where a generation failure is announced, and where a finished
 * simulator run takes the user to the project it created, because being the
 * only always-composed screen is exactly the property both need: they are facts
 * about work that outlives the screen it started on. See
 * `AppChromeState.AnnounceFailures` and `ToolsViewModel.OpenSimulatedProject`.
 */
@Composable
internal fun NavApp(appComponent: AppComponent) {
  val chrome = rememberAppChromeState(appComponent)
  val route = chrome.route

  // Failures are announced from here rather than from the screen they happen on:
  // the nav root is the one place that outlives every screen, so a failure is
  // raised once per activity no matter how often its project is re-entered.
  chrome.AnnounceFailures()

  // And the first-run picker is raised from here for the same reason: it is a
  // fact about the store, not about the screen the user happens to launch into.
  chrome.OpenPickerOnFirstRun()

  // Likewise the jump to a finished simulation's project: the run started in a
  // settings sheet and ends minutes later, usually on some other screen. The
  // decision and the handled-id ledger are the simulator tool's; the nav root
  // supplies only where the user is and how to get them to the project.
  chrome.tools.OpenSimulatedProject(
    route = route,
    onOpenProject = chrome::openProjectFromList,
  )

  // A best-effort safety backup. Distinct .thinker files named with timestamps
  // let recovery discover them by name/metadata (no DB rows), so a destructive
  // schema rebuild doesn't erase the only copy.
  LaunchedEffect(Unit) {
    runCatching { appComponent.exportRepository.maybeCreateAutomaticBackup() }
  }

  // Hardware/gesture back pops the same stack the app bar's arrow does, so a
  // back gesture closes a sheet when one is up and otherwise returns to the
  // screen the current one was opened from. Disabled at the root, where there is
  // nothing to pop, so the platform's own leave-the-app behavior still runs.
  PlatformBackHandler(enabled = chrome.canGoBack) { chrome.goBack() }

  Box(modifier = Modifier.fillMaxSize()) {
    // Keyed on the route so that leaving a screen disposes it and coming back
    // builds a new one — which is what the screens' own effects rely on to
    // reload, and what drops a screen's dialogs, menus and header flyout along
    // with it. Two projects are two keys, so a jump from one into another (the
    // simulator's) cannot leave the first one's dialogs up over the second.
    key(route) {
      when (route) {
        AppRoute.ProjectList -> {
          ProjectListScreen(
            appComponent = appComponent,
            chrome = chrome,
            onProjectClick = { chrome.navigate(AppRoute.ProjectDetail(it.id)) },
            onProjectCreated = { chrome.navigate(AppRoute.ProjectDetail(it.id)) },
          )
        }

        is AppRoute.ProjectDetail -> {
          ProjectDetailScreen(
            appComponent = appComponent,
            chrome = chrome,
            projectId = route.projectId,
          )
        }

        AppRoute.TaskManager -> {
          TaskManagerScreen(
            appComponent = appComponent,
            chrome = chrome,
          )
        }

        AppRoute.Simulator -> {
          SimulatorScreen(chrome = chrome)
        }

        AppRoute.ManualChat -> {
          ManualChatScreen(chrome = chrome)
        }

        AppRoute.ActivityLog -> {
          val vm = remember {
            ActivityLogViewModel(
              appComponent.activityLogger,
              appComponent.projectRepository,
              appComponent.appScope
            )
          }
          ActivityLogScreen(
            viewModel = vm,
            chrome = chrome,
          )
        }
      }
    }

    // The floating task bar would sit on top of a settings sheet's content, so
    // it yields while one is open. The simulator and manual chat yield it too:
    // they have their own bottom UI, and a bar over it is one more thing to
    // dismiss or work around.
    if (route != AppRoute.TaskManager &&
      route != AppRoute.Simulator &&
      route != AppRoute.ManualChat &&
      !chrome.isSheetOpen
    ) {
      GenerationTaskBar(
        taskRunner = appComponent.taskRunner,
        onTaskManagerClick = { chrome.navigate(AppRoute.TaskManager) },
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(
            horizontal = Dimens.ScreenPadding,
            vertical = Dimens.ScreenPadding,
          ),
      )
    }
  }
}
