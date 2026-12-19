package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.RemoteProvider
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.testutil.FakeStorage
import app.cash.turbine.test
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class AppChromeStateTest {

  private fun TestScope.engineRepository(storage: FakeStorage = FakeStorage()): EngineRepository =
    EngineRepository(storage, CoroutineScope(coroutineContext)).also {
      testScheduler.advanceUntilIdle()
    }

  private fun remoteInstance(
    id: String = "conn-1",
    model: String = "llama3.2:latest",
  ) = EngineInstance(
    id = id,
    kind = EngineKind.Remote,
    provider = RemoteProvider.Ollama,
    label = "Ollama",
    baseUrl = "http://localhost:11434",
    model = model,
    contextTokens = 8_192,
  )

  @Test
  fun `the initial status describes the selected builtin`() = runTest {
    val repository = engineRepository()

    engineStatusFlow(repository).test {
      val status = awaitItem()
      assertEquals(EngineKind.Offline, status.kind)
      assertFalse(status.kind.usesNetwork)
      assertFalse(status.kind.usesLlm)
      assertFalse(status.needsAttention)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `selecting an instance emits a status from its fields`() = runTest {
    val storage = FakeStorage()
    storage.upsertEngineInstance(remoteInstance())
    val repository = engineRepository(storage)

    engineStatusFlow(repository).test {
      assertEquals(EngineKind.Offline, awaitItem().kind)

      repository.select(EngineRef.Instance("conn-1"))

      val status = awaitItem()
      assertEquals(EngineKind.Remote, status.kind)
      assertTrue(status.kind.usesNetwork)
      assertTrue(status.kind.usesLlm)
      assertEquals("http://localhost:11434", status.endpoint)
      assertEquals("llama3.2:latest", status.model)
      assertFalse(status.needsAttention)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `editing the selected instance emits a refreshed status`() = runTest {
    val storage = FakeStorage()
    storage.upsertEngineInstance(remoteInstance())
    val repository = engineRepository(storage)
    repository.select(EngineRef.Instance("conn-1"))

    engineStatusFlow(repository).test {
      val before = awaitItem()
      assertFalse(before.needsAttention)

      repository.addOrUpdate(remoteInstance(model = ""))

      val after = awaitItem()
      assertTrue(after.needsAttention)
      assertEquals(EngineReadiness.NeedsSetup, after.readiness)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `renaming the selected instance re-derives the status label`() = runTest {
    val storage = FakeStorage()
    storage.upsertEngineInstance(remoteInstance())
    val repository = engineRepository(storage)
    repository.select(EngineRef.Instance("conn-1"))

    engineStatusFlow(repository).test {
      assertEquals("Ollama", awaitItem().label)

      repository.addOrUpdate(remoteInstance().copy(label = "Work Ollama"))

      assertEquals("Work Ollama", awaitItem().label)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `deleting a non-selected instance leaves the selected status alone`() = runTest {
    val storage = FakeStorage()
    storage.upsertEngineInstance(remoteInstance())
    storage.upsertEngineInstance(remoteInstance(id = "conn-2"))
    val repository = engineRepository(storage)
    repository.select(EngineRef.Instance("conn-1"))

    engineStatusFlow(repository).test {
      assertEquals(EngineKind.Remote, awaitItem().kind)

      repository.delete("conn-2")

      val status = awaitItem()
      assertEquals(EngineKind.Remote, status.kind)
      assertEquals("llama3.2:latest", status.model)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `the free builtin derives its supported slots as active`() = runTest {
    val repository = engineRepository()

    engineStatusFlow(repository).test {
      assertEquals(EngineKind.Offline, awaitItem().kind)

      repository.select(EngineRef.Builtin(EngineKind.Remote))

      val status = awaitItem()
      assertEquals(EngineKind.Remote, status.kind)
      assertTrue(status.kind.usesNetwork)
      assertTrue(status.kind.usesLlm)
      assertEquals("llama3.2:latest", status.model)
      assertEquals("https://alpha.tail2dd774.ts.net/llm", status.endpoint)
      assertFalse(status.needsAttention)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `a selected instance missing from the list derives as unknown`() = runTest {
    val storage = FakeStorage()
    storage.upsertEngineInstance(remoteInstance())
    val repository = engineRepository(storage)

    engineStatusFlow(repository).test {
      assertEquals(EngineKind.Offline, awaitItem().kind)

      repository.select(EngineRef.Instance("ghost"))

      val status = awaitItem()
      assertEquals(EngineKind.Remote, status.kind)
      assertTrue(status.needsAttention)
      cancelAndIgnoreRemainingEvents()
    }
  }
}
