package alphainterplanetary.thinker.ui.components

import androidx.compose.ui.graphics.vector.ImageVector

enum class SwipeActionStyle {
  AskLater,
  Ignore,
  Delete,
  Unignore,
}

/**
 * A row action ready to render and execute (e.g. in [SwipeRevealFrame]).
 *
 * Use this at the call site where the concrete callback is known. For static
 * action metadata that is shared across rows/views but bound to a per-row
 * callback later, use [SwipeActionSpec].
 */
data class SwipeAction(
  val label: String,
  val icon: ImageVector,
  val style: SwipeActionStyle,
  val onClick: () -> Unit,
)

/**
 * Static description of a swipe action (label/icon/style) without a callback.
 *
 * Use this when action metadata is defined independently of a specific row, such
 * as [QuestionViewMode]'s start/end actions. Bind it at the row with [bind] once
 * the per-item callback is available to produce a [SwipeAction].
 */
data class SwipeActionSpec(
  val label: String,
  val icon: ImageVector,
  val style: SwipeActionStyle,
) {
  fun bind(onClick: () -> Unit) = SwipeAction(label, icon, style, onClick)
}
