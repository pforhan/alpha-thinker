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

Compaction and export share transcript rendering, cache shape, and the engine call, but they enter differently, pick different transcripts/prompts, and handle failure/output differently.

```mermaid
flowchart LR
  subgraph C["Compaction path"]
    C0["ProjectRepository.buildContext<br/>during generation task"]
    C1["PhaseSummarization.compactionTranscripts<br/>past phases, exclude current, oldest first"]
    C2["Loop until transcript fits budget"]
    C3["Cache lookup<br/>intent = Compaction"]
    C4{"Cache hit?"}
    C5["PhaseSummarization.summarize<br/>propagates failure"]
    C6["Save CachedPhaseSummary<br/>intent = Compaction"]
    C7["Build SummarizedPhase<br/>mark covered questions compacted"]
    C8["Re-measure budget; stop when fits"]
    C9["PlanningContext.trim fallback"]
    C10["Summaries injected into prompt"]
    C0 --> C1 --> C2 --> C3 --> C4
    C4 -->|yes| C7
    C4 -->|no| C5 --> C6 --> C7 --> C8 --> C2
    C2 -->|"done / no more phases"| C9 --> C10
  end

  subgraph S["Shared engine path"]
    S1["PlanningEngine.canSummarize(intent)"]
    S2["LoggingPlanningEngine installs LogScope"]
    S3{"Intent"}
    S4["LogTopic.CompactionSummary"]
    S5["LogTopic.ExportSummary"]
    S6["KoogPlanningEngine.summarize"]
    S7["Compaction prompt<br/>settled decisions/constraints<br/>plain prose &lt;150 words"]
    S8["Export prompt<br/>themes/decisions/insights/open items<br/>human-readable &lt;220 words"]
    S9["Model reply = summary text"]
    S1 --> S2 --> S3
    S3 -->|Compaction| S4 --> S6 --> S7 --> S9
    S3 -->|Export| S5 --> S6 --> S8 --> S9
  end

  subgraph E["Export path"]
    E0["ExportRepository / ProjectExportSummarizer.summarizePhases"]
    E1["PhaseSummarization.exportTranscripts<br/>summarizable phases, include current, library order"]
    E2["For each transcript"]
    E3["Cache lookup<br/>intent = Export"]
    E4{"Cache hit?"}
    E5["PhaseSummarization.summarizeOrNull<br/>best-effort; null on unsupported/failure"]
    E6["Save CachedPhaseSummary<br/>intent = Export"]
    E7["Omit phase summary"]
    E8["Map&lt;Phase, String&gt;"]
    E9["ProjectExportRenderer includes summary<br/>when ExportConfig.includeSummaries"]
    E0 --> E1 --> E2 --> E3 --> E4
    E4 -->|yes| E8
    E4 -->|no| E5
    E5 -->|summary| E6 --> E8 --> E2
    E5 -->|null| E7 --> E2
    E2 -->|done| E9
  end

  C5 -.-> S1
  E5 -.-> S1
  S9 -.-> C6
  S9 -.-> E6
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
