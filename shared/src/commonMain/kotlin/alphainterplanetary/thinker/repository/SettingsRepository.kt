package alphainterplanetary.thinker.repository

import alphainterplanetary.thinker.database.SettingsKey
import alphainterplanetary.thinker.database.Storage
import alphainterplanetary.thinker.di.AppScope
import alphainterplanetary.thinker.engine.runtime.dev.EngineDelayConfig
import alphainterplanetary.thinker.engine.runtime.dev.EngineInteraction
import alphainterplanetary.thinker.ui.theme.PhaseTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.tatarka.inject.annotations.Inject

/**
 * Owns the app-wide settings. The selected [PhaseTheme] is loaded once at
 * startup and applied from the app root, so a change here re-colors phase
 * badges and pills immediately and persists across launches. The testing
 * [engineDelay] controls the artificial slow-down applied to PlanningEngine
 * interactions so the Task Manager stays exercisable.
 */
@AppScope
class SettingsRepository @Inject constructor(
  private val storage: Storage,
  private val scope: CoroutineScope,
) {
  private val _phaseTheme = MutableStateFlow(PhaseTheme.Default)
  val phaseTheme: StateFlow<PhaseTheme> = _phaseTheme.asStateFlow()

  private val _engineDelay = MutableStateFlow(EngineDelayConfig.Default)
  val engineDelay: StateFlow<EngineDelayConfig> = _engineDelay.asStateFlow()

  /**
   * The newest failure activity already raised for the user, or null when none
   * has been. It is the one setting that is written by the UI rather than chosen
   * in it, and it is the memory of "they have already been told" that
   * `AppChromeState.announceFailures` compares against — a string setting rather
   * than a column on the project, because the thing being remembered is a log
   * activity, not a state of the project.
   */
  private val _announcedFailureActivityId = MutableStateFlow<String?>(null)
  val announcedFailureActivityId: StateFlow<String?> = _announcedFailureActivityId.asStateFlow()

  /** One-time hint in the project notes editor; true once the user has dismissed it. */
  private val _projectNotesHintDismissed = MutableStateFlow(false)
  val projectNotesHintDismissed: StateFlow<Boolean> = _projectNotesHintDismissed.asStateFlow()

  /** The Engine sheet help card; false means it is still shown until dismissed. */
  private val _enginePickerHelpDismissed = MutableStateFlow(false)
  val enginePickerHelpDismissed: StateFlow<Boolean> = _enginePickerHelpDismissed.asStateFlow()

  /** The first-LLM-engine manual chat hint; false means it can still be shown. */
  private val _manualChatHintDismissed = MutableStateFlow(false)
  val manualChatHintDismissed: StateFlow<Boolean> = _manualChatHintDismissed.asStateFlow()

  /** Whether to post system notifications when long-running tasks finish in the background. */
  private val _backgroundNotificationsEnabled = MutableStateFlow(true)
  val backgroundNotificationsEnabled: StateFlow<Boolean> = _backgroundNotificationsEnabled.asStateFlow()

  init {
    scope.launch {
      val loaded = storage.getSetting(SettingsKey.PhaseTheme, PhaseTheme.Default.key)
        .let(PhaseTheme::fromKey)
        ?: PhaseTheme.Default
      // Only apply the persisted value while the user hasn't already picked a
      // different theme, so a startup load never clobbers their selection.
      if (_phaseTheme.value == PhaseTheme.Default) {
        _phaseTheme.value = loaded
      }
    }
    scope.launch {
      val enabled = storage.getSetting(SettingsKey.SlowDownPlanningEngine, "false").toBoolean()
      val loadedSeconds = EngineInteraction.entries.associateWith { interaction ->
        loadDelaySeconds(interaction)
      }
      // Only apply the persisted values while the user hasn't already changed a
      // field, so a startup load never clobbers their choices.
      _engineDelay.update { current ->
        EngineDelayConfig(
          enabled = current.enabled || enabled,
          secondsByInteraction = current.secondsByInteraction.mapValues { (interaction, already) ->
            // A delay still on the first option hasn't been customized this session.
            if (already == EngineDelayConfig.DelayOptionsSeconds.first()) {
              loadedSeconds.getValue(interaction)
            } else {
              already
            }
          },
        )
      }
    }
    scope.launch {
      // The last failure reported before this launch, so a restart resumes the
      // session's history of what has been shown rather than re-announcing the
      // newest failure in the log. Absent (or an empty write) means nothing yet.
      val id = storage.getSetting(SettingsKey.AnnouncedFailureActivityId, "")
      if (id.isNotEmpty()) {
        _announcedFailureActivityId.value = id
      }
    }
    scope.launch {
      val dismissed = storage.getSetting(SettingsKey.ProjectNotesHintDismissed, "false").toBoolean()
      if (dismissed) _projectNotesHintDismissed.value = true
    }
    scope.launch {
      val dismissed = storage.getSetting(SettingsKey.EnginePickerHelpDismissed, "false").toBoolean()
      if (dismissed) _enginePickerHelpDismissed.value = true
    }
    scope.launch {
      val dismissed = storage.getSetting(SettingsKey.ManualChatHintDismissed, "false").toBoolean()
      if (dismissed) _manualChatHintDismissed.value = true
    }
    scope.launch {
      val enabled = storage.getSetting(SettingsKey.BackgroundNotificationsEnabled, "true").toBoolean()
      if (!enabled) _backgroundNotificationsEnabled.value = false
    }
  }

  fun setPhaseTheme(theme: PhaseTheme) {
    if (theme == _phaseTheme.value) return
    _phaseTheme.value = theme
    scope.launch {
      storage.saveSetting(SettingsKey.PhaseTheme, theme.key)
    }
  }

  /** Turns the artificial PlanningEngine slow-down on or off for Task Manager testing. */
  fun setEngineDelayEnabled(enabled: Boolean) {
    if (enabled == _engineDelay.value.enabled) return
    _engineDelay.update { it.copy(enabled = enabled) }
    scope.launch {
      storage.saveSetting(SettingsKey.SlowDownPlanningEngine, enabled.toString())
    }
  }

  /** Sets the artificial slow-down hold time for one [EngineInteraction]. */
  fun setEngineDelay(interaction: EngineInteraction, seconds: Int) {
    require(seconds in EngineDelayConfig.DelayOptionsSeconds) {
      "unsupported slow-down delay: $seconds"
    }
    if (_engineDelay.value.secondsByInteraction[interaction] == seconds) return
    _engineDelay.update { config ->
      config.copy(secondsByInteraction = config.secondsByInteraction + (interaction to seconds))
    }
    scope.launch {
      storage.saveSetting(interaction.settingsKey, seconds.toString())
    }
  }

  /**
   * Records [activityId] as the failure the user has just been shown, so the
   * same one is never raised again. Written unconditionally rather than on
   * change only: the value is an announcement ledger, so a repeated id is
   * harmless and skipping the write would be the only saving.
   */
  fun markFailureAnnounced(activityId: String) {
    _announcedFailureActivityId.value = activityId
    scope.launch {
      storage.saveSetting(SettingsKey.AnnouncedFailureActivityId, activityId)
    }
  }

  /** Dismisses the one-time notes hint so it does not appear again. */
  fun dismissProjectNotesHint() {
    if (_projectNotesHintDismissed.value) return
    _projectNotesHintDismissed.value = true
    scope.launch {
      storage.saveSetting(SettingsKey.ProjectNotesHintDismissed, "true")
    }
  }

  /** Hides the Engine sheet help card until the user reopens it. */
  fun dismissEnginePickerHelp() {
    if (_enginePickerHelpDismissed.value) return
    _enginePickerHelpDismissed.value = true
    scope.launch {
      storage.saveSetting(SettingsKey.EnginePickerHelpDismissed, "true")
    }
  }

  /** Reopens the Engine sheet help card after it was dismissed. */
  fun reopenEnginePickerHelp() {
    if (!_enginePickerHelpDismissed.value) return
    _enginePickerHelpDismissed.value = false
    scope.launch {
      storage.saveSetting(SettingsKey.EnginePickerHelpDismissed, "false")
    }
  }

  /** Dismisses the first-LLM-engine manual chat hint so it does not appear again. */
  fun dismissManualChatHint() {
    if (_manualChatHintDismissed.value) return
    _manualChatHintDismissed.value = true
    scope.launch {
      storage.saveSetting(SettingsKey.ManualChatHintDismissed, "true")
    }
  }

  fun setBackgroundNotificationsEnabled(enabled: Boolean) {
    if (enabled == _backgroundNotificationsEnabled.value) return
    _backgroundNotificationsEnabled.value = enabled
    scope.launch {
      storage.saveSetting(SettingsKey.BackgroundNotificationsEnabled, enabled.toString())
    }
  }

  /** Reads a persisted delay, falling back to the default when absent or unknown. */
  private suspend fun loadDelaySeconds(interaction: EngineInteraction): Int {
    val stored = storage.getSetting(interaction.settingsKey, "").toIntOrNull()
    return stored.takeIf { it in EngineDelayConfig.DelayOptionsSeconds }
      ?: EngineDelayConfig.DelayOptionsSeconds.first()
  }

  private val EngineInteraction.settingsKey: SettingsKey
    get() = when (this) {
      EngineInteraction.TitleRecommendation -> SettingsKey.EngineTitleRecommendationDelay
      EngineInteraction.QuestionGeneration -> SettingsKey.EngineQuestionGenerationDelay
      EngineInteraction.Chat -> SettingsKey.EngineChatDelay
    }
}
