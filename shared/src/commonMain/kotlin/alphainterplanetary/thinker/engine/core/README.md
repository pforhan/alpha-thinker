# Engine core

Small, stateless primitives for turning project Q&A into prompt context and summaries.

## When you want to…

### Render or budget the planning transcript
- **`PlanningContext`** — render questions with their answer state (`line`/`render`), estimate/budget/trim transcripts to a model window (`estimateTokens`, `budgetTokens`, `nearLimit`, `trim`), and prepend prior `SummarizedPhase`s into context. Pure formatting/budgeting; it does not select phases or call an engine.

### Represent a phase for summarization or compaction
- **`PhaseQuestions`** (`model`) is the cheap phase-content unit (questions/rounds/stats).  
- **`PhaseTranscript`** is the *rendered, materialized* input for a model: a phase’s summarizable questions plus `transcript` text and `estimatedTokens`. Build with `PhaseTranscript.from(phaseQuestions, render)` or `Project.phaseTranscripts(...)`. Convert a produced summary back into prompt context with `toSummarizedPhase(...)`.
- **`SummarizedPhase`** is the *output*: summary text for a phase and the `coversQuestionIds` it replaces in a rendered transcript.

### Summarize past phases (and not confuse it with the engine call)
- **`PhaseSummarization`** — shared orchestration: selects which phase transcripts to summarize (`compactionTranscripts` / `exportTranscripts`), and runs summarization via the engine (`summarize` / `summarizeOrNull`) for a given `PhaseSummaryIntent`, with consistent best-effort/cancellation behavior. Use this when you need “summarize phase(s) for compaction/export.”
- **`PlanningEngine.summarize(...)`** — low-level engine capability: given one phase’s already-rendered `transcript` string and a `PhaseSummaryIntent`, ask *that engine* to write an intent-appropriate summary and return the text (gated by `PlanningEngine.canSummarize(intent)`). It does **not** select phases, render transcripts, manage budgets, or build a `SummarizedPhase`; `PhaseSummarization` (and callers like the repository) own that workflow around it.
- **`PhaseSummaryIntent`** — the summary kind/consumer intent (e.g. prompt/context compaction vs export/document summary). It is part of the generation contract and the cache key, so different intents can produce and store different summaries for the same phase content without conflation.

### Summary paths at a glance

Compaction and export share the cache shape, transcript model, and engine call, but they enter differently, select different transcripts, handle failures differently, and produce different outputs. The merged flow below shows the shared path once and branches only at intent-specific decisions.

```mermaid
flowchart TB
  CE["Compaction entry<br/>ProjectRepository.buildContext<br/>inside generation task"]
  EE["Export entry<br/>ProjectExportSummarizer.summarizePhases<br/>before render"]

  CS["Select transcripts<br/>PhaseSummarization.compactionTranscripts<br/>past phases, exclude current, oldest first"]
  ES["Select transcripts<br/>PhaseSummarization.exportTranscripts<br/>summarizable phases, include current, library order"]

  CL["Loop oldest-first until transcript fits budget"]
  EL["For each transcript, best-effort"]

  LOOKUP["Intent-keyed cache lookup<br/>project revision + phase + intent + engine identity + covered content hash"]
  HIT{"Cache hit?"}

  CMISS["Miss: PhaseSummarization.summarize<br/>propagates failure"]
  EMISS["Miss: PhaseSummarization.summarizeOrNull<br/>canSummarize(intent) gate; null on unsupported/failure"]

  LOG{"Intent?"}
  CLOG["LogTopic.CompactionSummary"]
  ELOG["LogTopic.ExportSummary"]

  ENGINE["KoogPlanningEngine.summarize"]
  CPROMPT["Compaction prompt<br/>settled decisions/constraints/rulings<br/>plain prose &lt;150 words"]
  EPROMPT["Export prompt<br/>themes, decisions, insights, open items<br/>human-readable &lt;220 words"]
  REPLY["Model reply = summary text"]

  SAVE["Save CachedPhaseSummary<br/>same intent key"]

  CUSE["Build SummarizedPhase<br/>mark covered questions compacted<br/>re-measure; stop when budget fits"]
  COUT["PlanningContext.trim fallback<br/>summaries injected into prompt"]

  ENULL["Omit phase summary<br/>export still succeeds"]
  EUSE["Add phase summary to map"]
  EOUT["ProjectExportRenderer renders summary<br/>when ExportConfig.includeSummaries"]

  CE --> CS --> CL --> LOOKUP
  EE --> ES --> EL --> LOOKUP

  LOOKUP --> HIT
  HIT -->|"Compaction hit"| CUSE
  HIT -->|"Export hit"| EUSE
  HIT -->|"Compaction miss"| CMISS --> LOG
  HIT -->|"Export miss"| EMISS
  EMISS -->|"summary"| LOG
  EMISS -->|"null"| ENULL --> EL

  LOG -->|Compaction| CLOG --> ENGINE --> CPROMPT --> REPLY
  LOG -->|Export| ELOG --> ENGINE --> EPROMPT --> REPLY

  REPLY --> SAVE
  SAVE -->|"Compaction"| CUSE --> CL
  CL -->|"budget fits / no more phases"| COUT
  SAVE -->|"Export"| EUSE --> EL
  EL -->|"done"| EOUT
```

| Aspect | Compaction | Export |
|---|---|---|
| Entry | `ProjectRepository.buildContext` | `ProjectExportSummarizer.summarizePhases` |
| Transcript selection | `compactionTranscripts`: past phases, excludes current, oldest first | `exportTranscripts`: summarizable phases, includes current, library order |
| Cache intent | `PhaseSummaryIntent.Compaction` | `PhaseSummaryIntent.Export` |
| Engine call | `PhaseSummarization.summarize` (propagates failure) | `PhaseSummarization.summarizeOrNull` (best-effort) |
| Log topic | `LogTopic.CompactionSummary` | `LogTopic.ExportSummary` |
| Output | `SummarizedPhase` injected into prompt; covered answers become compacted | `Map<Phase, String>` rendered by export document when summaries enabled |
| Failure behavior | Summarize failure propagates; trim fallback still applies to fit budget | Missing/failed summary omitted; export still succeeds |

### Generate planning content
- **`PlanningEngine`** — stateless contract for title recommendation, question generation, and optional intent-aware summarization (`summarize`, `canSummarize(intent)`), with `source`, `contextWindowTokens`, and lifecycle. Implementations/decorators provide the actual behavior (e.g. offline/LLM, logging, delays).
- **`QuestionBatch`** — result of a question-generation round (`questions`, `done`).
- **`PlanningEngineSelector`** — resolves the currently active engine.
- **`ForwardingPlanningEngine`** — base for decorators that forward engine identity/capabilities.
