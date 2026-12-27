package alphainterplanetary.thinker.activitylog

import alphainterplanetary.thinker.database.ActivityDatabase
import alphainterplanetary.thinker.database.GenerationMetricEntity
import alphainterplanetary.thinker.tasks.TaskKind
import alphainterplanetary.thinker.util.runBestEffort

class RoomGenerationMetrics(database: ActivityDatabase) : GenerationMetrics {
  private val dao = database.generationMetricDao()

  override suspend fun record(metric: GenerationMetric) {
    runBestEffort {
      dao.insert(
        GenerationMetricEntity(
          taskKind = metric.taskKind.name,
          engineId = metric.engineId,
          modelId = metric.modelId,
          outcome = metric.outcome.name,
          durationMs = metric.durationMs,
          firstChunkMs = metric.firstChunkMs,
          promptChars = metric.promptChars,
          contextChars = metric.contextChars,
          responseChars = metric.responseChars,
          contextQuestionCount = metric.contextQuestionCount,
          timestampMillis = metric.timestamp.toEpochMilliseconds(),
        )
      )
    }
  }

  override suspend fun averageDurationMs(taskKind: TaskKind, defaultMs: Long): Long {
    val avg = runCatching { dao.averageSuccessDurationMs(taskKind.name) }.getOrNull()
    return avg?.takeIf { it > 0 } ?: defaultMs
  }

  override suspend fun averageFirstChunkMs(taskKind: TaskKind, defaultMs: Long): Long {
    val avg = runCatching { dao.averageSuccessFirstChunkMs(taskKind.name) }.getOrNull()
    return avg?.takeIf { it > 0 } ?: defaultMs
  }
}
