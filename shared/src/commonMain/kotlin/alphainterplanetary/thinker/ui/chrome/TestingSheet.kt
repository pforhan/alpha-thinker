package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.tools.SimulationState
import alphainterplanetary.thinker.ui.navigation.AppRoute
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.tasks.TaskKind
import kotlin.math.roundToInt
import alphainterplanetary.thinker.ui.tools.ToolsUiState
import alphainterplanetary.thinker.ui.platform.rememberNotificationPermissionGranted
import alphainterplanetary.thinker.ui.platform.rememberNotificationPermissionRequest
import alphainterplanetary.thinker.ui.platform.rememberOpenNotificationSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The testing controls: the artificial planning-engine delay, so Task Manager
 * tasks stay visible long enough to watch, the project simulator, manual LLM
 * chat, and sample project generation.
 *
 * The planning-context budget used to live here too, which was the wrong drawer
 * for it — it shapes what a real generation is sent, not how the app behaves
 * under test. It is [alphainterplanetary.thinker.engine.core.PlanningContext] now,
 * next to the engine whose window it is a share of.
 *
 * Turning the delay on reveals the per-interaction pickers below the toggle, and
 * this scrolls just enough to bring them into view. The reveal is measured
 * rather than assumed because the pickers' height depends on the screen width
 * (they wrap), so a fixed scroll distance would be wrong on some sizes.
 */
@Composable
internal fun TestingSheetContent(chrome: AppChromeState) {
  val engineDelay by chrome.tools.engineDelay.collectAsState()
  val simulation by chrome.tools.simulation.collectAsState()
  val uiState by chrome.tools.uiState.collectAsState()
  val backgroundNotificationsEnabled by chrome.settings.backgroundNotificationsEnabled.collectAsState()
  LaunchedEffect(Unit) { chrome.tools.loadTimingAverages() }
  val engineStatus by chrome.engineStatus.collectAsState()
  val scrollState = rememberScrollState()
  var expandedHeight by remember { mutableIntStateOf(0) }
  var previousEnabled by remember { mutableStateOf(engineDelay.enabled) }
  var confirmingSampleProjects by remember { mutableStateOf(false) }

  LaunchedEffect(engineDelay.enabled) {
    if (engineDelay.enabled && !previousEnabled) {
      // Wait for the expanded controls to be measured: their onSizeChanged fires
      // during the layout pass right after the toggle turns them on.
      while (expandedHeight == 0) withFrameNanos {}
      scrollState.animateScrollTo(scrollState.value + expandedHeight)
    }
    previousEnabled = engineDelay.enabled
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(scrollState)
      .padding(bottom = Dimens.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
  ) {
    DelayControlItem(
      config = engineDelay,
      onEnabledChange = chrome.tools::setEngineDelayEnabled,
      onDelayChange = chrome.tools::setEngineDelay,
      onExpandedHeightChange = { expandedHeight = it },
    )

    HorizontalDivider()

    BackgroundNotificationsItem(
      enabled = backgroundNotificationsEnabled,
      onEnabledChange = chrome.settings::setBackgroundNotificationsEnabled,
    )

    HorizontalDivider()

    SimulatorLauncherItem(
      state = simulation,
      onOpen = { chrome.navigate(AppRoute.Simulator) },
    )

    HorizontalDivider()

    ManualChatLauncherItem(
      llmSupported = engineStatus.kind.usesLlm,
      onOpen = { chrome.navigate(AppRoute.ManualChat()) },
    )

    HorizontalDivider()

    SampleProjectsItem(
      generating = uiState is ToolsUiState.Generating,
      onGenerate = { confirmingSampleProjects = true },
    )

    HorizontalDivider()

    TimingAveragesItem(
      averages = chrome.tools.timingAverages.collectAsState().value,
      firstReplyAverages = chrome.tools.firstReplyAverages.collectAsState().value,
      onRefresh = chrome.tools::loadTimingAverages,
    )
  }

  if (confirmingSampleProjects) {
    AlertDialog(
      onDismissRequest = { confirmingSampleProjects = false },
      title = { Text("Generate sample projects?") },
      text = {
        Text(
          "Replaces the sample projects with eight fresh ones that walk the whole " +
            "planning lifecycle, from a project just getting started to a finished " +
            "one, plus a project full of very long text to stress-test the layout. " +
            "Projects you created yourself are kept.",
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            confirmingSampleProjects = false
            chrome.tools.generateSampleProjects()
          },
        ) {
          Text("Generate")
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmingSampleProjects = false }) {
          Text("Cancel")
        }
      },
    )
  }
}

/**
 * The way into the simulator, and a line about whatever the last run did.
 *
 * The simulator's config, its progress and its result all live on
 * [AppRoute.Simulator] rather than here: a run is minutes of real latency on a
 * form with five knobs in it, which is a screen's worth of work, and a
 * half-height sheet is a poor place to be when it finishes. So this is the
 * launcher and the standing answer to "is anything running, and what did the
 * last one leave" — the two questions worth answering without leaving the sheet.
 */
@Composable
private fun SimulatorLauncherItem(
  state: SimulationState,
  onOpen: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    ) {
      Text(
        text = "Simulate a project",
        style = MaterialTheme.typography.titleSmall,
      )
      Text(
        text = when (state) {
          is SimulationState.Running -> "A run is in flight."
          is SimulationState.Finished -> "Last run: ${state.questions} questions across " +
            "${state.phasesCovered} of ${state.phaseCount} phases."

          is SimulationState.Failed -> "The last run failed: ${state.message}"
          SimulationState.Cancelled -> "The last run was cancelled."
          SimulationState.Idle -> "Runs a whole project against the selected engine."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Text("Open the simulator")
      }
    }
  }
}

/**
 * Regenerates the built-in sample projects. Destructive to the samples it owns,
 * so the action lives behind a confirmation dialog in [TestingSheetContent].
 */
@Composable
private fun SampleProjectsItem(
  generating: Boolean,
  onGenerate: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    ) {
      Text(
        text = "Sample projects",
        style = MaterialTheme.typography.titleSmall,
      )
      Text(
        text = "Replaces the built-in sample projects with a fresh set that walks " +
          "through the planning lifecycle. Projects you created yourself are kept.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(
        onClick = onGenerate,
        enabled = !generating,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(if (generating) "Generating..." else "Generate sample projects")
      }
    }
  }
}

@Composable
private fun ManualChatLauncherItem(
  llmSupported: Boolean,
  onOpen: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    ) {
      Text(
        text = "Manual chat",
        style = MaterialTheme.typography.titleSmall,
      )
      Text(
        text = if (llmSupported) {
          "Send prompts directly to the selected LLM and view responses."
        } else {
          "Switch to an LLM engine to send prompts directly to a model."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Text("Open chat")
      }
    }
  }
}


@Composable
private fun TimingAveragesItem(
  averages: Map<TaskKind, Long>,
  firstReplyAverages: Map<TaskKind, Long>,
  onRefresh: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = "Generation timing averages", style = MaterialTheme.typography.titleSmall)
        Text(
          text = "Average successful timing by task type (seeded at 30s until data is captured).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(onClick = onRefresh) { Text("Refresh") }
    }
    val kinds = listOf(
      TaskKind.QuestionGeneration,
      TaskKind.TitleRecommendation,
      TaskKind.Chat,
      TaskKind.Export,
      TaskKind.SynopsisRewrite,
      TaskKind.AutoArchive,
      TaskKind.OllamaModelPull,
    )
    kinds.forEach { kind ->
      val ms = averages[kind] ?: 30_000L
      val seconds = (ms / 1000.0).roundToInt()
      val label = if (kind == TaskKind.Chat) {
        val firstMs = firstReplyAverages[kind] ?: 30_000L
        val firstSeconds = (firstMs / 1000.0).roundToInt()
        "${kindLabel(kind)}: first reply ${firstSeconds}s · done ${seconds}s"
      } else {
        "${kindLabel(kind)}: ${seconds}s"
      }
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

private fun kindLabel(kind: TaskKind): String = when (kind) {
  TaskKind.QuestionGeneration -> "Question generation"
  TaskKind.TitleRecommendation -> "Title recommendation"
  TaskKind.SynopsisRewrite -> "Synopsis rewrite"
  TaskKind.AutoArchive -> "Auto-archive"
  TaskKind.Export -> "Export"
  TaskKind.OllamaModelPull -> "Model pull"
  TaskKind.Chat -> "Chat"
}


@Composable
private fun BackgroundNotificationsItem(
  enabled: Boolean,
  onEnabledChange: (Boolean) -> Unit,
) {
  val permissionGranted = rememberNotificationPermissionGranted()
  val requestPermission = rememberNotificationPermissionRequest()
  val openSettings = rememberOpenNotificationSettings()

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Background task notifications",
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = "Notify when long-running tasks finish while the app is in the background.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = enabled,
          onCheckedChange = { checked ->
            onEnabledChange(checked)
            if (checked) requestPermission?.invoke()
          },
        )
      }

      if (permissionGranted != null) {
        val statusText = if (permissionGranted) {
          "System permission: allowed"
        } else {
          "System permission: not allowed"
        }
        Text(
          text = statusText,
          style = MaterialTheme.typography.bodySmall,
          color = if (permissionGranted) {
            MaterialTheme.colorScheme.onSurfaceVariant
          } else {
            MaterialTheme.colorScheme.error
          },
        )
      }

      if (enabled && permissionGranted == false) {
        Text(
          text = "Notifications are enabled in Alpha Thinker, but system permission is denied. " +
            "Open system settings to allow notifications.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (openSettings != null) {
          TextButton(onClick = openSettings) {
            Text("Open notification settings")
          }
        } else if (requestPermission != null) {
          TextButton(onClick = requestPermission) {
            Text("Request permission")
          }
        }
      }
    }
  }
}
