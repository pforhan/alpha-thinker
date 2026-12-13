package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.ui.format.UntitledProjectLabel
import alphainterplanetary.thinker.ui.navigation.AppRoute
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.util.normalizeWhitespace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * The tools index: jumps into the app's working surfaces and data-movement flows.
 *
 * The log and task manager are screens, so opening them navigates away from the
 * sheet; export and import are sheets themselves, so they stack on top and back
 * returns here.
 */
@Composable
internal fun ToolsSheetContent(chrome: AppChromeState) {
  val scope = rememberCoroutineScope()
  var showingDeleteSelection by remember { mutableStateOf(false) }
  var activeProjectsForDelete by remember { mutableStateOf<List<Project>>(emptyList()) }
  var selectedDeleteIds by remember { mutableStateOf(setOf<String>()) }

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

    Card(modifier = Modifier.fillMaxWidth()) {
      Column(
        modifier = Modifier.padding(Dimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
      ) {
        Text(
          text = "Dangerous",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.error,
        )
        Text(
          text = "Move selected projects to Trash. You can restore projects from Trash or delete them there permanently.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
          onClick = {
            scope.launch {
              val active = chrome.projects.getAllProjects()
              activeProjectsForDelete = active
              selectedDeleteIds = emptySet()
              showingDeleteSelection = true
            }
          },
          modifier = Modifier.fillMaxWidth(),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
        ) {
          Text("Delete selected projects...")
        }
      }
    }
  }

  if (showingDeleteSelection) {
    val allSelected = activeProjectsForDelete.isNotEmpty() &&
      selectedDeleteIds.size == activeProjectsForDelete.size
    AlertDialog(
      onDismissRequest = { showingDeleteSelection = false },
      title = { Text("Delete selected projects?") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
          Text(
            "Select projects to move to Trash. You can restore them later, or delete them permanently from Trash. " +
              "Export projects first if you want to keep a copy.",
          )
          if (activeProjectsForDelete.isEmpty()) {
            Text(
              text = "No active projects to move to Trash.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap),
            ) {
              TextButton(
                onClick = {
                  selectedDeleteIds = activeProjectsForDelete.map { it.id }.toSet()
                },
                enabled = !allSelected,
              ) {
                Text("Select all")
              }
              TextButton(
                onClick = { selectedDeleteIds = emptySet() },
                enabled = selectedDeleteIds.isNotEmpty(),
              ) {
                Text("Unselect all")
              }
            }
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = Dimens.SelectionListMaxHeight)
                .verticalScroll(rememberScrollState()),
            ) {
              activeProjectsForDelete.forEach { project ->
                val selected = project.id in selectedDeleteIds
                val label = project.title.normalizeWhitespace().ifBlank { UntitledProjectLabel }
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      selectedDeleteIds = if (selected) {
                        selectedDeleteIds - project.id
                      } else {
                        selectedDeleteIds + project.id
                      }
                    }
                    .padding(vertical = Dimens.TightGap),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Checkbox(
                    checked = selected,
                    onCheckedChange = { checked ->
                      selectedDeleteIds = if (checked) {
                        selectedDeleteIds + project.id
                      } else {
                        selectedDeleteIds - project.id
                      }
                    },
                  )
                  Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = Dimens.ContentGap),
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            val ids = selectedDeleteIds.toList()
            showingDeleteSelection = false
            scope.launch {
              chrome.projects.softDeleteProjects(ids)
              val message = if (ids.size == 1) {
                "Moved 1 project to Trash."
              } else {
                "Moved ${ids.size} projects to Trash."
              }
              chrome.showMessage(message)
            }
          },
          enabled = selectedDeleteIds.isNotEmpty(),
          colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.error,
          ),
        ) {
          Text("Move to Trash")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.ContentGap)) {
          TextButton(
            onClick = {
              showingDeleteSelection = false
              chrome.openSheet(ChromeSheet.ExportProjects)
            },
          ) {
            Text("Export first")
          }
          TextButton(onClick = { showingDeleteSelection = false }) {
            Text("Cancel")
          }
        }
      },
    )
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
