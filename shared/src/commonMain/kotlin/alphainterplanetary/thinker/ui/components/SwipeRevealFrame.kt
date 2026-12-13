package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.theme.LocalExtendedColors
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal fun swipeRevealSettleTarget(current: Float, revealWidthPx: Float): Float {
  val threshold = revealWidthPx * 0.35f
  return when {
    current <= -threshold -> -revealWidthPx
    current >= threshold -> revealWidthPx
    else -> 0f
  }
}

@Stable
class SwipeRevealState internal constructor(
  internal val offset: Animatable<Float, *>,
) {
  val isRevealed: Boolean get() = offset.value != 0f

  suspend fun close() {
    offset.animateTo(0f)
  }

  suspend fun toggle(revealWidthPx: Float) {
    if (offset.value == 0f) {
      offset.animateTo(-revealWidthPx)
    } else {
      offset.animateTo(0f)
    }
  }
}

@Composable
fun rememberSwipeRevealState(): SwipeRevealState {
  val offset = remember { Animatable(0f) }
  return remember(offset) { SwipeRevealState(offset) }
}

/**
 * Swipe-to-reveal row container. Revealed actions are tappable buttons; the row
 * content is shifted by drag or [toggleReveal].
 *
 * [content] receives:
 * - [toggleReveal]: opens/closes the reveal (used by the ellipsis affordance).
 * - [unrevealOrRun]: wraps a click action so a revealed row closes first and the
 *   action runs only when the row was not revealed.
 */
@Composable
fun SwipeRevealFrame(
  state: SwipeRevealState,
  actions: List<SwipeAction>,
  modifier: Modifier = Modifier,
  content: @Composable (
    toggleReveal: (() -> Unit)?,
    unrevealOrRun: (() -> Unit) -> () -> Unit,
  ) -> Unit,
) {
  val scope = rememberCoroutineScope()
  val density = LocalDensity.current
  val showLabel = actions.size <= 1
  val defaultWidth = with(density) {
    (if (showLabel) Dimens.SwipeRevealActionWidth else Dimens.SwipeRevealIconActionWidth).toPx()
  }
  var revealWidthPx by remember(actions, showLabel) { mutableStateOf(defaultWidth * actions.size.coerceAtLeast(1)) }

  fun settleTarget(current: Float): Float = swipeRevealSettleTarget(current, revealWidthPx)

  Box(
    modifier = modifier
      .height(IntrinsicSize.Min)
      .clip(CardDefaults.shape),
  ) {
    if (actions.isNotEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = Dimens.ScreenPadding),
        contentAlignment = Alignment.CenterStart,
      ) {
        RevealActions(
          actions = actions,
          showLabel = showLabel,
          onAction = { action ->
            action.onClick()
            scope.launch { state.close() }
          },
          onMeasuredWidth = { revealWidthPx = it },
        )
      }
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = Dimens.ScreenPadding),
        contentAlignment = Alignment.CenterEnd,
      ) {
        RevealActions(
          actions = actions,
          showLabel = showLabel,
          onAction = { action ->
            action.onClick()
            scope.launch { state.close() }
          },
          onMeasuredWidth = { revealWidthPx = it },
        )
      }
    }

    Box(
      modifier = Modifier
        .offset { IntOffset(state.offset.value.roundToInt(), 0) }
        .draggable(
          orientation = Orientation.Horizontal,
          enabled = actions.isNotEmpty(),
          state = rememberDraggableState { delta ->
            val newValue = (state.offset.value + delta).coerceIn(-revealWidthPx, revealWidthPx)
            scope.launch { state.offset.snapTo(newValue) }
          },
          onDragStopped = {
            scope.launch { state.offset.animateTo(settleTarget(state.offset.value)) }
          },
        ),
    ) {
      val toggleReveal: (() -> Unit)? = if (actions.isEmpty()) null else {
        { scope.launch { state.toggle(revealWidthPx) } }
      }
      val unrevealOrRun: (() -> Unit) -> () -> Unit = { action ->
        {
          if (state.offset.value != 0f) {
            scope.launch { state.close() }
          } else {
            action()
          }
        }
      }
      content(toggleReveal, unrevealOrRun)
    }
  }
}

@Composable
private fun RevealActions(
  actions: List<SwipeAction>,
  showLabel: Boolean,
  onAction: (SwipeAction) -> Unit,
  onMeasuredWidth: (Float) -> Unit,
) {
  Row(
    modifier = Modifier
      .onSizeChanged { onMeasuredWidth(it.width.toFloat().coerceAtLeast(1f)) }
      .padding(horizontal = Dimens.SwipeRevealActionGap),
    horizontalArrangement = Arrangement.spacedBy(if (showLabel) Dimens.TightGap else Dimens.SwipeRevealActionGap),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    actions.forEach { action ->
      RevealActionButton(
        action = action,
        showLabel = showLabel,
        onClick = { onAction(action) },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RevealActionButton(
  action: SwipeAction,
  showLabel: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val contentColor = LocalExtendedColors.current.swipeActionContent
  val shape = CardDefaults.shape
  TooltipBox(
    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
    tooltip = { PlainTooltip { Text(action.label) } },
    state = rememberTooltipState(),
  ) {
    Box(
      modifier = modifier
        .then(
          if (showLabel) {
            Modifier
              .heightIn(min = Dimens.SwipeRevealIconActionWidth)
              .widthIn(min = Dimens.SwipeRevealActionWidth)
          } else {
            Modifier.sizeIn(
              minWidth = Dimens.SwipeRevealIconActionWidth,
              minHeight = Dimens.SwipeRevealIconActionWidth,
            )
          }
        )
        .clip(shape)
        .background(action.background())
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = if (showLabel) Dimens.SwipeActionPadding else Dimens.ContentGap),
      contentAlignment = Alignment.Center,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.IconLabelGap),
      ) {
        Icon(
          action.icon,
          contentDescription = if (showLabel) null else action.label,
          tint = contentColor,
        )
        if (showLabel) {
          Text(
            action.label,
            style = MaterialTheme.typography.titleMedium,
            color = contentColor,
          )
        }
      }
    }
  }
}

@Composable
private fun SwipeAction.background(): Color {
  val extendedColors = LocalExtendedColors.current
  return when (style) {
    SwipeActionStyle.AskLater -> extendedColors.swipeAskLater
    SwipeActionStyle.Ignore -> extendedColors.swipeIgnore
    SwipeActionStyle.Delete -> extendedColors.swipeDelete
    SwipeActionStyle.Unignore -> extendedColors.swipeUnignore
  }
}
