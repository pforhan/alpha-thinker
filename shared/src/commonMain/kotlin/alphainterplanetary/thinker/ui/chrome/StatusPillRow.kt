package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.ui.components.Pill
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * The engine status pill — the one rendering of "what will this engine do" that
 * appears in more than one place.
 *
 * The row announces itself as one sentence (see [EngineStatus.summary]).
 */
@Composable
internal fun StatusPillRow(
  status: EngineStatus,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier.semantics(mergeDescendants = true) {
      contentDescription = status.summary()
    },
    verticalAlignment = Alignment.CenterVertically,
  ) {
    EngineStatusPill(status = status)
  }
}

/** One pill describing the selected engine's readiness. */
@Composable
internal fun EngineStatusPill(
  status: EngineStatus,
  modifier: Modifier = Modifier,
) {
  val readiness = status.readiness
  val content = readiness.onContainerColor()
  val label = if (status.kind.usesLlm) "AI" else "Offline"
  Pill(
    text = label,
    containerColor = readiness.containerColor(),
    contentColor = content,
    borderColor = readiness.borderColor(),
    modifier = modifier,
  ) {
    Icon(
      imageVector = readiness.glyph(),
      contentDescription = null,
      tint = content,
      modifier = Modifier.size(Dimens.IconSizeSmall),
    )
  }
}
