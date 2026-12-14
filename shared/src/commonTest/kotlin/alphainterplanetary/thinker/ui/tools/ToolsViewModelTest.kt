package alphainterplanetary.thinker.ui.tools

import alphainterplanetary.thinker.engine.runtime.dev.EngineDelayConfig
import alphainterplanetary.thinker.engine.runtime.dev.EngineInteraction
import alphainterplanetary.thinker.repository.EngineRepository
import alphainterplanetary.thinker.repository.ProjectRepository
import alphainterplanetary.thinker.repository.ProjectWrites
import alphainterplanetary.thinker.repository.SettingsRepository
import alphainterplanetary.thinker.tasks.TaskRunner
import alphainterplanetary.thinker.testutil.FakeExportFileStore
import alphainterplanetary.thinker.testutil.FakePlanningEngine
import alphainterplanetary.thinker.testutil.FakeStorage
import alphainterplanetary.thinker.testutil.RecordingActivityLogger
import alphainterplanetary.thinker.tools.ProjectSimulator
import alphainterplanetary.thinker.tools.SampleProjectGenerator
import alphainterplanetary.thinker.tools.SimulationState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

class ToolsViewModelTest {
  val storage = FakeStorage()
  val sampleProjectGenerator = SampleProjectGenerator(storage, ProjectWrites())

  private fun TestScope.viewModel(): ToolsViewModel {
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
    return ToolsViewModel(
      settingsRepository = SettingsRepository(storage, scope),
      sampleProjectGenerator = sampleProjectGenerator,
      projectSimulator = ProjectSimulator(repository, storage, scope),
      scope = scope,
    )
  }

  @Test
  fun `simulation state is the simulator's own so the sheet cannot drift from the run`() = runTest {
    val vm = viewModel()

    assertEquals(SimulationState.Idle, vm.simulation.value)
    // Nothing is running, so a cancel is a no-op rather than an error.
    vm.cancelSimulation()
    assertEquals(SimulationState.Idle, vm.simulation.value)
  }

  @Test
  fun `generateSampleProjects reports success and persists the sample projects`() = runTest {
    val vm = viewModel()

    vm.generateSampleProjects()
    testScheduler.advanceUntilIdle()

    assertEquals(
      ToolsUiState.Success("Populated 8 sample projects."),
      vm.uiState.value
    )
    assertTrue(storage.projects.keys.any { it.startsWith("sample-scope-") })
    assertTrue(storage.projects.keys.any { it.startsWith("sample-done-") })
    assertTrue(storage.projects.keys.any { it.startsWith("sample-stress-") })
  }

  @Test
  fun `state is Generating while generation is running`() = runTest {
    val vm = viewModel()

    vm.generateSampleProjects()

    assertEquals(ToolsUiState.Generating, vm.uiState.value)
    testScheduler.advanceUntilIdle()
  }

  @Test
  fun `engineDelay starts disabled with default delays`() = runTest {
    val vm = viewModel()

    assertEquals(EngineDelayConfig.Default, vm.engineDelay.value)
  }

  @Test
  fun `engineDelay setters update the exposed config`() = runTest {
    val vm = viewModel()

    vm.setEngineDelayEnabled(true)
    vm.setEngineDelay(EngineInteraction.QuestionGeneration, 30)
    testScheduler.advanceUntilIdle()

    val config = vm.engineDelay.value
    assertEquals(true, config.enabled)
    assertEquals(30, config.secondsByInteraction[EngineInteraction.QuestionGeneration])
  }
}
