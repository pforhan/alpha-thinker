package alphainterplanetary.thinker.engine

import alphainterplanetary.thinker.activitylog.ActivityRecord
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.logRequest
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.engine.core.PlanningContext
import alphainterplanetary.thinker.engine.core.PlanningEngine
import alphainterplanetary.thinker.engine.core.QuestionBatch
import alphainterplanetary.thinker.engine.core.SummarizedPhase
import alphainterplanetary.thinker.engine.runtime.LoggingPlanningEngine
import alphainterplanetary.thinker.engine.runtime.OfflinePlanningEngine
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.phases.BuiltInPhase
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.testutil.FakePlanningEngine
import alphainterplanetary.thinker.testutil.RecordingActivityLogger
import alphainterplanetary.thinker.testutil.question
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.test.runTest

/**
 * The decorator's remaining job is narrow: install the interaction's [alphainterplanetary.thinker.activitylog.LogScope],
 * and file the interaction's *own* outcome row only when the delegate reported
 * no request of its own (the Offline path, and any engine that fails before it
 * sends). Everything else is the engine's, one row pair per request.
 */
class LoggingPlanningEngineTest {

  @Test
  fun `a recommendation records its result under the activity id`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = FakePlanningEngine(), log = log)

    val title = engine.recommendTitle("Build a rocketship", activityId = "task-1")

    assertEquals("Recommended", title)
    assertEquals(1, log.entries.size, "nothing was sent to a model, so there is no prompt row")
    val terminal = log.entries.single()
    assertEquals("task-1", terminal.activityId)
    assertEquals(LogTopic.TitleRecommendation, terminal.topic)
    assertEquals(LogSource.Offline, terminal.source)
    assertEquals("response: Recommended", terminal.log)
    assertNull(terminal.raw, "an engine that never spoke to a model has no reply to keep")
  }

  @Test
  fun `questions record the produced texts in the response row`() = runTest {
    val delegate = FakePlanningEngine()
    delegate.questions += question(id = "first")
    delegate.questions += question(id = "second")
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = delegate, log = log)

    val questions = engine.generateQuestions(
      title = "T",
      synopsis = "S",
      previousQuestions = emptyList(),
      roundId = "r1",
      phase = BuiltInPhase.ScopeGoals,
      activityId = "task-2",
    ).questions

    assertEquals(2, questions.size)
    val terminal = log.entries.last()
    assertEquals(LogTopic.QuestionGeneration, terminal.topic)
    assertEquals(1, log.entries.size, "the result row, nothing else")
    assertTrue(terminal.log.startsWith("response: 2 questions, done=false"))
    assertTrue(terminal.log.contains("first"))
    assertTrue(terminal.log.contains("second"))
  }

  @Test
  fun `questions record the done signal in the response row`() = runTest {
    val delegate = FakePlanningEngine()
    delegate.done = true
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = delegate, log = log)

    engine.generateQuestions(
      title = "T",
      synopsis = "S",
      previousQuestions = emptyList(),
      roundId = "r1",
      phase = BuiltInPhase.ScopeGoals,
      activityId = "task-3",
    )

    val terminal = log.entries.last()
    assertEquals(LogTopic.QuestionGeneration, terminal.topic)
    assertTrue(terminal.log.startsWith("response: 0 questions, done=true"))
  }

  @Test
  fun `records the delegated engine's source on detail rows`() = runTest {
    val delegate = FakePlanningEngine()
    delegate.source = LogSource.RemoteLLM
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = delegate, log = log)

    engine.recommendTitle("Build a rocketship", activityId = "task-5")

    assertEquals(LogSource.RemoteLLM, log.entries.first().source)
  }

  @Test
  fun `a throwing engine records a failed row and still propagates`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(
      delegate = FakePlanningEngine().apply {
        generationFailure = PlanningEngine.AnalysisFailure("model exploded")
      },
      log = log,
    )

    try {
      engine.generateQuestions(
        title = "T",
        synopsis = "S",
        previousQuestions = emptyList(),
        roundId = "r9",
        phase = BuiltInPhase.Design,
        activityId = "task-4",
      )
      fail("expected the engine failure to propagate")
    } catch (e: PlanningEngine.AnalysisFailure) {
      assertEquals("model exploded", e.message)
    }

    val terminal = log.entries.last()
    assertEquals(LogTopic.QuestionGeneration, terminal.topic)
    assertEquals("task-4", terminal.activityId)
    assertEquals("failed: model exploded", terminal.log)
  }

  /**
   * The no-double-file rule: an engine that reported a request has already
   * written the activity's outcome, so the decorator's own row would be a
   * second, contradicting headline.
   */
  @Test
  fun `an engine that reported its own request files no second outcome row`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = ReplyingEngine(), log = log)

    engine.recommendTitle("A menu planner", activityId = "task-6")

    assertEquals(
      listOf(
        "prompt: SYSTEM\nTitle system\n\nUSER\nA menu planner",
        "response: Mobile Menu Planner"
      ),
      log.entries.map { it.log },
    )
  }

  /**
   * An interaction that fans out files one pair per request, all under the one
   * activity id, and the read model takes the activity's headline and batch
   * count from the *last* pair — so the request the activity is really about has
   * to be filed last.
   */
  @Test
  fun `two requests in one interaction file two pairs and the last drives the headline`() =
    runTest {
      val log = RecordingActivityLogger()
      val engine = LoggingPlanningEngine(delegate = SummarizingThenGenerating(), log = log)

      engine.generateQuestions(
        title = "T",
        synopsis = "S",
        previousQuestions = emptyList(),
        roundId = "r1",
        phase = BuiltInPhase.ScopeGoals,
        activityId = "task-7",
      )

      assertEquals(
        listOf(
          "prompt: SYSTEM\nSummarize",
          "response: a summary of earlier answers",
          "prompt: SYSTEM\nQuestions",
          "response: 3 questions, done=false\n• one\n• two\n• three",
        ),
        log.entries.map { it.log },
      )
      assertTrue(log.entries.all { it.activityId == "task-7" })
      assertEquals("Generated 3 questions", activity(log).summary)
    }

  /**
   * A sub-request's failure is the activity's failure — it is filed on the
   * sub-request's own row, and the parent neither swallows it nor re-files it.
   */
  @Test
  fun `a failed sub-request surfaces as the activity's failure headline`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(
      delegate = SummarizingThenGenerating(failSummary = true),
      log = log,
    )

    try {
      engine.generateQuestions(
        title = "T",
        synopsis = "S",
        previousQuestions = emptyList(),
        roundId = "r1",
        phase = BuiltInPhase.ScopeGoals,
        activityId = "task-8",
      )
      fail("expected the sub-request failure to propagate")
    } catch (e: PlanningEngine.AnalysisFailure) {
      assertEquals("couldn't be read", e.message)
    }

    assertEquals(
      listOf("prompt: SYSTEM\nSummarize", "failed: couldn't be read"),
      log.entries.map { it.log },
    )
    assertEquals("I am not able to help.", log.entries.last().raw, "the reply that caused it")
    val activity = activity(log)
    assertTrue(activity.hasError)
    assertEquals("failed: couldn't be read", activity.summary)
  }

  // ---------- the summarize interaction ----------

  /**
   * A summary the delegate produced itself is logged like any other
   * interaction — its own category, under the activity it was asked for, with
   * the summary as the response.
   */
  @Test
  fun `a summarize request records the summary under the activity id`() = runTest {
    val delegate = FakePlanningEngine().apply {
      summaries[BuiltInPhase.ScopeGoals] = "A menu planner for home cooks."
    }
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = delegate, log = log)

    val summary = engine.summarize(
      title = "T",
      synopsis = "S",
      phase = BuiltInPhase.ScopeGoals,
      transcript = "Q: MVP? / A: a menu planner",
      intent = PhaseSummaryIntent.Compaction,
      activityId = "task-9",
    )

    assertEquals("A menu planner for home cooks.", summary)
    val terminal = log.entries.single()
    assertEquals("task-9", terminal.activityId)
    assertEquals(LogTopic.CompactionSummary, terminal.topic)
    assertEquals("response: A menu planner for home cooks.", terminal.log)
  }

  /**
   * A phase-by-phase compaction is several summarize interactions in one task,
   * then the batch: one prompt/response pair each, all under the same activity
   * id, with the batch last so the activity still headlines the questions.
   */
  @Test
  fun `a phase-by-phase compaction files one pair per phase and the batch last`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = SummarizingTwiceThenGenerating(), log = log)

    engine.generateQuestions(
      title = "T",
      synopsis = "S",
      previousQuestions = emptyList(),
      roundId = "r1",
      phase = BuiltInPhase.Design,
      activityId = "task-10",
    )

    assertEquals(
      listOf(
        "prompt: SYSTEM\nSummarize Scope & Goals",
        "response: scope, in short",
        "prompt: SYSTEM\nSummarize Research",
        "response: research, in short",
        "prompt: SYSTEM\nQuestions",
        "response: 3 questions, done=false\n• one\n• two\n• three",
      ),
      log.entries.map { it.log },
    )
    assertTrue(log.entries.all { it.activityId == "task-10" })
    assertEquals("Generated 3 questions", activity(log).summary)
  }

  /**
   * Both facts are the delegate's: the decorator observes an engine, it doesn't
   * give one capabilities or lend it a context window. This is also the guard
   * against a decorated Offline engine being treated as though it had one.
   */
  @Test
  fun `the context window and the summarize capability are both the delegate's`() = runTest {
    val log = RecordingActivityLogger()

    val offline = LoggingPlanningEngine(
      FakePlanningEngine().apply { contextWindowTokens = null },
      log,
    )
    assertNull(offline.contextWindowTokens)
    assertFalse(offline.canSummarize(PhaseSummaryIntent.Compaction))

    val llm = LoggingPlanningEngine(
      FakePlanningEngine().apply {
        contextWindowTokens = 32_000
        summarizeSupported = true
      },
      log,
    )
    assertEquals(32_000, llm.contextWindowTokens)
    assertTrue(llm.canSummarize(PhaseSummaryIntent.Compaction))
  }

  /**
   * A refusal is still an interaction, so it files a failure row rather than
   * vanishing: the task that asked for it has to fail visibly, not silently
   * send a compacted prompt built from nothing.
   */
  @Test
  fun `an engine that cannot summarize fails the request rather than inventing one`() = runTest {
    val log = RecordingActivityLogger()
    val engine = LoggingPlanningEngine(delegate = OfflinePlanningEngine(), log = log)

    try {
      engine.summarize(
        title = "T",
        synopsis = "S",
        phase = BuiltInPhase.ScopeGoals,
        transcript = "Q: MVP? / A: a menu planner",
        intent = PhaseSummaryIntent.Compaction,
        activityId = "task-11",
      )
      fail("expected the engine to refuse")
    } catch (e: PlanningEngine.AnalysisFailure) {
      assertTrue(e.message.contains("summarize"))
    }

    val terminal = log.entries.single()
    assertEquals(LogTopic.CompactionSummary, terminal.topic)
    assertTrue(terminal.log.startsWith("failed: "))
  }

  private fun activity(log: RecordingActivityLogger): ActivityRecord =
    ActivityRecord.groupByActivity(log.entries).single()

  /**
   * The compaction shape the near-limit choice produces: a summarize request
   * per phase, oldest first, then the question batch they were making room for.
   */
  private class SummarizingTwiceThenGenerating :
    FakePlanningEngine(source = LogSource.RemoteLLM, summarizeSupported = true) {
    override suspend fun summarize(
      title: String,
      synopsis: String,
      phase: Phase,
      transcript: String,
      intent: PhaseSummaryIntent,
      activityId: String,
    ): String {
      val request = logRequest("SYSTEM\nSummarize ${phase.label}")
      val summary = "${phase.label.substringBefore(' ').lowercase()}, in short"
      request?.responded(summary, summary)
      return summary
    }

    override suspend fun generateQuestions(
      title: String,
      synopsis: String,
      previousQuestions: List<Question>,
      roundId: String,
      phase: Phase,
      activityId: String,
      priorSummaries: List<SummarizedPhase>,
    ): QuestionBatch {
      // The repository summarizes before it asks; modelled here as the calls
      // that happen on the way in, so the pairs land in the order they would.
      summarize(
        title, synopsis, BuiltInPhase.ScopeGoals, "", PhaseSummaryIntent.Compaction, activityId
      )
      summarize(
        title, synopsis, BuiltInPhase.Research, "", PhaseSummaryIntent.Compaction, activityId
      )
      val request = logRequest("SYSTEM\nQuestions")
      val batch = QuestionBatch(
        listOf(
          question(id = "one", roundId = roundId),
          question(id = "two", roundId = roundId),
          question(id = "three", roundId = roundId),
        ),
        false,
      )
      request?.responded(batch.summary(), """["one","two","three"]""")
      return batch
    }
  }

  /**
   * Stands in for an LLM-backed engine: files one request the way
   * [KoogPlanningEngine] does, reporting the reply it read.
   */
  private class ReplyingEngine : FakePlanningEngine(source = LogSource.RemoteLLM) {
    override suspend fun recommendTitle(synopsis: String, activityId: String): String {
      val request = logRequest("SYSTEM\nTitle system\n\nUSER\n$synopsis")
      val reply = "Mobile Menu Planner"
      request?.responded(reply, reply)
      return reply
    }

    override suspend fun generateQuestions(
      title: String,
      synopsis: String,
      previousQuestions: List<Question>,
      roundId: String,
      phase: Phase,
      activityId: String,
      priorSummaries: List<SummarizedPhase>,
    ): QuestionBatch = throw PlanningEngine.AnalysisFailure("not used")
  }

  /**
   * The fan-out shape: a sub-request (today, a summarizing request) followed by
   * the request the interaction is actually about — the one whose row the
   * activity's headline reads.
   */
  private class SummarizingThenGenerating(
    private val failSummary: Boolean = false,
  ) : FakePlanningEngine(source = LogSource.RemoteLLM) {
    override suspend fun generateQuestions(
      title: String,
      synopsis: String,
      previousQuestions: List<Question>,
      roundId: String,
      phase: Phase,
      activityId: String,
      priorSummaries: List<SummarizedPhase>,
    ): QuestionBatch {
      val summary = logRequest("SYSTEM\nSummarize")
      if (failSummary) {
        summary?.failed("couldn't be read", "I am not able to help.")
        throw PlanningEngine.AnalysisFailure("couldn't be read")
      }
      summary?.responded("a summary of earlier answers", "the summarized text")

      val request = logRequest("SYSTEM\nQuestions")
      val batch = QuestionBatch(
        listOf(
          question(id = "one", roundId = roundId),
          question(id = "two", roundId = roundId),
          question(id = "three", roundId = roundId),
        ),
        false,
      )
      request?.responded(batch.summary(), """["one","two","three"]""")
      return batch
    }
  }
}
