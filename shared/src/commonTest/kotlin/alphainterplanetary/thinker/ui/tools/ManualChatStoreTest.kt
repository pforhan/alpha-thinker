package alphainterplanetary.thinker.ui.tools

import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.repository.ProjectRepository
import alphainterplanetary.thinker.repository.ProjectWrites
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.testutil.FakeExportFileStore
import alphainterplanetary.thinker.testutil.FakePlanningEngine
import alphainterplanetary.thinker.testutil.FakeStorage
import alphainterplanetary.thinker.testutil.RecordingActivityLogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class ManualChatStoreTest {

  private fun TestScope.deps(): Pair<FakeStorage, ProjectRepository> {
    val storage = FakeStorage()
    val scope = CoroutineScope(coroutineContext)
    val runner = TaskRunner(scope)
    val repository = ProjectRepository(
      storage = storage,
      engineSelector = { FakePlanningEngine() },
      taskRunner = runner,
      activityLogger = RecordingActivityLogger(),
      exportFileStore = FakeExportFileStore(),
      engineRepository = EngineRepository(storage, scope),
    )
    return storage to repository
  }

  private fun TestScope.store(repository: ProjectRepository): ManualChatStore =
    ManualChatStore(
      engineSelector = { FakePlanningEngine() },
      projectRepository = repository,
      scope = CoroutineScope(coroutineContext),
    )

  @Test
  fun `draft is set and consumed per scope`() = runTest {
    val (_, repository) = deps()
    val store = store(repository)
    val scope = ChatScope.Project("p1")

    store.setDraft(scope, "Explain this question")
    assertEquals("Explain this question", store.stateOf(scope).value.draft)

    store.consumeDraft(scope)
    assertEquals("", store.stateOf(scope).value.draft)
  }

  @Test
  fun `explain return is one-shot and project scoped`() = runTest {
    val (_, repository) = deps()
    val store = store(repository)

    store.setExplainReturn("p1", "q1")
    assertNull(store.consumeExplainReturn("p2"))
    assertEquals("q1", store.consumeExplainReturn("p1"))
    assertNull(store.consumeExplainReturn("p1"))
  }

  @Test
  fun `general and project sessions are isolated`() = runTest {
    val (_, repository) = deps()
    val store = store(repository)

    store.setDraft(ChatScope.General, "general")
    store.setDraft(ChatScope.Project("p1"), "project")

    assertEquals("general", store.stateOf(ChatScope.General).value.draft)
    assertEquals("project", store.stateOf(ChatScope.Project("p1")).value.draft)
    assertEquals("", store.stateOf(ChatScope.Project("p2")).value.draft)
  }

  @Test
  fun `clear resets project chat and reprepares context`() = runTest {
    val (storage, repository) = deps()
    val now = Clock.System.now()
    storage.projects["p1"] = Project(
      id = "p1",
      title = "My Project",
      synopsis = "A project synopsis with enough detail.",
      status = "active",
      rounds = emptyList(),
      questions = emptyList(),
      createdAt = now,
      updatedAt = now,
    )
    val engine = FakePlanningEngine().apply { chatResponse = "hello back" }
    val store = ManualChatStore(
      engineSelector = { engine },
      projectRepository = repository,
      scope = CoroutineScope(coroutineContext),
    )
    val chatScope = ChatScope.Project("p1")

    store.send(chatScope, "hello")
    testScheduler.advanceUntilIdle()

    val afterSend = store.stateOf(chatScope).value
    assertEquals(2, afterSend.messages.size)
    assertEquals(ChatRole.User, afterSend.messages[0].role)
    assertEquals(ChatRole.Assistant, afterSend.messages[1].role)
    assertTrue((afterSend.contextBlock ?: "").contains("My Project"))
    assertTrue(store.contextTokens(chatScope) > 0)
    assertTrue(store.estimatedContextTokens(chatScope) >= store.contextTokens(chatScope))

    store.clear(chatScope)
    testScheduler.advanceUntilIdle()

    val afterClear = store.stateOf(chatScope).value
    assertTrue(afterClear.messages.isEmpty())
    assertTrue((afterClear.contextBlock ?: "").contains("My Project"))
  }
}
