package alphainterplanetary.thinker

import alphainterplanetary.thinker.di.AndroidPlatformContext
import alphainterplanetary.thinker.tasks.EXTRA_PROJECT_ID
import alphainterplanetary.thinker.ui.navigation.NotificationNavigation
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleNotificationIntent(intent)
    setContent {
      val platformContext = remember { AndroidPlatformContext(applicationContext) }
      App(platformContext = platformContext)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleNotificationIntent(intent)
  }

  private fun handleNotificationIntent(intent: Intent?) {
    val projectId = intent?.getStringExtra(EXTRA_PROJECT_ID) ?: return
    NotificationNavigation.openProject(projectId)
  }
}
