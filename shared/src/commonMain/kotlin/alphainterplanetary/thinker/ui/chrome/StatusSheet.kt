package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.activitylog.ActivityRecord
import alphainterplanetary.thinker.ui.components.ChevronRow
import alphainterplanetary.thinker.ui.theme.Dimens
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The status detail behind the header's status cluster: the engine that will
 * run, what it will and will not do, and how the last activity went.
 */
@Composable
internal fun StatusSheetContent(
  status: EngineStatus,
  latestActivity: ActivityRecord?,
  onOpenIntelligence: () -> Unit,
  onOpenActivityLog: () -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(bottom = Dimens.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
  ) {
    Text(
      text = status.label,
      style = MaterialTheme.typography.titleMedium,
    )
    Text(
      text = status.description,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (status.kind.usesLlm) {
      StatusDetailRow(label = "Endpoint", value = status.endpoint.ifBlank { "Needs setup" })
      StatusDetailRow(label = "Model", value = status.model.ifBlank { "Needs setup" })
    }

    if (latestActivity != null) {
      HorizontalDivider()
      LastActivityRow(
        latestActivity = latestActivity,
        onClick = onOpenActivityLog,
      )
    }

    HorizontalDivider()
    ChevronRow(
      title = "Change engine…",
      modifier = Modifier.clickable(onClick = onOpenIntelligence),
    )
  }
}

/**
 * The last-activity row's sentence: which engine ran it, then how it went.
 */
internal fun lastActivityLabel(activity: ActivityRecord): String {
  val engine = activity.source?.label
  return if (engine != null) {
    "Last $engine activity: ${activity.summary}"
  } else {
    "Last activity: ${activity.summary}"
  }
}

@Composable
private fun StatusDetailRow(label: String, value: String) {
  Column(verticalArrangement = Arrangement.spacedBy(Dimens.TightGap)) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
    )
  }
}

@Composable
private fun LastActivityRow(
  latestActivity: ActivityRecord,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(vertical = Dimens.ActionRowVerticalPadding),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = lastActivityLabel(latestActivity),
      style = MaterialTheme.typography.bodyMedium,
      color = if (latestActivity.hasError) {
        MaterialTheme.colorScheme.error
      } else {
        MaterialTheme.colorScheme.onSurfaceVariant
      },
      modifier = Modifier.weight(1f),
    )
    Spacer(modifier = Modifier.width(Dimens.IconLabelGap))
    Icon(
      imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
