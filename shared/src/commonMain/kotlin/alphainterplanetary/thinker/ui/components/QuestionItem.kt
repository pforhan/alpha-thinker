package alphainterplanetary.thinker.ui.components

import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.ui.theme.Dimens
import alphainterplanetary.thinker.util.normalizeWhitespace
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun QuestionItem(
  question: Question,
  view: QuestionViewMode,
  phase: Phase,
  showPhasePill: Boolean,
  onRevealActions: (() -> Unit)?,
  onAnswerClick: () -> Unit,
) {

  PhaseCard(phase = phase, onClick = onAnswerClick) {
    Column {
      if (showPhasePill) {
        PhasePill(phase = phase)
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
      }
      val secondaryText = when {
        question.currentAnswer != null -> question.currentAnswer!!.text.normalizeWhitespace()
        question.isDraft -> question.draftText!!.normalizeWhitespace()
        else -> null
      }
      val hasSecondaryContent = secondaryText != null || question.isIgnored
      if (hasSecondaryContent) {
        Text(
          text = question.text,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          style = MaterialTheme.typography.bodyLarge
        )
      } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = question.text,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
          )
          if (onRevealActions != null) {
            IconButton(onClick = onRevealActions) {
              Icon(Icons.Default.MoreVert, contentDescription = "Question actions")
            }
          }
        }
      }

      if (question.isIgnored) {
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Default.Visibility,
                contentDescription = "Ignored",
                modifier = Modifier.size(Dimens.IconSizeSmall),
                tint = MaterialTheme.colorScheme.error,
              )
              Spacer(modifier = Modifier.width(Dimens.TightGap))
              Text(
                text = "Ignored",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
            if (secondaryText != null) {
              Spacer(modifier = Modifier.height(Dimens.TightGap))
              Text(
                text = secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
          if (onRevealActions != null) {
            IconButton(onClick = onRevealActions) {
              Icon(Icons.Default.MoreVert, contentDescription = "Question actions")
            }
          }
        }
      } else if (question.currentAnswer != null) {
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = secondaryText!!,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          if (onRevealActions != null) {
            IconButton(onClick = onRevealActions) {
              Icon(Icons.Default.MoreVert, contentDescription = "Question actions")
            }
          }
        }
      } else if (question.isDraft) {
        Spacer(modifier = Modifier.height(Dimens.ContentGap))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Default.Edit,
                contentDescription = "Draft",
                modifier = Modifier.height(Dimens.IconSizeSmall),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.width(Dimens.TightGap))
              Text(
                text = "Draft:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = secondaryText!!,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          if (onRevealActions != null) {
            IconButton(onClick = onRevealActions) {
              Icon(Icons.Default.MoreVert, contentDescription = "Question actions")
            }
          }
        }
      }
    }
  }
}

