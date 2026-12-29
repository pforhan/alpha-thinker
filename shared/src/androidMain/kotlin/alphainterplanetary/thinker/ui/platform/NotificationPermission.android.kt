package alphainterplanetary.thinker.ui.platform

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal actual val isMobilePlatform: Boolean = true

@Composable
internal actual fun rememberNotificationPermissionRequest(): (() -> Unit)? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
  val context = LocalContext.current
  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { _ ->
    // Best-effort: the caller already updated the setting; permission result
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

@Composable
internal actual fun rememberNotificationPermissionGranted(): Boolean? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var granted by remember {
    mutableStateOf(isPostNotificationsGranted(context))
  }
  DisposableEffect(lifecycleOwner, context) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        granted = isPostNotificationsGranted(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  return granted
}

@Composable
internal actual fun rememberOpenNotificationSettings(): (() -> Unit)? {
  val context = LocalContext.current
  return remember(context) {
    {
      val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
          putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
      } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.fromParts("package", context.packageName, null)
        }
      }
      runCatching { context.startActivity(intent) }.getOrNull()
    }
  }
}

private fun isPostNotificationsGranted(context: android.content.Context): Boolean =
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
    true
  } else {
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
  }

private const val permission: String = Manifest.permission.POST_NOTIFICATIONS
