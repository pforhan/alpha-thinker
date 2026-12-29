package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.ui.platform.isMobilePlatform
import alphainterplanetary.thinker.ui.platform.rememberNotificationPermissionRequest
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * First-run welcome: explains the app, previews how it works, and asks for the initial
 * engine choice (and, on mobile, notification preference).
 */
@Composable
internal fun WelcomeWizardSheetContent(
  chrome: AppChromeState,
  onDismiss: () -> Unit,
) {
  var pane by remember { mutableIntStateOf(0) }
  val backgroundNotificationsEnabled by chrome.settings.backgroundNotificationsEnabled.collectAsState()
  val requestNotificationPermission = rememberNotificationPermissionRequest()
  val paneCount = if (isMobilePlatform) 3 else 2

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = Dimens.ScreenPadding)
      .padding(top = Dimens.SectionGap, bottom = Dimens.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f, fill = false)
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
    ) {
      AnimatedContent(targetState = pane, label = "welcome-pane") { currentPane ->
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap)) {
          when (currentPane) {
            0 -> WelcomeIntroPane()
            1 -> WelcomeEnginePane(chrome = chrome)
            else -> WelcomeNotificationsPane(
              enabled = backgroundNotificationsEnabled,
              onEnabledChange = { enabled ->
                chrome.settings.setBackgroundNotificationsEnabled(enabled)
                if (enabled) {
                  requestNotificationPermission?.invoke()
                }
              },
            )
          }
        }
      }
    }

    HorizontalDivider()
    WelcomeWizardActions(
      pane = pane,
      paneCount = paneCount,
      onSkip = {
        chrome.engines.selectEngine(EngineRef.Builtin(EngineKind.Offline))
        chrome.settings.setBackgroundNotificationsEnabled(false)
        onDismiss()
      },
      onBack = { pane = (pane - 1).coerceAtLeast(0) },
      onNext = { pane = (pane + 1).coerceAtMost(paneCount - 1) },
      onDone = onDismiss,
    )
  }
}

@Composable
private fun WelcomeWizardActions(
  pane: Int,
  paneCount: Int,
  onSkip: () -> Unit,
  onBack: () -> Unit,
  onNext: () -> Unit,
  onDone: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    TextButton(onClick = onSkip) {
      Text("Skip")
    }
    Text(
      text = "${pane + 1} / $paneCount",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.weight(1f))
    if (pane > 0) {
      OutlinedButton(onClick = onBack) {
        Text("Back")
      }
    }
    if (pane < paneCount - 1) {
      Button(onClick = onNext) {
        Text("Next")
      }
    } else {
      Button(onClick = onDone) {
        Text("Get started")
      }
    }
  }
}

@Composable
private fun WelcomeIntroPane() {
  Text(
    text = "Welcome to Alpha Thinker",
    style = MaterialTheme.typography.headlineSmall,
  )
  Text(
    text = "Alpha Thinker helps you plan projects through short rounds of focused " +
      "questions. Describe an idea, answer at your own pace, and build a plan you can act on.",
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  WelcomeDemo()
}

@Composable
private fun WelcomeEnginePane(chrome: AppChromeState) {
  Text(
    text = "Choose an engine",
    style = MaterialTheme.typography.headlineSmall,
  )
  EngineSelectionIntro()
  EngineSelectionContent(chrome = chrome)
}

@Composable
private fun WelcomeNotificationsPane(
  enabled: Boolean,
  onEnabledChange: (Boolean) -> Unit,
) {
  Text(
    text = "Notifications",
    style = MaterialTheme.typography.headlineSmall,
  )
  Text(
    text = "Alpha Thinker can run planning tasks in the background. Notifications let you " +
      "know when a task finishes so you can come back at the right time.",
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  NotificationPreferenceCard(
    enabled = enabled,
    onEnabledChange = onEnabledChange,
  )
}

@Composable
private fun NotificationPreferenceCard(
  enabled: Boolean,
  onEnabledChange: (Boolean) -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(Dimens.CardPadding),
      horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      verticalAlignment = Alignment.Top,
    ) {
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
      ) {
        Text(
          text = "Background task notifications",
          style = MaterialTheme.typography.titleMedium,
        )
        Text(
          text = "Get notified when question generation finishes while the app is in the " +
            "background. You can change this later in system settings.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Switch(
        checked = enabled,
        onCheckedChange = onEnabledChange,
      )
    }
  }
}

private enum class DemoStage {
  Typing,
  Thinking,
  Result,
}

/** A small looping fake flow that illustrates the app's question-generation experience. */
@Composable
private fun WelcomeDemo() {
  val fullSynopsis = "A mobile app that helps people plan weekend hikes with friends."
  val generatedTitle = "Weekend Hike Planner"
  val generatedQuestion = "Who is the main person this plan is for, and what does a successful " +
    "weekend hike look like for them?"

  var stage by remember { mutableStateOf(DemoStage.Typing) }
  var typedChars by remember { mutableIntStateOf(0) }

  LaunchedEffect(stage) {
    when (stage) {
      DemoStage.Typing -> {
        typedChars = 0
        while (typedChars < fullSynopsis.length) {
          delay(45.milliseconds)
          typedChars++
        }
        delay(700.milliseconds)
        stage = DemoStage.Thinking
      }

      DemoStage.Thinking -> {
        delay(1.6.seconds)
        stage = DemoStage.Result
      }

      DemoStage.Result -> {
        delay(4.seconds)
        stage = DemoStage.Typing
      }
    }
  }

  Box(modifier = Modifier.fillMaxWidth()) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = Dimens.ContentGap),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      shape = MaterialTheme.shapes.medium,
      border = BorderStroke(Dimens.OutlineStroke, MaterialTheme.colorScheme.outlineVariant),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(Dimens.CardPadding)
          .padding(top = Dimens.TightGap),
        verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        DemoField(
          label = "Synopsis",
          value = fullSynopsis.take(typedChars),
          placeholder = "Describe your idea...",
        )

        AnimatedContent(targetState = stage, label = "welcome-demo-stage") { currentStage ->
          Column(verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
            when (currentStage) {
              DemoStage.Typing -> {
                Spacer(modifier = Modifier.height(Dimens.IconSizeSmall))
              }

              DemoStage.Thinking -> {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(Dimens.IconLabelGap),
                ) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(Dimens.IconSizeSmall),
                    strokeWidth = Dimens.TightGap,
                  )
                  Text(
                    text = "Generating a title and questions...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              DemoStage.Result -> {
                DemoField(label = "Title", value = generatedTitle)
                DemoField(label = "Question", value = generatedQuestion)
              }
            }
          }
        }
      }
    }

    Surface(
      modifier = Modifier
        .padding(start = Dimens.CardPadding)
        .align(Alignment.TopStart),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      shape = MaterialTheme.shapes.small,
    ) {
      Text(
        text = "How it works",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = Dimens.TightGap),
      )
    }
  }
}

@Composable
private fun DemoField(
  label: String,
  value: String,
  placeholder: String = "",
) {
  Column(verticalArrangement = Arrangement.spacedBy(Dimens.TightGap)) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value.ifEmpty { placeholder },
      style = MaterialTheme.typography.bodyMedium,
      color = if (value.isEmpty()) {
        MaterialTheme.colorScheme.onSurfaceVariant
      } else {
        MaterialTheme.colorScheme.onSurface
      },
    )
  }
}
