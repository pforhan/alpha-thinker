package alphainterplanetary.thinker

import alphainterplanetary.thinker.di.DesktopPlatformContext
import alphainterplanetary.thinker.ui.platform.DesktopCloseCoordinator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Desktop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

fun main() {
  System.setProperty("apple.awt.application.name", "Alpha Thinker")
  application {
    DisposableEffect(Unit) {
      DesktopCloseCoordinator.exitApplication = ::exitApplication
      val quitHandlerInstalled = runCatching {
        if (Desktop.isDesktopSupported() &&
          Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_HANDLER)
        ) {
          Desktop.getDesktop().setQuitHandler { _, response ->
            if (DesktopCloseCoordinator.isCloseRequested()) {
              response.performQuit()
            } else {
              response.cancelQuit()
              DesktopCloseCoordinator.requestClose()
            }
          }
          true
        } else {
          false
        }
      }.getOrDefault(false)
      onDispose {
        DesktopCloseCoordinator.exitApplication = null
        if (quitHandlerInstalled) {
          runCatching {
            Desktop.getDesktop().setQuitHandler { _, response -> response.performQuit() }
          }
        }
      }
    }
    Window(
      onCloseRequest = { DesktopCloseCoordinator.requestClose() },
      title = "Alpha Thinker",
      state = rememberWindowState(width = 1100.dp, height = 760.dp),
    ) {
      LaunchedEffect(Unit) {
        DesktopCloseCoordinator.closeRequested
          .drop(1)
          .collectLatest {
            if (DesktopCloseCoordinator.hasActiveCloseListeners()) {
              delay(350)
            }
            DesktopCloseCoordinator.exitApplication?.invoke()
          }
      }
      App(DesktopPlatformContext())
    }
  }
}
