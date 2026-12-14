package alphainterplanetary.thinker.tools

import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.phases.BuiltInPhase
import alphainterplanetary.thinker.repository.ProjectWrites
import alphainterplanetary.thinker.testutil.FakeStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SampleProjectGeneratorTest {

  private fun FakeStorage.projectFor(canonicalId: String): Project =
    projects.values.single { it.deletedAt == null && it.id.startsWith("$canonicalId-") }

  @Test
  fun `generate creates all eight sample projects with the expected ids`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    val canonicalIds = listOf(
      "sample-scope",
      "sample-research",
      "sample-design",
      "sample-execution",
      "sample-validation",
      "sample-dod",
      "sample-done",
      "sample-stress",
    )
    assertEquals(8, storage.projects.size)
    canonicalIds.forEach { canonicalId ->
      assertEquals(1, storage.projects.keys.count { it.startsWith("$canonicalId-") }, canonicalId)
    }
  }

  @Test
  fun `scope project has a short synopsis with a couple answered and five unanswered questions`() =
    runTest {
      val storage = FakeStorage()
      val generator = SampleProjectGenerator(storage, ProjectWrites())

      generator.generate()

      val scope = storage.projectFor("sample-scope")
      assertTrue(scope.synopsis.length < 200)
      assertEquals(BuiltInPhase.ScopeGoals, scope.currentPhase)
      assertEquals(7, scope.questions.size)
      assertEquals(2, scope.questions.count { it.isAnswered })
      assertEquals(5, scope.questions.count { it.isUnanswered })
    }

  @Test
  fun `phase sample projects each land on a distinct phase in library order`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    val byId = listOf(
      "sample-scope" to BuiltInPhase.ScopeGoals,
      "sample-research" to BuiltInPhase.Research,
      "sample-design" to BuiltInPhase.Design,
      "sample-execution" to BuiltInPhase.ExecutionPlan,
      "sample-validation" to BuiltInPhase.ValidationPlan,
      "sample-dod" to BuiltInPhase.DefinitionOfDone,
    ).associate { (id, _) -> id to storage.projectFor(id) }

    BuiltInPhase.entries.forEach { phase ->
      val project = byId.entries.first { it.value.currentPhase == phase }
      assertEquals(phase, project.value.currentPhase)
    }

    byId.forEach { (id, project) ->
      val completedRounds = project.rounds.count { it.isCompleted }
      assertTrue(
        completedRounds == project.rounds.size - 1,
        "$id should have exactly one open round (the current phase)",
      )
    }
  }

  @Test
  fun `execution and validation projects are ready to advance`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    listOf("sample-execution", "sample-validation").forEach { id ->
      val project = storage.projectFor(id)
      assertTrue(
        project.currentPhaseQuestions.none { it.isUnanswered },
        "$id should have no unanswered questions in the current phase",
      )
    }
  }

  @Test
  fun `done project has wrapped up every phase and resolved all of its questions`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    val done = storage.projectFor("sample-done")
    assertEquals(BuiltInPhase.DefinitionOfDone, done.currentPhase)
    assertEquals(6, done.rounds.size)
    assertEquals(5, done.rounds.count { it.isCompleted })
    assertTrue(done.questions.isNotEmpty())
    assertTrue(
      done.questions.all { it.isAnswered || it.isIgnored },
      "done project should have no open questions"
    )
    assertTrue(done.questions.any { it.isAnswered })
    assertTrue(done.questions.any { it.isIgnored })
  }

  @Test
  fun `stress project uses very long text in every field`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    val stress = storage.projectFor("sample-stress")
    assertTrue(stress.title.length > 100, "stress title should be very long")
    assertTrue(stress.synopsis.length > 1000, "stress synopsis should be very long")
    assertTrue(
      stress.questions.all { it.text.length > 100 },
      "stress question texts should be long"
    )
    assertTrue(
      stress.questions.any { q -> q.isAnswered && q.currentAnswer!!.text.length > 500 },
      "stress project should contain very long complete answers",
    )
  }

  @Test
  fun `generating twice does not grow the project count`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()
    generator.generate()

    assertEquals(8, storage.projects.size)
  }

  @Test
  fun `generate announces once per completed run on the write bus`() = runTest {
    val storage = FakeStorage()
    val projectWrites = ProjectWrites()
    val generator = SampleProjectGenerator(storage, projectWrites)

    // Unconfined so the collector subscribes before the first emit — the bus has
    // no replay, so an emit with no subscriber is deliberately dropped.
    val announcements = mutableListOf<Unit>()
    val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
      projectWrites.writes.collect { announcements += it }
    }

    generator.generate()
    testScheduler.advanceUntilIdle()
    assertEquals(1, announcements.size)

    // What a project list reloads on has to fire again for a second run — a
    // signal that only ever fires once would show the samples and never update.
    generator.generate()
    testScheduler.advanceUntilIdle()
    assertEquals(2, announcements.size)

    collector.cancel()
  }

  @Test
  fun `every answer id is unique across all projects`() = runTest {
    val storage = FakeStorage()
    val generator = SampleProjectGenerator(storage, ProjectWrites())

    generator.generate()

    val answerIds = storage.projects.values
      .flatMap { it.questions }
      .flatMap { it.answers }
      .map { it.id }
    assertEquals(answerIds.size, answerIds.toSet().size)
  }

  @Test
  fun `generate leaves soft-deleted samples in trash and creates fresh copies with new ids`() =
    runTest {
      val storage = FakeStorage()
      val generator = SampleProjectGenerator(storage, ProjectWrites())

      generator.generate()
      val original = storage.projectFor("sample-scope")
      storage.softDeleteProject(original.id, original.updatedAt.toEpochMilliseconds())

      generator.generate()

      val trashed = storage.projects.getValue(original.id)
      assertEquals(original.id, trashed.id)
      assertTrue(trashed.deletedAt != null, "trashed sample should remain deleted")

      val replacements =
        storage.projects.values.filter { it.title == "Cold brew" && it.deletedAt == null }
      assertEquals(1, replacements.size)
      val replacement = replacements.single()
      assertNotEquals(original.id, replacement.id)
      assertTrue(replacement.id.startsWith("sample-scope-"))
      assertEquals(original.title, replacement.title)
      assertEquals(original.questions.size, replacement.questions.size)
      assertEquals(original.rounds.size, replacement.rounds.size)
      assertTrue(replacement.questions.none {
        it.id in original.questions.map { q -> q.id }.toSet()
      })
      assertTrue(replacement.rounds.none { it.id in original.rounds.map { r -> r.id }.toSet() })

      // Other samples were active and should still be regenerated in place.
      assertEquals(8, storage.projects.values.count { it.deletedAt == null })
    }

  @Test
  fun `generate replaces active replacement instead of duplicating when canonical sample is trashed`() =
    runTest {
      val storage = FakeStorage()
      val generator = SampleProjectGenerator(storage, ProjectWrites())

      generator.generate()
      val original = storage.projectFor("sample-scope")
      storage.softDeleteProject(original.id, original.updatedAt.toEpochMilliseconds())

      generator.generate()
      generator.generate()

      val trashed = storage.projects.values.filter { it.id == original.id }
      assertEquals(1, trashed.size)
      assertTrue(trashed.single().deletedAt != null)

      val activeReplacements =
        storage.projects.values.filter { it.title == "Cold brew" && it.deletedAt == null }
      assertEquals(1, activeReplacements.size)
      assertTrue(activeReplacements.single().id.startsWith("sample-scope-"))
    }
}
