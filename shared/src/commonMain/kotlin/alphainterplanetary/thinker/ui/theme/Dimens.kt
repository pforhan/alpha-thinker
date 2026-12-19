package alphainterplanetary.thinker.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The app's spacing and icon-size tokens. Names describe the layout role a
 * value plays (e.g. the gap between an icon and its label), not the raw
 * measurement. UI code must reference these names instead of hardcoding dp
 * literals; add a new token here when the UI needs a role the theme doesn't
 * already provide.
 */
object Dimens {
  // Layout insets
  val ScreenPadding = 16.dp
  val CardPadding = 16.dp
  val EmptyStatePadding = 24.dp

  // Vertical rhythm
  val ContentGap = 8.dp
  val SectionGap = 12.dp
  val FormGap = 16.dp
  val TightGap = 4.dp

  // Gap between an empty state's message and its action button
  val EmptyStateActionGap = 22.dp

  // Bar/chip layout
  val ChipGap = 8.dp
  val LabelChipGap = 8.dp
  val OutlineStroke = 1.dp

  // Header engine-status cluster: the pill row collapses to a single status
  // button before the title would be squeezed, so the collapse point reserves
  // this much for the title.
  val StatusPillGap = 6.dp
  val StatusDotSize = 10.dp
  val StatusDotInset = 12.dp
  val HeaderTitleReserve = 96.dp

  // Small count badge overlaid on a top-bar icon, nudged toward the bottom
  // corner so it doesn't cover the icon's main detail.
  val IconBadgeOffsetX = 6.dp
  val IconBadgeOffsetY = 6.dp
  val IconBadgeMinSize = 16.dp

  // Phase badge / pill. A pill carrying a leading glyph reads as padded by the
  // glyph already, so it takes the tighter inset — which is what lets the three
  // engine-status pills, and the flyout's copy of them, share one actions slot.
  // See Pill, which picks between the two.
  val BadgeSize = 28.dp
  val PillHorizontalPadding = 12.dp
  val PillGlyphHorizontalPadding = 8.dp
  val PillVerticalPadding = 4.dp

  // Phase row coloring
  val PhaseRowBarWidth = 4.dp

  // Icon / control adjacencies
  val IconLabelGap = 8.dp
  val ActionRowVerticalPadding = 12.dp
  val ButtonHorizontalPadding = 8.dp

  // A control overlaid on a text field's top-right corner. A text field centers
  // its trailing icon vertically, which reads wrong on a multi-line field, so
  // the clear affordance is overlaid instead — these insets keep it off the
  // field's outline and clear of the floated label.
  val FieldOverlayInsetTop = 12.dp
  val FieldOverlayInsetEnd = 2.dp

  // Swipe actions
  val SwipeActionPadding = 20.dp
  val SwipeRevealActionWidth = 96.dp
  val SwipeRevealIconActionWidth = 56.dp
  val SwipeRevealActionGap = 8.dp

  // Icon and control sizes
  val IconSizeSmall = 14.dp
  val IconSizeMedium = 20.dp
  val ScrollControlSize = 16.dp

  // Marker on the selected option card (see SelectionDot)
  val SelectionDotSize = 16.dp

  // Inline progress spinners (task chips / Task Manager rows)
  val ProgressIndicatorSize = 14.dp
  val ProgressStroke = 2.dp

  // Model context usage indicator (manual chat)
  val ContextProgressSize = 48.dp
  val ContextProgressStroke = 4.dp

  // Responsive layout breakpoints
  val WideLayoutBreakpoint = 600.dp

  // Global generation-task bar (floating over every screen's bottom edge)
  val TaskBarShadow = 6.dp

  // Clearance so a floating action button doesn't cover list content.
  val FabContentClearance = 88.dp

  // Theme picker preview
  val ThemeSwatchGap = 6.dp

  // Celebration confetti
  val ConfettiPieceSize = 3.dp

  // Phase-badge confetti cell (PhaseBadgeCell). The burst canvas is the whole
  // cell, so its width is per call site — wide enough to fill the wrap-up
  // header's headline, or just past a timeline row's badge — while the height
  // only has to clear the badge itself.
  val PhaseBadgeCellHeight = 56.dp
  val NextPhaseCellHeight = 40.dp
  val ConfettiBurstWidth = 80.dp
  val PhaseTimelineBurstWidth = 44.dp

  // Next-phase choice callout
  val NextPhaseChoicesMinHeight = 92.dp
  val PhaseChoiceArrowWidth = 10.dp
  val PhaseChoiceCornerRadius = 12.dp

  // Callouts sit beside their target when the dialog text column is at least
  // this wide; below it they expand beneath instead (see PhaseAdvanceDialog).
  val SideBySideCalloutMinWidth = 440.dp

  // Bounded height for selection lists inside dialogs.
  val SelectionListMaxHeight = 320.dp
}