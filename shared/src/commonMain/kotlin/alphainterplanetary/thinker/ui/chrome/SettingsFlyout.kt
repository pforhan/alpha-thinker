package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.ui.components.ChevronRow
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.ui.tools.ToolsUiState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

/**
 * The header's settings flyout: an index of everything the chrome can change,
 * with each row showing its current value, over the subscreens it opens.
 *
 * It is an index rather than a form on purpose. A long scroll screen of controls
 * hides the two things a flyout makes obvious: what is set right now, and how
 * many decisions are involved. `Tune` is the anchor rather than ⋮ because ⋮
 * reads as "more actions" and this is settings, not actions.
 *
 * Rows carry no leading icon (the value is the point, and three repeated glyphs
 * per group is noise) and are ordered Status, Settings, Tools.
 */
@Composable
internal fun SettingsFlyoutButton(
  chrome: AppChromeState,
  status: EngineStatus,
  modifier: Modifier = Modifier,
) {
  var expanded by remember { mutableStateOf(false) }
  val phaseTheme by chrome.settings.phaseTheme.collectAsState()
  val engineDelay by chrome.tools.engineDelay.collectAsState()
  val uiState by chrome.tools.uiState.collectAsState()

  // The tools ViewModel reports its one-shot result here — in the header, which
  // is composed on every screen — so a result is visible even after the user
  // navigated away from the surface that started it.
  LaunchedEffect(uiState) {
    when (val state = uiState) {
      is ToolsUiState.Success -> {
        chrome.showMessage(state.message)
        chrome.tools.consumeUiState()
      }

      is ToolsUiState.Error -> {
        chrome.showMessage(state.message)
        chrome.tools.consumeUiState()
      }

      ToolsUiState.Idle, ToolsUiState.Generating -> Unit
    }
  }

  Box(modifier = modifier) {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Filled.Tune, contentDescription = "Settings and tools")
    }
    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
    ) {
      // Intelligence, with the engine's capabilities rendered as the same pills
      // the header shows rather than as three rows of prose. Title and pills are
      // one tap target: they answer the same question, so splitting them into a
      // status entry and a separate Intelligence row made the user read the same
      // sentence twice and tap twice to reach the engine.
      IntelligenceFlyoutRow(
        status = status,
        engineLabel = status.label,
        onClick = {
          expanded = false
          chrome.openSheet(ChromeSheet.Status)
        },
      )
      FlyoutRow(
        title = "Phase colors",
        value = phaseTheme.label,
        onClick = {
          expanded = false
          chrome.openSheet(ChromeSheet.PhaseColors)
        },
      )
      FlyoutRow(
        title = "Testing",
        value = if (engineDelay.enabled) "On" else "Off",
        onClick = {
          expanded = false
          chrome.openSheet(ChromeSheet.Testing)
        },
      )

      HorizontalDivider()
      FlyoutRow(
        title = "Tools",
        onClick = {
          expanded = false
          chrome.openSheet(ChromeSheet.Tools)
        },
      )
    }
  }
}

/**
 * The Intelligence item: the selected engine, the capability pills beneath it,
 * and one tap target for both — the status popup, which is where the detail and
 * the engine picker both live. It reuses [StatusPillRow], so the flyout cannot
 * drift from the header's rendering of the same three states.
 */
@Composable
private fun IntelligenceFlyoutRow(
  status: EngineStatus,
  engineLabel: String,
  onClick: () -> Unit,
) {
  DropdownMenuItem(
    text = {
      Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = "Intelligence",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
          )
          Text(
            text = engineLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(modifier = Modifier.height(Dimens.TightGap))
        StatusPillRow(status = status)
      }
    },
    trailingIcon = {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
      )
    },
    onClick = onClick,
  )
}

/** One flyout row: title, current value, and the chevron that says it opens more. */
@Composable
private fun FlyoutRow(
  title: String,
  value: String? = null,
  onClick: () -> Unit,
) {
  DropdownMenuItem(
    text = { ChevronRow(title = title, value = value) },
    onClick = onClick,
  )
}


