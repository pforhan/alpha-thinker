package alphainterplanetary.thinker.database

import alphainterplanetary.thinker.database.migration.ActivityMigrations
import androidx.room3.AutoMigration
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import kotlinx.coroutines.Dispatchers

/**
 * The app's activity log database. Stores runtime/activity events separately
 * from [AppDatabase] (which holds projects, questions, answers, rounds, and
 * settings). Deliberately isolated so that clearing the log never affects core
 * project data.
 *
 * Schema version / migration policy: same as [AppDatabase] — bump [version] for
 * schema changes, prefer AutoMigration (schemas exported to `shared/schemas/`),
 * and register migrations in `database/migration/` via [getActivityDatabase].
 * Activity-log data is less critical than project data, but avoid destructive
 * wipes when a migration is straightforward.
 */
@Database(
  entities = [LogEntryEntity::class, GenerationMetricEntity::class],
  version = 7,
  exportSchema = true,
  autoMigrations = [
    AutoMigration(from = 5, to = 6),
    AutoMigration(from = 6, to = 7),
  ],
)
@ConstructedBy(ActivityDatabaseConstructor::class)
abstract class ActivityDatabase : RoomDatabase() {
  abstract fun logDao(): LogDao
  abstract fun generationMetricDao(): GenerationMetricDao
}

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object ActivityDatabaseConstructor : RoomDatabaseConstructor<ActivityDatabase> {
  override fun initialize(): ActivityDatabase
}

fun getActivityDatabase(builder: RoomDatabase.Builder<ActivityDatabase>): ActivityDatabase = builder
  .addMigrations(*ActivityMigrations)
  .fallbackToDestructiveMigration()
  .setQueryCoroutineContext(Dispatchers.Default)
  .build()