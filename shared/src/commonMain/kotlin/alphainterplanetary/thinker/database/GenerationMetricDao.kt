package alphainterplanetary.thinker.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** Durable store for generation timing/outcome actuals. */
@Dao
interface GenerationMetricDao {
  @Insert
  suspend fun insert(metric: GenerationMetricEntity)

  @Query("SELECT * FROM generation_metrics ORDER BY timestampMillis DESC")
  fun observeAll(): Flow<List<GenerationMetricEntity>>

  @Query(
    "SELECT AVG(durationMs) FROM generation_metrics WHERE taskKind = :taskKind AND outcome = 'Succeeded'"
  )
  suspend fun averageSuccessDurationMs(taskKind: String): Long?

  @Query(
    "SELECT AVG(firstChunkMs) FROM generation_metrics WHERE taskKind = :taskKind AND outcome = 'Succeeded' AND firstChunkMs IS NOT NULL"
  )
  suspend fun averageSuccessFirstChunkMs(taskKind: String): Long?
}
