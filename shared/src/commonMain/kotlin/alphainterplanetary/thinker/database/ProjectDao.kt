package alphainterplanetary.thinker.database

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert

@Dao
interface ProjectDao {
  @Upsert
  suspend fun upsertProject(project: ProjectEntity): Long

  @Transaction
  @Query("SELECT * FROM projects WHERE id = :id")
  suspend fun getProjectWithQuestions(id: String): ProjectWithQuestions?

  @Transaction
  @Query("SELECT * FROM projects WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
  suspend fun getActiveProjectsWithQuestions(): List<ProjectWithQuestions>

  @Transaction
  @Query("SELECT * FROM projects WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
  suspend fun getDeletedProjectsWithQuestions(): List<ProjectWithQuestions>

  @Transaction
  @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
  suspend fun getAllProjectsWithQuestions(): List<ProjectWithQuestions>

  @Query("SELECT EXISTS(SELECT 1 FROM projects WHERE deletedAt IS NOT NULL LIMIT 1)")
  suspend fun hasDeletedProjects(): Boolean

  @Query("SELECT COUNT(*) FROM projects WHERE deletedAt IS NOT NULL")
  suspend fun deletedProjectCount(): Int

  @Query("UPDATE projects SET deletedAt = :deletedAtEpochMs, updatedAt = :deletedAtEpochMs WHERE id = :id AND deletedAt IS NULL")
  suspend fun softDeleteProject(id: String, deletedAtEpochMs: Long)

  @Query("UPDATE projects SET deletedAt = :deletedAtEpochMs, updatedAt = :deletedAtEpochMs WHERE deletedAt IS NULL")
  suspend fun softDeleteAllActive(deletedAtEpochMs: Long)

  @Query("UPDATE projects SET deletedAt = NULL, updatedAt = :updatedAt WHERE id = :id AND deletedAt IS NOT NULL")
  suspend fun restoreSoftDeletedProject(id: String, updatedAt: Long)

  @Query("DELETE FROM projects WHERE id = :id")
  suspend fun deleteProject(id: String)

  @Query("DELETE FROM projects")
  suspend fun deleteAllProjects()

  @Query("DELETE FROM projects WHERE deletedAt IS NOT NULL")
  suspend fun deleteAllDeletedProjects()

  @Query("UPDATE projects SET updatedAt = :updatedAt WHERE id = :projectId")
  suspend fun updateProjectUpdatedAt(projectId: String, updatedAt: Long)
}
