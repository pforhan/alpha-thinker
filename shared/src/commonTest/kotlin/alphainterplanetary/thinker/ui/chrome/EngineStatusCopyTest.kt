package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.engine.config.EngineAvailability.Available
import alphainterplanetary.thinker.engine.config.EngineAvailability.Unavailable
import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.RemoteProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EngineStatusCopyTest {

  @Test
  fun readinessReadoutDescribesEachState() {
    assertEquals("runs on this device", EngineReadiness.Local.readout())
    assertEquals("ready", EngineReadiness.Ready.readout())
    assertEquals("needs setup", EngineReadiness.NeedsSetup.readout())
  }

  @Test
  fun summaryNamesTheSelectedEngine() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = EngineInstance(
        id = "conn-1",
        kind = EngineKind.Remote,
        label = "Work Claude",
        provider = RemoteProvider.Anthropic,
        baseUrl = "https://api.anthropic.com",
        apiKey = "sk-ant",
        model = "claude-sonnet-4-5",
      ),
      availability = Available,
    )

    val summary = status.summary()
    assertTrue(summary.startsWith("Engine status: Work Claude."))
    assertTrue(summary.contains("ready"))
    assertTrue(summary.contains("https://api.anthropic.com"))
    assertTrue(summary.contains("claude-sonnet-4-5"))
  }

  @Test
  fun summaryOfABuiltinNamesItsCatalogEntry() {
    val status = engineStatus(
      ref = EngineRef.Builtin(EngineKind.Remote),
      availability = Available,
    )

    val summary = status.summary()
    assertTrue(summary.startsWith("Engine status: Alpha Interplanetary."))
    assertTrue(summary.contains("https://alpha.tail2dd774.ts.net/"))
    assertTrue(summary.contains("llama3.2:latest"))
  }

  @Test
  fun summaryReportsNeedsSetup() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = EngineInstance(
        id = "conn-1",
        kind = EngineKind.Remote,
        label = "Work Claude",
        provider = RemoteProvider.Anthropic,
        baseUrl = "https://api.anthropic.com",
        apiKey = "sk-ant",
        model = "",
      ),
      availability = Available,
    )

    assertTrue(status.summary().contains("needs setup"))
  }

  @Test
  fun offlineSummaryReportsLocal() {
    val status = engineStatus(
      ref = EngineRef.Builtin(EngineKind.Offline),
      availability = Available,
    )

    assertTrue(status.summary().contains("runs on this device"))
  }

  @Test
  fun unavailableEngineSummaryReportsNeedsSetup() {
    val status = engineStatus(
      ref = EngineRef.Instance("gone"),
      instance = null,
      availability = Unavailable("runtime not implemented"),
    )

    assertTrue(status.summary().contains("needs setup"))
  }
}
