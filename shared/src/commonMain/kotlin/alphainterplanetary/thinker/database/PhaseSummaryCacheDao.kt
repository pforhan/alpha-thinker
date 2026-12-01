package alphainterplanetary.thinker.database

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert

@Dao
interface PhaseSummaryCacheDao {
  @Upsert
  suspend fun upsert(entry: PhaseSummaryCacheEntity)

  @Query(
    """
    SELECT * FROM phase_summary_cache
    WHERE projectId = :projectId
      AND phaseKey = :phaseKey
      AND intent = :intent
      AND engineIdentity = :engineIdentity
      AND inputFingerprint = :inputFingerprint
    LIMIT 1
    """
  )
  suspend fun getMatching(
    projectId: String,
    phaseKey: String,
    intent: String,
    engineIdentity: String,
    inputFingerprint: String,
  ): PhaseSummaryCacheEntity?

  @Query(
    """
    DELETE FROM phase_summary_cache
    WHERE projectId = :projectId
      AND phaseKey = :phaseKey
      AND intent = :intent
      AND engineIdentity = :engineIdentity
    """
  )
  suspend fun deleteForSlot(
    projectId: String,
    phaseKey: String,
    intent: String,
    engineIdentity: String,
  )

  @Query("DELETE FROM phase_summary_cache WHERE projectId = :projectId")
  suspend fun deleteForProject(projectId: String)
}
