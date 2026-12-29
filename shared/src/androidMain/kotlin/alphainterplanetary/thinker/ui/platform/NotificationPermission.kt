package alphainterplanetary.thinker.ui.platform

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

internal actual val isMobilePlatform: Boolean = true

@Composable
internal actual fun rememberNotificationPermissionRequest(): (() -> Unit)? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ ->
    // Best-effort: the wizard already updated the setting; permission result
    // only affects whether system notifications can be shown.
  }
  return remember(context, launcher) {
    {
      val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        launcher.launch(permission)
      }
    }
  }
}

private const val permission: String = Manifest.permission.POST_NOTIFICATIONS
