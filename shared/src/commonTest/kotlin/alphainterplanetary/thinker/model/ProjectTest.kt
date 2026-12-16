package alphainterplanetary.thinker.model

import alphainterplanetary.thinker.phases.BuiltInPhase
import alphainterplanetary.thinker.testutil.answeredQuestion
import alphainterplanetary.thinker.testutil.draftQuestion
import alphainterplanetary.thinker.testutil.ignoredQuestion
import alphainterplanetary.thinker.testutil.question
import alphainterplanetary.thinker.testutil.round
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ProjectTest {

  private fun project(vararg qs: Question) = Project(
    id = "p",
    synopsis = "s",
    title = "t",
    status = "Draft",
    questions = qs.toList(),
    createdAt = Instant.fromEpochMilliseconds(0),
    updatedAt = Instant.fromEpochMilliseconds(0)
  )

  private fun firstThree(p: Project): List<String> =
    p.unansweredQuestions.map { it.id }.take(3)

  // ---------- invariant rails ----------

  @Test
  fun `draft state requires an answer snapshot`() {
    assertFailsWith<IllegalArgumentException> {
      Question(
        id = "q",
        text = "Q",
        timestamp = Instant.fromEpochMilliseconds(0),
        roundId = "ctx",
        answerState = AnswerState.Draft,
        answers = emptyList(),
      )
    }
  }

  @Test
  fun `answered state requires an answer snapshot`() {
    assertFailsWith<IllegalArgumentException> {
      Question(
        id = "q",
        text = "Q",
        timestamp = Instant.fromEpochMilliseconds(0),
        roundId = "ctx",
        answerState = AnswerState.Answered,
        answers = emptyList(),
      )
    }
  }

  @Test
  fun `answerState helpers expose committed vs draft state`() {
    val committed =
      Answer(id = "a1", questionId = "q", text = "A", createdAt = Instant.fromEpochMilliseconds(0))
    val draft =
      Answer(id = "d1", questionId = "q", text = "D", createdAt = Instant.fromEpochMilliseconds(1))

    val answered = Question(
      id = "q",
      text = "Q",
      timestamp = Instant.fromEpochMilliseconds(0),
      roundId = "ctx",
      answerState = AnswerState.Answered,
      answers = listOf(committed),
    )
    assertEquals("a1", answered.answerId)
    assertNull(answered.draftAnswerId)
    assertEquals("A", answered.currentAnswer?.text)
    assertNull(answered.currentDraft)

    val drafted = Question(
      id = "q",
      text = "Q",
      timestamp = Instant.fromEpochMilliseconds(0),
      roundId = "ctx",
      answerState = AnswerState.Draft,
      answers = listOf(draft),
    )
    assertNull(drafted.answerId)
    assertEquals("d1", drafted.draftAnswerId)
    assertNull(drafted.currentAnswer)
    assertEquals("D", drafted.currentDraft?.text)
  }

  // ---------- deck mechanics ----------

  @Test
  fun `moveToEnd pushes the question to the back of the list`() {
    val p = project(question("a"), question("b"), question("c"), question("d"))
    assertEquals(listOf("a", "b", "c", "d"), p.questionOrderIds)
    assertEquals(listOf("a", "c", "d", "b"), p.moveToEnd("b").questionOrderIds)
  }

  @Test
  fun `askLater on the first visible question rotates the deck - pulling in the next one`() {
    val p = project(question("a"), question("b"), question("c"), question("d"))
    assertEquals(listOf("a", "b", "c"), firstThree(p))

    val after = p.moveToEnd("a")
    // a moved to the back, so b/c/d now lead the order
    assertEquals(listOf("b", "c", "d", "a"), after.questionOrderIds)
    // and the visible three now pull in d
    assertEquals(listOf("b", "c", "d"), firstThree(after))
  }

  @Test
  fun `rotateToEnd moves the given questions to the back`() {
    val p = project(
      question("a"), question("b"), question("c"),
      question("d"), question("e")
    )
    assertEquals(listOf("a", "b", "c"), firstThree(p))

    val after = p.rotateToEnd(listOf("a", "b", "c"))
    assertEquals(listOf("d", "e", "a", "b", "c"), after.questionOrderIds)
    assertEquals(listOf("d", "e", "a"), firstThree(after))
  }

  @Test
  fun `shuffleUnanswered keeps the visible three and randomizes the rest`() {
    val p = project(
      question("a"), question("b"), question("c"),
      question("d"), question("e"), question("f")
    )

    val after = p.shuffleUnanswered(visibleCount = 3, random = Random(1))

    // Visible three move to the end of the unanswered sequence.
    assertEquals(listOf("a", "b", "c"), after.questionOrderIds.takeLast(3))
    // The rest are the same questions, in some (randomized) order.
    assertEquals(setOf("d", "e", "f"), after.questionOrderIds.take(3).toSet())
    assertEquals(p.questionOrderIds.toSet(), after.questionOrderIds.toSet())
  }

  @Test
  fun `shuffleUnanswered is a no-op when all unanswered are visible`() {
    val p = project(question("a"), question("b"), question("c"))

    val after = p.shuffleUnanswered(visibleCount = 3, random = Random(1))

    assertEquals(p.questionOrderIds, after.questionOrderIds)
  }

  @Test
  fun `shuffleUnanswered preserves non-unanswered question positions`() {
    val p = project(
      question("a"),
      answeredQuestion("x"),
      question("b"),
      question("c"),
      question("d"),
      question("e"),
    )

    val after = p.shuffleUnanswered(visibleCount = 3, random = Random(2))

    assertEquals("x", after.questions[1].id)
    assertTrue(after.questions[1].isAnswered)
    val unansweredIds = after.unansweredQuestions.map { it.id }
    assertEquals(listOf("a", "b", "c"), unansweredIds.takeLast(3))
    assertEquals(setOf("d", "e"), unansweredIds.take(2).toSet())
  }

  @Test
  fun `askLater on last question is a no-op`() {
    val p = project(question("a"), question("b"), question("c"))
    val moved = p.moveToEnd("c")
    assertEquals(listOf("a", "b", "c"), moved.questionOrderIds)
  }

  @Test
  fun `unanswered order is preserved across reorders and ignores settled questions`() {
    val p = project(
      answeredQuestion("x"),
      question("a"), question("b"), question("c"), question("d")
    )
    // answered question x is not part of the unanswered deck
    assertEquals(listOf("a", "b", "c"), firstThree(p))

    // a is moved to the end of the full list, so b/c/d now lead the deck
    val after = p.moveToEnd("a")
    assertEquals(listOf("b", "c", "d"), firstThree(after))
  }

  @Test
  fun `moveToEnd preserves the full question set and their payloads`() {
    val p = project(
      question("a"), answeredQuestion("b"), question("c")
    )
    val after = p.moveToEnd("a")
    assertEquals(setOf("a", "b", "c"), after.questions.map { it.id }.toSet())
    assertTrue(after.questions.first { it.id == "b" }.isAnswered)
  }

  @Test
  fun `unansweredQuestions excludes answered and ignored questions`() {
    val p = project(answeredQuestion("a"), ignoredQuestion("b"), question("c"), draftQuestion("d"))

    assertEquals(listOf("c", "d"), p.unansweredQuestions.map { it.id })
  }

  @Test
  fun `unansweredCount matches unansweredQuestions on a mixed project`() {
    val p = project(answeredQuestion("a"), ignoredQuestion("b"), question("c"), draftQuestion("d"))

    assertEquals(2, p.unansweredCount)
    assertEquals(p.unansweredQuestions.size, p.unansweredCount)
  }

  @Test
  fun `unansweredCount is zero when every question is settled`() {
    val p = project(answeredQuestion("a"), ignoredQuestion("b"))

    assertEquals(0, p.unansweredCount)
  }

  // ---------- rounds ----------

  @Test
  fun `currentRound is the newest in-progress round`() {
    val p = Project(
      id = "p",
      synopsis = "s",
      title = "t",
      status = "Draft",
      questions = emptyList(),
      rounds = listOf(
        round(id = "r1", projectId = "p", roundNumber = 1),
        round(id = "r2", projectId = "p", roundNumber = 2),
        round(id = "r3", projectId = "p", roundNumber = 3),
      ),
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    assertEquals("r3", p.currentRound?.id)
  }

  @Test
  fun `currentRound skips completed rounds`() {
    val p = Project(
      id = "p",
      synopsis = "s",
      title = "t",
      status = "Draft",
      questions = emptyList(),
      rounds = listOf(
        round(
          id = "r1",
          projectId = "p",
          roundNumber = 1,
          completedAt = Instant.fromEpochMilliseconds(50)
        ),
        round(id = "r2", projectId = "p", roundNumber = 2),
      ),
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    assertEquals("r2", p.currentRound?.id)
  }

  @Test
  fun `currentRound is null when there are no rounds`() {
    val p = project(question("a"))

    assertNull(p.currentRound)
  }

  // ---------- phase per question ----------

  @Test
  fun `phaseForQuestion resolves the question's phase through its round`() {
    val p = Project(
      id = "p",
      synopsis = "s",
      title = "t",
      status = "Draft",
      questions = listOf(question("q1", roundId = "r1")),
      rounds = listOf(
        round(id = "r1", projectId = "p", phase = BuiltInPhase.Research, roundNumber = 1),
      ),
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    assertEquals(BuiltInPhase.Research, p.phaseForQuestion(p.questions.first()))
  }

  @Test
  fun `phaseForQuestion falls back to the current phase for an unknown round`() {
    val p = Project(
      id = "p",
      synopsis = "s",
      title = "t",
      status = "Draft",
      questions = listOf(question("q1", roundId = "r-unknown")),
      rounds = listOf(
        round(id = "r1", projectId = "p", phase = BuiltInPhase.Design, roundNumber = 1),
      ),
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    assertEquals(BuiltInPhase.Design, p.phaseForQuestion(p.questions.first()))
  }

  @Test
  fun `phaseForQuestion falls back to the first phase when there are no rounds`() {
    val p = project(question("q1", roundId = "r-unknown"))

    assertEquals(BuiltInPhase.ScopeGoals, p.phaseForQuestion(p.questions.first()))
  }

  @Test
  fun `phaseLookup resolves through rounds and falls back to the current phase`() {
    val p = Project(
      id = "p",
      synopsis = "s",
      title = "t",
      status = "Draft",
      questions = listOf(
        question("q1", roundId = "r1"),
        question("q2", roundId = "r-unknown"),
      ),
      rounds = listOf(
        round(id = "r1", projectId = "p", phase = BuiltInPhase.Research, roundNumber = 1),
        round(id = "r2", projectId = "p", phase = BuiltInPhase.Design, roundNumber = 2),
      ),
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )
    val lookup = p.phaseLookup()

    assertEquals(BuiltInPhase.Research, lookup(p.questions[0]))
    assertEquals(BuiltInPhase.Design, lookup(p.questions[1]))
  }

  @Test
  fun `phaseLookup falls back to the first phase when there are no rounds`() {
    val p = project(question("q1", roundId = "r-unknown"))
    val lookup = p.phaseLookup()

    assertEquals(BuiltInPhase.ScopeGoals, lookup(p.questions.first()))
  }

  // ---------- roundless projects ----------
  // Questions without matching rounds are not part of the current round model, but
  // phase resolution falls back to the first/current phase so they remain attributable
  // (relevant if global/user-defined questions are introduced).

  @Test
  fun `roundless project defaults to first phase with no current round`() {
    val p = project(question("q1", roundId = "r-unknown"))

    assertNull(p.currentRound)
    assertEquals(BuiltInPhase.ScopeGoals, p.currentPhase)
  }

  @Test
  fun `roundless project attributes questions to the first phase`() {
    val p = project(question("q1", roundId = "r-unknown"), question("q2", roundId = "r-missing"))

    assertEquals(BuiltInPhase.ScopeGoals, p.phaseForQuestion(p.questions[0]))
    assertEquals(BuiltInPhase.ScopeGoals, p.phaseForQuestion(p.questions[1]))
    assertEquals(
      listOf(BuiltInPhase.ScopeGoals, BuiltInPhase.ScopeGoals),
      p.questions.map(p.phaseLookup())
    )
  }

  @Test
  fun `roundless project has no phase content derived from rounds`() {
    val p = project(question("q1", roundId = "r-unknown"))

    assertTrue(p.allPhaseContent().isEmpty())
    assertTrue(p.currentPhaseQuestions.isEmpty())
    assertEquals(0, p.currentPhaseQuestionCount)
  }

  // ---------- phase completion ----------

  private fun projectWithRounds(
    phase: BuiltInPhase = BuiltInPhase.ScopeGoals,
    roundPhases: List<BuiltInPhase> = emptyList(),
    roundCount: Int = 1,
    questions: List<Question> = emptyList(),
  ): Project = Project(
    id = "p",
    synopsis = "s",
    title = "t",
    status = "Draft",
    questions = questions,
    rounds = List(roundCount) { i ->
      round(
        id = "r${i + 1}",
        projectId = "p",
        roundNumber = i + 1,
        phase = roundPhases.getOrElse(i) { phase },
      )
    },
    createdAt = Instant.fromEpochMilliseconds(0),
    updatedAt = Instant.fromEpochMilliseconds(0),
  )

  @Test
  fun `current phase completion counts resolved questions across all phase rounds`() {
    val p = projectWithRounds(
      roundCount = 2,
      questions = listOf(
        question("q1", roundId = "r1"),
        answeredQuestion("q2").copy(roundId = "r1"),
        ignoredQuestion("q3").copy(roundId = "r2"),
        draftQuestion("q4").copy(roundId = "r2"),
      ),
    )

    assertEquals(BuiltInPhase.ScopeGoals, p.currentPhase)
    assertEquals(4, p.currentPhaseQuestionCount)
    // answered + ignored are resolved; drafts and blanks are not
    assertEquals(2, p.currentPhaseResolvedCount)
  }

  @Test
  fun `phase completion counts only rounds of the current phase`() {
    val p = projectWithRounds(
      roundCount = 2,
      roundPhases = listOf(BuiltInPhase.ScopeGoals, BuiltInPhase.Research),
      questions = listOf(
        question("q1", roundId = "r1"),
        answeredQuestion("q2").copy(roundId = "r2"),
        ignoredQuestion("q3").copy(roundId = "r2"),
      ),
    )

    assertEquals(BuiltInPhase.Research, p.currentPhase)
    assertEquals(2, p.currentPhaseQuestionCount)
    assertEquals(2, p.currentPhaseResolvedCount)
  }

  @Test
  fun `currentPhaseCompletionPercent rounds resolved to the nearest percent`() {
    fun projectWith(resolved: Int, total: Int): Project = projectWithRounds(
      questions = List(total) { i ->
        if (i < resolved) answeredQuestion("q$i").copy(roundId = "r1")
        else question("q$i", roundId = "r1")
      },
    )

    assertEquals(33, projectWith(resolved = 1, total = 3).currentPhaseCompletionPercent)
    assertEquals(67, projectWith(resolved = 2, total = 3).currentPhaseCompletionPercent)
    assertEquals(17, projectWith(resolved = 1, total = 6).currentPhaseCompletionPercent)
    assertEquals(100, projectWith(resolved = 4, total = 4).currentPhaseCompletionPercent)
  }

  @Test
  fun `currentPhaseCompletionPercent is zero when the phase has no questions`() {
    assertEquals(0, projectWithRounds().currentPhaseCompletionPercent)
  }

  // ---------- revisiting a phase ----------

  private fun projectWithVisitHistory(): Project = Project(
    id = "p",
    synopsis = "s",
    title = "t",
    status = "Draft",
    questions = emptyList(),
    rounds = listOf(
      round(
        id = "r1",
        projectId = "p",
        phase = BuiltInPhase.ScopeGoals,
        roundNumber = 1,
        completedAt = Instant.fromEpochMilliseconds(10),
      ),
      round(
        id = "r2",
        projectId = "p",
        phase = BuiltInPhase.Research,
        roundNumber = 2,
        completedAt = Instant.fromEpochMilliseconds(20),
      ),
      round(
        id = "r3",
        projectId = "p",
        phase = BuiltInPhase.ScopeGoals,
        roundNumber = 3,
      ),
    ),
    createdAt = Instant.fromEpochMilliseconds(0),
    updatedAt = Instant.fromEpochMilliseconds(0),
  )

  @Test
  fun `currentPhase points at the revisited phase of the newest in-progress round`() {
    val p = projectWithVisitHistory()

    assertEquals("r3", p.currentRound?.id)
    assertEquals(BuiltInPhase.ScopeGoals, p.currentPhase)
  }

  @Test
  fun `current phase questions span non-adjacent rounds of the revisited phase`() {
    val p = projectWithVisitHistory().copy(
      questions = listOf(
        answeredQuestion("oldAnswered").copy(roundId = "r1"),
        ignoredQuestion("oldIgnored").copy(roundId = "r1"),
        answeredQuestion("researchAnswered").copy(roundId = "r2"),
        question("newOpen", roundId = "r3"),
        answeredQuestion("newAnswered").copy(roundId = "r3"),
        ignoredQuestion("newIgnored").copy(roundId = "r3"),
        draftQuestion("newDraft").copy(roundId = "r3"),
      ),
    )

    assertEquals(BuiltInPhase.ScopeGoals, p.currentPhase)
    assertEquals(6, p.currentPhaseQuestionCount)
    assertEquals(4, p.currentPhaseResolvedCount)
    assertEquals(67, p.currentPhaseCompletionPercent)
    assertEquals(
      BuiltInPhase.ScopeGoals,
      p.phaseForQuestion(p.questions.first { it.id == "newOpen" }),
    )
    assertEquals(
      BuiltInPhase.Research,
      p.phaseForQuestion(p.questions.first { it.id == "researchAnswered" }),
    )
  }

  // ---------- next phase suggestions ----------

  @Test
  fun `nextPhaseSuggestions returns the next built-in phases after the current one`() {
    val p = projectWithRounds(phase = BuiltInPhase.ScopeGoals)

    assertEquals(
      listOf(BuiltInPhase.Research, BuiltInPhase.Design, BuiltInPhase.ExecutionPlan),
      p.nextPhaseSuggestions,
    )
  }

  @Test
  fun `nextPhaseSuggestions caps at the suggestion limit`() {
    val p = projectWithRounds(phase = BuiltInPhase.ScopeGoals)

    assertEquals(Project.NextPhaseSuggestionLimit, p.nextPhaseSuggestions.size)
  }

  @Test
  fun `nextPhaseSuggestions fills after the successor with unvisited phases regardless of order`() {
    val p = projectWithRounds(
      phase = BuiltInPhase.Design,
      roundCount = 3,
      roundPhases = listOf(
        BuiltInPhase.ScopeGoals,
        BuiltInPhase.DefinitionOfDone,
        BuiltInPhase.Design,
      ),
    )

    // immediate successor is ExecutionPlan; the skipped Research (order < Design) fills next
    assertEquals(
      listOf(BuiltInPhase.ExecutionPlan, BuiltInPhase.Research, BuiltInPhase.ValidationPlan),
      p.nextPhaseSuggestions,
    )
  }

  @Test
  fun `nextPhaseSuggestions leads with the immediate successor even when it was visited`() {
    val p = projectWithRounds(
      phase = BuiltInPhase.ScopeGoals,
      roundCount = 3,
      roundPhases = listOf(
        BuiltInPhase.ScopeGoals,
        BuiltInPhase.Research,
        BuiltInPhase.ScopeGoals,
      ),
    )

    assertEquals(
      listOf(BuiltInPhase.Research, BuiltInPhase.Design, BuiltInPhase.ExecutionPlan),
      p.nextPhaseSuggestions,
    )
  }

  @Test
  fun `nextPhaseSuggestions in the final phase shares only the unvisited phases`() {
    val p = projectWithRounds(
      phase = BuiltInPhase.DefinitionOfDone,
      roundCount = 4,
      roundPhases = listOf(
        BuiltInPhase.ScopeGoals,
        BuiltInPhase.Research,
        BuiltInPhase.Design,
        BuiltInPhase.DefinitionOfDone,
      ),
    )

    assertEquals(
      listOf(BuiltInPhase.ExecutionPlan, BuiltInPhase.ValidationPlan),
      p.nextPhaseSuggestions,
    )
  }

  @Test
  fun `nextPhaseSuggestions never includes the current phase`() {
    val p = projectWithRounds(phase = BuiltInPhase.ExecutionPlan)

    assertFalse(p.nextPhaseSuggestions.contains(BuiltInPhase.ExecutionPlan))
    assertEquals(BuiltInPhase.ValidationPlan, p.nextPhaseSuggestions.first())
  }

  @Test
  fun `nextPhaseSuggestions always leads with the immediate successor`() {
    val p = projectWithRounds(phase = BuiltInPhase.ScopeGoals)

    assertEquals(BuiltInPhase.Research, p.nextPhaseSuggestions.first())
  }

  @Test
  fun `estimatedContentTokens counts title synopsis questions answers drafts and notes`() {
    val p = Project(
      id = "p",
      synopsis = "syn",
      title = "ttl",
      status = "Draft",
      questions = listOf(
        answeredQuestion("q1"), // text "q1", answer "a"
        draftQuestion("q2"),    // text "q2", draft "draft"
        question("q3"),         // text "q3", unanswered
      ),
      notes = "note",
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    val chars = "ttl".length + 1 + "syn".length +
      1 + "q1".length + 1 + "a".length +
      1 + "q2".length + 1 + "draft".length +
      1 + "q3".length +
      1 + "note".length

    assertEquals((chars + 3) / 4, p.estimatedContentTokens)
  }

  @Test
  fun `estimatedContentTokens ignores blank notes`() {
    val p = Project(
      id = "p",
      synopsis = "syn",
      title = "ttl",
      status = "Draft",
      questions = listOf(question("q1")),
      notes = "   ",
      createdAt = Instant.fromEpochMilliseconds(0),
      updatedAt = Instant.fromEpochMilliseconds(0),
    )

    val chars = "ttl".length + 1 + "syn".length + 1 + "q1".length

    assertEquals((chars + 3) / 4, p.estimatedContentTokens)
  }

  @Test
  fun `revisionHistory returns answer snapshots newest-first and marks current`() {
    val a1 = Answer(
      id = "a1",
      questionId = "q1",
      text = "first",
      createdAt = Instant.fromEpochMilliseconds(1000)
    )
    val a2 = Answer(
      id = "a2",
      questionId = "q1",
      text = "second",
      createdAt = Instant.fromEpochMilliseconds(2000)
    )
    val a3 = Answer(
      id = "a3",
      questionId = "q1",
      text = "draft",
      createdAt = Instant.fromEpochMilliseconds(3000)
    )
    val q = Question(
      id = "q1",
      text = "Q",
      timestamp = Instant.fromEpochMilliseconds(0),
      roundId = "r1",
      answerState = AnswerState.Draft,
      answers = listOf(a3, a2, a1),
    )

    val history = q.revisionHistory()

    assertEquals(listOf("a3", "a2", "a1"), history.map { it.id })
    assertEquals(listOf(true, false, false), history.map { it.id == q.currentDraft?.id })
  }
}