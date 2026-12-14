package alphainterplanetary.thinker.ui.chrome

import alphainterplanetary.thinker.engine.config.EngineAvailability
import alphainterplanetary.thinker.engine.config.EngineAvailability.Unavailable
import alphainterplanetary.thinker.engine.config.EngineCatalog
import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.RemoteProvider

/** The headline readiness of the selected engine. */
enum class EngineReadiness {
  /** The engine runs locally with no setup needed. */
  Local,

  /** The engine is configured and ready to use. */
  Ready,

  /** The engine needs configuration before it can run. */
  NeedsSetup,
}

/**
 * The app-wide engine status: what the selected engine *will do*, derived from
 * the ref and the remote connection settings — never from a probe of the device,
 * and never from a toggle, so it cannot disagree with
 * [alphainterplanetary.thinker.engine.config.EngineRegistry].
 *
 * The header cluster, the flyout, and the Status sheet all read this one
 * derivation instead of each re-deriving with its own `when`.
 */
data class EngineStatus(
  val kind: EngineKind,
  /**
   * The name of the selected engine: the instance's own label where the ref is
   * an instance, the catalog entry's label for a built-in.
   */
  val label: String,
  /** One line on what the selected engine is. */
  val description: String,
  /** The configured endpoint, or empty when not applicable/configured. */
  val endpoint: String,
  /** The configured model, or empty when not applicable/configured. */
  val model: String,
  /**
   * Whether the engine is selected but not ready to run — missing
   * configuration or unavailable.
   */
  val needsAttention: Boolean,
) {
  val readiness: EngineReadiness
    get() = when {
      needsAttention -> EngineReadiness.NeedsSetup
      !kind.usesLlm -> EngineReadiness.Local
      else -> EngineReadiness.Ready
    }
}

/**
 * Derives the status the chrome displays for [ref].
 *
 * [instance] is the configuration for [EngineRef.Instance] refs. The base URL is
 * shown as configured rather than re-normalized here.
 */
fun engineStatus(
  ref: EngineRef,
  instance: EngineInstance? = null,
  availability: EngineAvailability,
): EngineStatus {
  val kind = when (ref) {
    is EngineRef.Builtin -> ref.kind
    is EngineRef.Instance -> instance?.kind ?: EngineKind.Remote
  }

  val entry = EngineCatalog.entries(listOfNotNull(instance)).firstOrNull { it.ref == ref }
  val label = entry?.label?.ifBlank { kind.label } ?: kind.label
  val description = entry?.description ?: kind.description

  val url = instance?.baseUrl?.trim() ?: ""
  val model = instance?.model?.trim() ?: ""
  val provider = instance?.provider ?: RemoteProvider.Default
  val apiKey = instance?.apiKey ?: ""

  val builtinRemote = ref as? EngineRef.Builtin == EngineRef.Builtin(EngineKind.Remote)

  val endpoint: String = when {
    builtinRemote -> EngineCatalog.alphaInterplanetaryConnection.baseUrl
    kind == EngineKind.Offline -> ""
    !provider.configurableBaseUrl -> provider.defaultBaseUrl
    else -> url
  }

  val modelDetail: String = when {
    builtinRemote -> EngineCatalog.alphaInterplanetaryConnection.model
    kind == EngineKind.Offline -> ""
    else -> model
  }

  val configured = when {
    kind == EngineKind.Offline -> true
    builtinRemote -> true
    provider.requiresApiKey && apiKey.isBlank() -> false
    provider.configurableBaseUrl && url.isBlank() -> false
    model.isBlank() -> false
    else -> true
  }

  val needsAttention = !configured || availability is Unavailable

  return EngineStatus(
    kind = kind,
    label = label,
    description = description,
    endpoint = endpoint,
    model = modelDetail,
    needsAttention = needsAttention,
  )
}
