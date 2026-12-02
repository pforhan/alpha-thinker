package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.ui.navigation.AppRoute
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The tools index: jumps into the app's working surfaces and data-movement flows.
 *
 * The log and task manager are screens, so opening them navigates away from the
 * sheet; export and import are sheets themselves, so they stack on top and back
 * returns here.
 */
@Composable
internal fun ToolsSheetContent(chrome: AppChromeState) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(bottom = Dimens.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
  ) {
    ToolCard(
      title = "Activity Log",
      description = "Review recent engine activity, prompts, responses, and errors.",
      buttonLabel = "Open Activity Log",
      onClick = { chrome.navigate(AppRoute.ActivityLog) },
    )

    ToolCard(
      title = "Task Manager",
      description = "See running and recent background tasks, and cancel work in flight.",
      buttonLabel = "Open Task Manager",
      onClick = { chrome.navigate(AppRoute.TaskManager) },
    )

    Card(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier.padding(Dimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        Text(
          text = "Export and import",
          style = MaterialTheme.typography.titleSmall,
        )
        Text(
          text = "Save projects to portable files, or bring exported projects back in.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
        ) {
          Button(
            onClick = { chrome.openSheet(ChromeSheet.ExportProjects) },
            modifier = Modifier.weight(1f),
          ) {
            Text("Export")
          }
          Button(
            onClick = { chrome.openSheet(ChromeSheet.ImportProjects) },
            modifier = Modifier.weight(1f),
          ) {
            Text("Import")
          }
        }
      }
    }
  }
}

@Composable
private fun ToolCard(
  title: String,
  description: String,
  buttonLabel: String,
  onClick: () -> Unit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(Dimens.CardPadding),
      verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
      )
      Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(buttonLabel)
      }
    }
  }
}
