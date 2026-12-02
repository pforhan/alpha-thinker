package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.ui.theme.PhaseStyles
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

private val Unfilled = Color.Transparent

/** The fill behind the engine status pill. */
@Composable
internal fun EngineReadiness.containerColor(): Color =
  when (this) {
    EngineReadiness.Ready -> PhaseStyles.accent().container
    EngineReadiness.NeedsSetup -> MaterialTheme.colorScheme.errorContainer
    EngineReadiness.Local -> Unfilled
  }

/** The outline around the engine status pill. */
@Composable
internal fun EngineReadiness.borderColor(): Color =
  when (this) {
    EngineReadiness.Ready, EngineReadiness.NeedsSetup -> Unfilled
    EngineReadiness.Local -> MaterialTheme.colorScheme.outlineVariant
  }

/** Glyph and text drawn on [containerColor]. */
@Composable
internal fun EngineReadiness.onContainerColor(): Color =
  when (this) {
    EngineReadiness.Ready -> PhaseStyles.accent().content
    EngineReadiness.NeedsSetup -> MaterialTheme.colorScheme.onErrorContainer
    EngineReadiness.Local -> MaterialTheme.colorScheme.onSurfaceVariant
  }

/** The shape that says this state without relying on color. */
internal fun EngineReadiness.glyph(): ImageVector =
  when (this) {
    EngineReadiness.Ready -> Icons.Filled.Check
    EngineReadiness.NeedsSetup -> Icons.Filled.Close
    EngineReadiness.Local -> Icons.Filled.Remove
  }

/**
 * The collapsed cluster's dot: the whole status as one fill, for the wide
 * form's pill when there is no room for it.
 */
@Composable
internal fun EngineStatus.dotColor(): Color =
  when (readiness) {
    EngineReadiness.NeedsSetup -> MaterialTheme.colorScheme.error
    EngineReadiness.Ready -> PhaseStyles.accent().container
    EngineReadiness.Local -> MaterialTheme.colorScheme.onSurfaceVariant
  }
