package alphainterplanetary.thinker.ui.components

import androidx.compose.animation.core.Animatable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SwipeRevealStateTest {
  @Test
  fun isRevealedReflectsOffset() = runTest {
    val state = SwipeRevealState(Animatable(0f))
    assertFalse(state.isRevealed)

    state.offset.snapTo(-64f)
    assertTrue(state.isRevealed)

    state.offset.snapTo(64f)
    assertTrue(state.isRevealed)

    state.offset.snapTo(0f)
    assertFalse(state.isRevealed)
  }

  @Test
  fun settleTargetRevealsEndSidePastThreshold() {
    assertEquals(-100f, swipeRevealSettleTarget(current = -40f, revealWidthPx = 100f))
  }

  @Test
  fun settleTargetRevealsStartSidePastThreshold() {
    assertEquals(100f, swipeRevealSettleTarget(current = 40f, revealWidthPx = 100f))
  }

  @Test
  fun settleTargetClosesWhenBelowThreshold() {
    assertEquals(0f, swipeRevealSettleTarget(current = -20f, revealWidthPx = 100f))
    assertEquals(0f, swipeRevealSettleTarget(current = 20f, revealWidthPx = 100f))
    assertEquals(0f, swipeRevealSettleTarget(current = 0f, revealWidthPx = 100f))
  }

  @Test
  fun settleTargetSwipesBackToCloseFromRevealedSide() {
    // Dragging back toward center from an open end side: offset is still negative
    // but below threshold, so it settles closed (not to the other side).
    assertEquals(0f, swipeRevealSettleTarget(current = -10f, revealWidthPx = 100f))
  }

  @Test
  fun settleTargetContinuesThroughToOtherSide() {
    // Dragging past center to the opposite side reveals that side.
    assertEquals(100f, swipeRevealSettleTarget(current = 80f, revealWidthPx = 100f))
    assertEquals(-100f, swipeRevealSettleTarget(current = -80f, revealWidthPx = 100f))
  }

  @Test
  fun settleTargetNeverExecutesBeyondRevealWidth() {
    // Overswipe is clamped by drag logic; settle still returns the reveal width.
    assertEquals(-100f, swipeRevealSettleTarget(current = -180f, revealWidthPx = 100f))
    assertEquals(100f, swipeRevealSettleTarget(current = 180f, revealWidthPx = 100f))
  }
}
