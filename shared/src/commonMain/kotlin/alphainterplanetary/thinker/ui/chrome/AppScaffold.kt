package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.ui.components.GenerationTaskBar
import alphainterplanetary.thinker.ui.navigation.AppRoute
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier

/**
 * The app's one screen chrome: the `Scaffold` and `TopAppBar` every screen
 * shares, so the header looks and behaves identically everywhere and the
 * app-wide pieces (status cluster, settings flyout, settings sheets) have a
 * single place to live.
 *
 * A screen supplies only what is specific to it: its [title] slot, whether to
 * offer back ([backEnabled], which defaults to `chrome.canGoBack` so the root
 * screen has no navigation icon), any [actions] of its own, a
 * [floatingActionButton] if it has one, and its content. The back action itself
 * is never supplied: it is always `chrome.goBack()`, the same stack the
 * platform's back gesture pops. The icon is hidden while a settings sheet is
 * open: the sheet overlays the bar and provides its own close/back control, so a
 * scaffold arrow behind it would be visible but confusing.
 * The bar's order is fixed — navigation icon, title, the screen's actions, the
 * status cluster, the flyout button — so the chrome's controls are the trailing
 * edge on every screen.
 *
 * The snackbar host is the chrome's ([AppChromeState.snackbarHostState]), not the
 * screen's, so an app has exactly one snackbar and a message outlives the screen
 * that raised it.
 */
@Composable
fun AppScaffold(
  title: @Composable () -> Unit,
  chrome: AppChromeState,
  modifier: Modifier = Modifier,
  backEnabled: Boolean = chrome.canGoBack,
  onBack: () -> Unit = { chrome.goBack() },
  actions: @Composable RowScope.() -> Unit = {},
  floatingActionButton: @Composable () -> Unit = {},
  content: @Composable (PaddingValues) -> Unit,
) {
  val status by chrome.engineStatus.collectAsState()
  val showManualChatHint by chrome.engines.showManualChatHint.collectAsState()
  val showBack = backEnabled && !chrome.isSheetOpen
  val showHint = showManualChatHint && chrome.sheet != ChromeSheet.Intelligence

  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = title,
        navigationIcon = {
          if (showBack) {
            IconButton(onClick = onBack) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
          }
        },
        actions = {
          actions()
          // After the screen's own actions and immediately before the flyout,
          // so the status always lands in the same spot next to the settings
          // button rather than shifting around per screen.
          StatusCluster(
            status = status,
            onClick = { chrome.openSheet(ChromeSheet.Intelligence) },
          )
          // Last, so the chrome's own controls read as the bar's trailing edge
          // on every screen rather than shifting around per screen.
          SettingsFlyoutButton(
            chrome = chrome,
            status = status,
            showManualChatHint = showHint,
            onDismissManualChatHint = chrome.engines::dismissManualChatHint,
          )
        },
      )
    },
    bottomBar = {
      // Owned by the Scaffold (not an overlay) so Scaffold can lift the FAB and
      // snackbar above it. Hidden on screens that have their own bottom UI and
      // while a settings sheet is open (the sheet's scrim covers the screen).
      val route = chrome.route
      val showTaskBar = route != AppRoute.TaskManager &&
        route != AppRoute.Simulator &&
        route !is AppRoute.ManualChat &&
        !chrome.isSheetOpen
      if (showTaskBar) {
        GenerationTaskBar(
          taskRunner = chrome.taskRunner,
          onTaskManagerClick = { chrome.navigate(AppRoute.TaskManager) },
          modifier = Modifier
            .navigationBarsPadding()
            .padding(
              top = Dimens.ContentGap,
              start = Dimens.ScreenPadding,
              end = Dimens.ScreenPadding,
              bottom = Dimens.ScreenPadding,
            ),
        )
      }
    },
    snackbarHost = { SnackbarHost(chrome.snackbarHostState) },
    floatingActionButton = floatingActionButton,
    content = content,
  )

  // A sibling of the Scaffold rather than a child: the sheet is an overlay, and
  // the navigation root's Box is what stacks the two.
  ChromeSheetHost(chrome = chrome, status = status)
}
