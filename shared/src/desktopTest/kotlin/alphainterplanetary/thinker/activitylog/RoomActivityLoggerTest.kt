package alphainterplanetary.thinker.activitylog

import alphainterplanetary.thinker.database.ActivityDatabase
import alphainterplanetary.thinker.database.LogEntryEntity
import alphainterplanetary.thinker.database.SettingsKey
import alphainterplanetary.thinker.database.getActivityDatabase
import alphainterplanetary.thinker.database.toEntity
import alphainterplanetary.thinker.testutil.FakeStorage
import alphainterplanetary.thinker.util.now
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class RoomActivityLoggerTest {

  private fun inMemory(): ActivityDatabase =
    getActivityDatabase(
      Room.inMemoryDatabaseBuilder<ActivityDatabase>().setDriver(BundledSQLiteDriver())
    )

  private fun Entry(
    activityId: String?,
    log: String,
    topic: LogTopic = LogTopic.QuestionGeneration,
    source: LogSource? = LogSource.RemoteLLM,
    step: LogStep = LogStep.Note,
    timestamp: Instant,
  ): LogEntryEntity = LogEntry(
    projectId = "p1",
    activityId = activityId,
    topic = topic,
    source = source,
    step = step,
    log = log,
    timestamp = timestamp,
  ).toEntity()

  private fun log(
    db: ActivityDatabase,
    storage: FakeStorage = FakeStorage(),
  ): RoomActivityLogger = RoomActivityLogger(
    database = db,
    storage = storage,
  )

  @Test
  fun `startup sweep prunes the whole log at the persisted retention window`() = runTest {
    val storage = FakeStorage().apply {
      settings[SettingsKey.ActivityLoggerRetentionDays.storageKey] = "30"
    }
    val db = inMemory()
    val dao = db.logDao()
    val now = now()

    dao.append(Entry("old-1", "response: x", step = LogStep.Response, timestamp = now - 40.days))
    dao.append(Entry("old-2", "response: y", step = LogStep.Response, timestamp = now - 20.days))
    dao.append(
      Entry(
        "fresh",
        "started: QuestionGeneration",
        LogTopic.TaskRun,
        LogSource.TaskRunner, step = LogStep.Started,
        timestamp = now - 1.days,
      )
    )

    log(db, storage = storage).runStartupSweep()

    assertEquals(
      listOf("old-2", "fresh"),
      dao.observeAll().first().map { it.activityId },
      "rows older than the 30-day window are pruned by row age; rows within it survive",
    )
  }

  @Test
  fun `prune with an explicit window deletes rows older than it`() = runTest {
    val db = inMemory()
    val dao = db.logDao()
    val now = Instant.fromEpochMilliseconds(10_000_000_000)

    dao.append(Entry("stale", "response: x", step = LogStep.Response, timestamp = now - 400.days))
    dao.append(Entry("recent", "response: y", step = LogStep.Response, timestamp = now - 1.days))

    val deleted = log(db).prune(retentionDays = 7, now = now)

    assertEquals(1, deleted)
    assertEquals(listOf("recent"), dao.observeAll().first().map { it.activityId })
  }

  @Test
  fun `entries returns the whole log and derived activities group by activity id`() = runTest {
    val db = inMemory()
    val dao = db.logDao()
    val now = Instant.fromEpochMilliseconds(10_000_000_000)
    dao.append(
      Entry(
        "a1",
        "started: QuestionGeneration",
        LogTopic.TaskRun,
        LogSource.TaskRunner, step = LogStep.Started,
        timestamp = now,
      )
    )
    dao.append(Entry("a1", "response: done", step = LogStep.Response, timestamp = now + 1.days))
    dao.append(
      Entry(
        "a2",
        "response: title",
        LogTopic.TitleRecommendation, step = LogStep.Response,
        timestamp = now + 2.days,
      )
    )

    val roomLog = log(db)
    val grouped = ActivityRecord.groupByActivity(roomLog.entries().first())

    assertEquals(listOf("a2", "a1"), grouped.map { it.activityId })
    assertEquals("Recommended title: title", grouped.first().summary)
  }

  @Test
  fun `latestActivity returns the newest activity with its error flag`() = runTest {
    val db = inMemory()
    val dao = db.logDao()
    val now = Instant.fromEpochMilliseconds(10_000_000_000)
    dao.append(Entry("a1", "response: done", step = LogStep.Response, timestamp = now))
    dao.append(
      Entry(
        "a2",
        "started: QuestionGeneration",
        LogTopic.TaskRun,
        LogSource.TaskRunner, step = LogStep.Started,
        timestamp = now + 1.days,
      )
    )
    dao.append(
      Entry(
        "a2",
        "failed: model exploded",
        step = LogStep.Failed,
        timestamp = now + 1.days
      )
    )

    val latest = log(db).latestActivity().first()

    assertNotNull(latest)
    assertEquals("a2", latest.activityId)
    assertEquals(latest.hasError, true)
    assertEquals("Question generation failed: model exploded", latest.summary)
  }

  @Test
  fun `latestActivity folds only the most recent rows`() = runTest {
    val db = inMemory()
    val dao = db.logDao()
    val now = Instant.fromEpochMilliseconds(10_000_000_000)
    // An older activity buried under the row limit, then a newer one.
    repeat(ActivityLogger.RecentActivityRowLimit) {
      dao.append(Entry("old", "response: buried", step = LogStep.Response, timestamp = now))
    }
    dao.append(
      Entry(
        "new",
        "response: fresh",
        LogTopic.TitleRecommendation, step = LogStep.Response,
        timestamp = now + 1.days,
      )
    )

    val latest = log(db).latestActivity().first()

    assertEquals("new", latest?.activityId)
    assertEquals("Recommended title: fresh", latest?.summary)
  }

  @Test
  fun `latestActivity is null on an empty log`() = runTest {
    val db = inMemory()

    val latest = log(db).latestActivity().first()

    assertEquals(null, latest)
  }

  /**
   * The raw payload is the whole evidence for a failed parse, so it has to
   * survive the round trip to disk — including one that looks like prose
   * rather than the JSON the parser wanted.
   */
  @Test
  fun `a row's raw payload survives persistence`() = runTest {
    val db = inMemory()
    val raw = "Sure! Here are some questions:\n- What is the MVP?"
    db.logDao().append(
      LogEntry(
        projectId = "p1",
        activityId = "a1", topic = LogTopic.QuestionGeneration,
        source = LogSource.RemoteLLM, step = LogStep.Failed,
        log = "failed: The model didn't reply with a JSON array of question strings",
        timestamp = now(),
        raw = raw,
      ).toEntity(),
    )

    assertEquals(raw, log(db).entries().first().single().raw)
  }

  @Test
  fun `clear wipes the whole log`() = runTest {
    val db = inMemory()
    val dao = db.logDao()
    val now = Instant.fromEpochMilliseconds(10_000_000_000)

    dao.append(Entry("a1", "response: x", step = LogStep.Response, timestamp = now))
    dao.append(Entry("a1", "response: y", step = LogStep.Response, timestamp = now + 1.days))

    log(db).clear()

    assertTrue(dao.observeAll().first().isEmpty())
  }
}
