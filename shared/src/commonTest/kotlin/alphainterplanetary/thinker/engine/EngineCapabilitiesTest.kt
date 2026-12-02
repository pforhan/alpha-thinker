package alphainterplanetary.thinker.engine

import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.runtime.OfflinePlanningEngine
import alphainterplanetary.thinker.testutil.FakePlanningEngine
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EngineCapabilitiesTest {

  @Test
  fun `offline kind does not use network or llm`() {
    assertFalse(EngineKind.Offline.usesNetwork)
    assertFalse(EngineKind.Offline.usesLlm)
  }

  @Test
  fun `remote kind uses network and llm`() {
    assertTrue(EngineKind.Remote.usesNetwork)
    assertTrue(EngineKind.Remote.usesLlm)
  }

}
