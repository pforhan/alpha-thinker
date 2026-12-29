package alphainterplanetary.thinker.ui.viewmodel

import alphainterplanetary.thinker.repository.SettingsRepository
import alphainterplanetary.thinker.ui.theme.PhaseTheme
import kotlinx.coroutines.flow.StateFlow

/**
 * The app settings that are not tools or engines: the phase-color theme and the
 * failure-announcement record. The engine concern lives beside it in
 * [EngineViewModel], and the testing controls in `ToolsViewModel`, so this
 * ViewModel stays a description of what settings *are*.
 */
class SettingsViewModel(
  private val settingsRepository: SettingsRepository,
) {
  /** The selected phase-color theme; changes apply immediately and persist. */
  val phaseTheme: StateFlow<PhaseTheme> = settingsRepository.phaseTheme

  fun selectPhaseTheme(theme: PhaseTheme) {
    settingsRepository.setPhaseTheme(theme)
  }

  /**
   * The newest failure activity already raised for the user, and the write that
   * records one. Hoisted here with the rest of the settings because the chrome
   * reaches persistence only through this ViewModel; nothing in the settings UI
   * reads it, and it is listed with the others rather than promoted to a
   * top-level screen concern precisely because it is not one.
   */
  val announcedFailureActivityId: StateFlow<String?> = settingsRepository.announcedFailureActivityId

  fun markFailureAnnounced(activityId: String) {
    settingsRepository.markFailureAnnounced(activityId)
  }

  /** Whether the one-time project notes hint has been dismissed. */
  val projectNotesHintDismissed: StateFlow<Boolean> = settingsRepository.projectNotesHintDismissed

  fun dismissProjectNotesHint() {
    settingsRepository.dismissProjectNotesHint()
  }

  /** Whether the Engine sheet help card has been dismissed. */
  val enginePickerHelpDismissed: StateFlow<Boolean> = settingsRepository.enginePickerHelpDismissed

  fun dismissEnginePickerHelp() {
    settingsRepository.dismissEnginePickerHelp()
  }

  fun reopenEnginePickerHelp() {
    settingsRepository.reopenEnginePickerHelp()
  }

  /** Whether background task completion notifications are enabled. */
  val backgroundNotificationsEnabled: StateFlow<Boolean> = settingsRepository.backgroundNotificationsEnabled

  fun setBackgroundNotificationsEnabled(enabled: Boolean) {
    settingsRepository.setBackgroundNotificationsEnabled(enabled)
  }
}
