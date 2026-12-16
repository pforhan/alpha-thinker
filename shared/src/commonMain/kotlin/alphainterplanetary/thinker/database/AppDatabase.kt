package alphainterplanetary.thinker.database

import alphainterplanetary.thinker.database.migration.AppMigrations
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import kotlinx.coroutines.Dispatchers

/**
 * The app's primary Room database containing projects, questions, answers,
 * rounds, and settings. This is distinct from [ActivityDatabase], which stores
 * the activity log in another file.
 *
 * Schema version / migration policy:
 * - Bump [version] for every schema change.
 * - Prefer Room `AutoMigration` for additive/simple changes. Schema JSONs are
 *   exported to `shared/schemas/` (`exportSchema = true`); check in the updated
 *   schema for every version bump.
 * - Place migration specs/objects in a `database/migration/` subpackage and
 *   register them via `getRoomDatabase()` (e.g. `AppMigrations`).
 * - `androidx.room3.migration.Migration` is commonMain-safe, but raw SQL is
 *   awkward because `SQLiteConnection.prepare()` is not in the common expect
 *   API (non-web is non-suspend, web/wasm is suspend). If a hand-written SQL
 *   migration is needed, add a tiny expect/actual `execSql(...)` helper and keep
 *   the migration body in commonMain.
 * - Keep `fallbackToDestructiveMigration()` only as an explicit last-resort/dev
 *   safeguard; normal schema bumps should migrate, not wipe user data.
 */
@Database(
  entities = [
    ProjectEntity::class,
    QuestionEntity::class,
    AnswerEntity::class,
    RoundEntity::class,
    SettingsEntity::class,
    EngineInstanceEntity::class,
    EngineSelectionStateEntity::class,
    ExportArtifactEntity::class,
    PhaseSummaryCacheEntity::class,
  ],
  version = 22,
  exportSchema = true
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
  abstract fun projectDao(): ProjectDao
  abstract fun questionDao(): QuestionDao
  abstract fun answerDao(): AnswerDao
  abstract fun roundDao(): RoundDao
  abstract fun settingsDao(): SettingsDao
  abstract fun engineInstanceDao(): EngineInstanceDao
  abstract fun engineSelectionStateDao(): EngineSelectionStateDao
  abstract fun exportArtifactDao(): ExportArtifactDao
  abstract fun phaseSummaryCacheDao(): PhaseSummaryCacheDao
}

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
  override fun initialize(): AppDatabase
}

/**
 * Builds the app [RoomDatabase]. When migrations are added, register them here
 * (`.addMigrations(*AppMigrations)`) before `.fallbackToDestructiveMigration()`
 * so supported upgrades migrate; fallback remains a last resort for unknown old
 * versions.
 *
 * Destructive upgrades clear persisted data, including export metadata; managed
 * export files may be orphaned and should be treated as best-effort cleanup.
 */
fun getRoomDatabase(builder: RoomDatabase.Builder<AppDatabase>): AppDatabase {
  return builder
    .addMigrations(*AppMigrations)
    .fallbackToDestructiveMigration()
    .setQueryCoroutineContext(Dispatchers.Default)
    .build()
}