package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.engine.config.EngineAvailability.Available
import alphainterplanetary.thinker.engine.config.EngineAvailability.Unavailable
import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.RemoteProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EngineStatusTest {

  private fun remoteInstance(
    provider: RemoteProvider = RemoteProvider.Ollama,
    baseUrl: String = "http://localhost:11434",
    apiKey: String = "",
    model: String = "llama3",
  ) = EngineInstance(
    id = "conn-1",
    kind = EngineKind.Remote,
    provider = provider,
    label = "Test connection",
    baseUrl = baseUrl,
    apiKey = apiKey,
    model = model,
  )

  @Test
  fun builtinOfflineIsLocalWithNoAttention() {
    val status = engineStatus(EngineRef.Builtin(EngineKind.Offline), availability = Available)

    assertFalse(status.kind.usesNetwork)
    assertFalse(status.kind.usesLlm)
    assertFalse(status.needsAttention)
    assertEquals(EngineReadiness.Local, status.readiness)
  }

  @Test
  fun offlineStaysLocalEvenWhenAnInstanceIsSupplied() {
    val status = engineStatus(
      ref = EngineRef.Builtin(EngineKind.Offline),
      instance = remoteInstance(),
      availability = Available,
    )

    assertFalse(status.kind.usesNetwork)
    assertFalse(status.kind.usesLlm)
    assertFalse(status.needsAttention)
  }

  @Test
  fun completeRemoteInstanceIsReadyWithDetailsFromItsFields() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(baseUrl = "  http://localhost:11434  ", model = "  llama3  "),
      availability = Available,
    )

    assertTrue(status.kind.usesNetwork)
    assertTrue(status.kind.usesLlm)
    assertEquals("http://localhost:11434", status.endpoint)
    assertEquals("llama3", status.model)
    assertEquals(EngineReadiness.Ready, status.readiness)
    assertFalse(status.needsAttention)
  }

  @Test
  fun remoteWithoutAnEndpointNeedsAttention() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(baseUrl = ""),
      availability = Available,
    )

    assertTrue(status.needsAttention)
    assertEquals(EngineReadiness.NeedsSetup, status.readiness)
  }

  @Test
  fun remoteWithBlankFieldsNeedsAttention() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(baseUrl = "   ", model = "\n"),
      availability = Available,
    )

    assertTrue(status.needsAttention)
    assertEquals(EngineReadiness.NeedsSetup, status.readiness)
  }

  @Test
  fun keyedProviderWithoutAKeyNeedsAttentionEvenAtItsFixedOrigin() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(
        provider = RemoteProvider.Anthropic,
        baseUrl = "",
        apiKey = "",
        model = "claude-sonnet-4-5",
      ),
      availability = Available,
    )

    assertTrue(status.needsAttention)
    assertEquals(EngineReadiness.NeedsSetup, status.readiness)
  }

  @Test
  fun keyedProviderShowsItsFixedOriginOnceKeyed() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(
        provider = RemoteProvider.Anthropic,
        baseUrl = "http://localhost:11434",
        apiKey = "sk-ant",
        model = "claude-sonnet-4-5",
      ),
      availability = Available,
    )

    assertEquals("https://api.anthropic.com", status.endpoint)
    assertEquals(EngineReadiness.Ready, status.readiness)
    assertFalse(status.needsAttention)
  }

  @Test
  fun keylessProviderNeedsNoKey() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(
        provider = RemoteProvider.Ollama,
        apiKey = "",
        model = "llama3.2:latest",
      ),
      availability = Available,
    )

    assertFalse(status.needsAttention)
    assertEquals(EngineReadiness.Ready, status.readiness)
  }

  @Test
  fun unavailableRuntimeNeedsAttention() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance(),
      availability = Unavailable("runtime not implemented"),
    )

    assertTrue(status.needsAttention)
    assertEquals(EngineReadiness.NeedsSetup, status.readiness)
  }

  @Test
  fun instanceRefWithoutAnInstanceFallsBackToRemote() {
    val status = engineStatus(EngineRef.Instance("gone"), instance = null, availability = Available)

    assertEquals(EngineKind.Remote, status.kind)
    assertTrue(status.kind.usesNetwork)
    assertTrue(status.kind.usesLlm)
    assertTrue(status.needsAttention)
  }

  @Test
  fun anInstanceIsNamedByItsOwnLabel() {
    val status = engineStatus(
      ref = EngineRef.Instance("conn-1"),
      instance = remoteInstance().copy(label = "Work Claude"),
      availability = Available,
    )

    assertEquals("Work Claude", status.label)
  }

  @Test
  fun aBuiltinIsNamedByItsCatalogEntry() {
    val status = engineStatus(
      ref = EngineRef.Builtin(EngineKind.Remote),
      availability = Available,
    )

    assertEquals("Alpha Interplanetary", status.label)
    assertEquals("The official Alpha Interplanetary cloud engine.", status.description)
  }

  @Test
  fun anInstanceWithNoRowFallsBackToTheKindsOwnWords() {
    val status = engineStatus(EngineRef.Instance("gone"), instance = null, availability = Available)

    assertEquals(EngineKind.Remote.label, status.label)
    assertEquals(EngineKind.Remote.description, status.description)
  }
}
