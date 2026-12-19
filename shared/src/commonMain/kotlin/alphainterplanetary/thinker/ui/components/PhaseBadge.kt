package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.theme.PhaseBadgeShape
import alphainterplanetary.thinker.ui.theme.PhaseStyles
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip

/**
 * Numeric badge for a phase's display order (e.g. the "3" in "Phase 3 of N").
 * When [progressPercent] is provided, it is shown as a suffix (e.g. "3 · 67%").
 */
@Composable
fun PhaseBadge(
  phase: Phase,
  modifier: Modifier = Modifier,
  progressPercent: Int? = null,
) {
  val style = PhaseStyles.forPhase(phase)
  val showProgress = progressPercent != null
  Box(
    modifier = modifier
      .height(Dimens.BadgeSize)
      .defaultMinSize(minWidth = Dimens.BadgeSize)
      .clip(PhaseBadgeShape)
      .background(style.container)
      .then(if (showProgress) Modifier.padding(horizontal = Dimens.PillHorizontalPadding) else Modifier),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = if (showProgress) "${phase.order} · $progressPercent%" else phase.order.toString(),
      style = MaterialTheme.typography.labelSmall,
      color = style.content,
      maxLines = 1,
    )
  }
}

/** Pill-shaped label for a phase (e.g. "Phase 3: Design"). */
@Composable
fun PhasePill(
  phase: Phase,
  modifier: Modifier = Modifier,
  showOrder: Boolean = true,
) {
  val style = PhaseStyles.forPhase(phase)
  Pill(
    text = if (showOrder) "Phase ${phase.order}: ${phase.label}" else phase.label,
    containerColor = style.container,
    contentColor = style.content,
    shape = PhaseBadgeShape,
    modifier = modifier,
  )
}
