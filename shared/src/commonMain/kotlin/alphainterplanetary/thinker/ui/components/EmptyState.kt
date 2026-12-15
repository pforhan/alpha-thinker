package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's one empty or error state: a centered [message], optionally under an
 * [icon] and over an action button.
 *
 * Every screen's "nothing here" and "that failed" rendering is this — the
 * project list and its error, the project detail's error, the task manager, the
 * activity log — so the copy's prominence and the button's distance from it are
 * one decision rather than five that drift. `ProjectListEmpty` and
 * `ProjectListError` were byte-identical to one another; the rest differed only
 * in whether they carried a glyph.
 *
 * [message] is the whole message, not a title with a body: an empty list has one
 * thing to say, and splitting it would give the app a heading nobody else has.
 * The question list's "answered everything, pick a phase" state is deliberately
 * not one of these — it carries a celebration callout and a row of view links
 * beside the message, so it is its own layout that borrows the same
 * [Dimens.EmptyStateActionGap] rather than a caller of this one.
 *
 * @param modifier applied to the centering [Column], before the fill and the
 *   padding. Callers inside a scaffold pass its `paddingValues` here.
 */
@Composable
fun EmptyState(
  message: String,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  actionLabel: String? = null,
  actionSupporting: String? = null,
  onAction: (() -> Unit)? = null,
  secondaryActionLabel: String? = null,
  secondaryActionSupporting: String? = null,
  onSecondaryAction: (() -> Unit)? = null,
) {
  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(Dimens.EmptyStatePadding),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    if (icon != null) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(Dimens.IconLabelGap))
    }
    Text(
      text = message,
      textAlign = TextAlign.Center,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val hasPrimary = actionLabel != null && onAction != null
    val hasSecondary = secondaryActionLabel != null && onSecondaryAction != null
    if (hasPrimary || hasSecondary) {
      Spacer(modifier = Modifier.height(Dimens.EmptyStateActionGap))
      EqualWidthActionCards(spacing = Dimens.ContentGap) {
        if (hasPrimary) {
          EmptyStateActionCard(
            label = actionLabel!!,
            supporting = actionSupporting,
            onClick = onAction!!,
          )
        }
        if (hasSecondary) {
          EmptyStateActionCard(
            label = secondaryActionLabel!!,
            supporting = secondaryActionSupporting,
            onClick = onSecondaryAction!!,
          )
        }
      }
    }
  }
}

@Composable
private fun EqualWidthActionCards(
  spacing: Dp,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  SubcomposeLayout(modifier = modifier) { constraints ->
    val availableWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
    val natural = subcompose("natural", content).map {
      it.measure(Constraints(maxWidth = availableWidth))
    }
    if (natural.isEmpty()) return@SubcomposeLayout layout(0, 0) {}

    val maxNaturalWidth = natural.maxOf { it.width }
    val spacingPx = spacing.roundToPx()
    val sideBySideTotal = maxNaturalWidth * natural.size + spacingPx * (natural.size - 1)
    val sideBySide = natural.size > 1 && sideBySideTotal <= availableWidth

    val finalPlaceables = if (sideBySide) {
      val maxHeight = subcompose("h", content).map {
        it.measure(Constraints(minWidth = maxNaturalWidth, maxWidth = maxNaturalWidth))
      }.maxOf { it.height }
      subcompose("final", content).map {
        it.measure(
          Constraints(
            minWidth = maxNaturalWidth,
            maxWidth = maxNaturalWidth,
            minHeight = maxHeight,
            maxHeight = maxHeight,
          )
        )
      }
    } else {
      val targetWidth = minOf(maxNaturalWidth, availableWidth)
      val maxHeight = subcompose("hs", content).map {
        it.measure(Constraints(maxWidth = targetWidth))
      }.maxOf { it.height }
      subcompose("stackedFinal", content).map {
        it.measure(
          Constraints(
            minWidth = targetWidth,
            maxWidth = targetWidth,
            minHeight = maxHeight,
            maxHeight = maxHeight,
          )
        )
      }
    }

    if (sideBySide) {
      val height = finalPlaceables.maxOf { it.height }
      layout(sideBySideTotal, height) {
        var x = 0
        finalPlaceables.forEach {
          it.placeRelative(x, 0)
          x += it.width + spacingPx
        }
      }
    } else {
      val width = finalPlaceables.maxOf { it.width }
      val height = finalPlaceables.sumOf { it.height } + spacingPx * (finalPlaceables.size - 1)
      layout(width, height) {
        var y = 0
        finalPlaceables.forEach {
          it.placeRelative(0, y)
          y += it.height + spacingPx
        }
      }
    }
  }
}

@Composable
private fun EmptyStateActionCard(
  label: String,
  supporting: String?,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(onClick = onClick, modifier = modifier) {
    Column(modifier = Modifier.padding(Dimens.CardPadding)) {
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      if (supporting != null) {
        Spacer(modifier = Modifier.height(Dimens.TightGap))
        Text(
          text = supporting,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
