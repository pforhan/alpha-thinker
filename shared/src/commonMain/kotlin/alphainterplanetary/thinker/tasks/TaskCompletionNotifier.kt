package alphainterplanetary.thinker.tasks

import alphainterplanetary.thinker.di.PlatformContext

/**
 * Posts a system notification when a long-running task completes.
 *
 * Best-effort and platform-dependent: Android/iOS may show a local
 * notification when the app is backgrounded; desktop/web no-op. Callers should
 * only notify for user-meaningful task completions (not routine cancellations).
 */
interface TaskCompletionNotifier {
  fun notifyTaskCompleted(task: GenerationTask) {}
}

object NoOpTaskCompletionNotifier : TaskCompletionNotifier

expect fun provideTaskCompletionNotifier(platformContext: PlatformContext): TaskCompletionNotifier

data class TaskNotificationContent(
  val title: String,
  val body: String,
)

fun GenerationTask.toNotificationContent(): TaskNotificationContent {
  val project = projectName?.takeIf { it.isNotBlank() }
  val detail = completionMessage?.takeIf { it.isNotBlank() }
  val failed = status == TaskStatus.Failed
  val title = when {
    failed -> "${kind.displayLabel} failed"
    kind == TaskKind.QuestionGeneration -> "Questions ready"
    kind == TaskKind.TitleRecommendation -> "Project title ready"
    kind == TaskKind.SynopsisRewrite -> "Synopsis updated"
    kind == TaskKind.AutoArchive -> "Question review complete"
    kind == TaskKind.Export -> "Export ready"
    kind == TaskKind.OllamaModelPull -> "Model download complete"
    kind == TaskKind.Chat -> "Chat response ready"
    else -> "${kind.displayLabel} complete"
  }
  val body = when {
    detail != null -> detail
    failed -> {
      val errorDetail = error?.takeIf { it.isNotBlank() && it != "Task cancelled" }
      val target = project ?: modelId?.takeIf { it.isNotBlank() }
      when {
        errorDetail != null && target != null -> "$target: $errorDetail"
        errorDetail != null -> errorDetail
        target != null -> "Couldn't finish ${kind.displayLabel.lowercase()} for $target."
        else -> "Alpha Thinker couldn't finish this task."
      }
    }
    project != null -> "${kind.displayLabel} finished for $project."
    kind == TaskKind.OllamaModelPull && !modelId.isNullOrBlank() -> "Downloaded $modelId."
    !modelId.isNullOrBlank() -> "${kind.displayLabel} finished for $modelId."
    else -> "Alpha Thinker finished while the app was in the background."
  }
  return TaskNotificationContent(title = title, body = body)
}
