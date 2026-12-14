# SQL Ghost Text 4.0 architecture

## As is (3.3.x, checked against source)

```mermaid
flowchart TD
  E[SQL editor] --> A[GhostTextAddIn: events, gating, orchestration, rendering, keys]
  A -->|no list open| P[PredictionPipeline / PredictionEngine: history, n-gram] --> G[Ghost text]
  A -->|list requested or opened after a dot| L[refreshResolved: metadata + grammar + functions + snippets] --> D[Dropdown]
  A --> M[MetadataSuggestions] --> C[CompletionCache: one bucket per lookup text] --> J[JDBC]
  C --- S[MetadataStore: PostgreSQL only]
```

Established limits: `automaticColumnPicker` opens a list only when the line ends in `.`; a list that closed for lack of
matches does not return while the same name is typed. Each prefix and fragment is a separate cache bucket, so names
already known from one lookup are invisible to another. `refreshResolved` returns early from several branches, so one
provider hides the others. Ranking is the order of concatenation (`withSyntax`, `afterColumns`).

## Direction (incremental; no rewrite)

| Module | Carrier | First step |
|---|---|---|
| Context | SqlCompletionContext | document-level references |
| Orchestrator | GhostTextAddIn.refreshResolved, moving out as it changes | list available while a name is typed |
| Knowledge | SqlHistory, HistoryIndex, TempRelations | shared by list and ghost |
| Metadata | CompletionCache + MetadataSuggestions | known names across buckets, local first |
| Candidates | CompletionChoices.Choice | add origin where ranking needs it |
| Ranking and validation | CompletionChoices | one ordering function for both surfaces |
| Presentation | SuggestionPicker, ghost painter | already coexist (#146) |

## Implementation under the owner's contract (#152, 2026-12-08)

The narrowed plan that kept separate ghost and list scoring is withdrawn. Contract: the epic body, sections 1-7.
Shared types: `Recommendation` (candidate, context, provider, batch, snapshot) and `CandidatePool` (evidence merge).

| Owner | Files | Delivers |
|---|---|---|
| Lead | `Recommendation`, `CandidatePool`, `RecommendationOrchestrator`, `GhostTextAddIn`, `test.sh` merges | Contracts, orchestrator, wiring, removal of legacy winner paths |
| Ranking | `SharedRanker`, `SurfaceSelector` | One relevance function; inline gate and dropdown filter over one ranked list |
| Sequence providers | `SequenceProvider`, `PredictionPipeline`, `PredictionEngine` | History, template, statistical, grammar and function candidates, none preselected |
| Identifier providers | `IdentifierProvider`, `CompletionChoices` | Metadata, alias, join, syntax and snippet candidates |
| Metadata engine | `MetadataEngine`, `DatasourceProfile`, `MetadataSuggestions`, `CompletionCache` | Canonical object lookup, completeness, profiles, request accounting |
| Knowledge engine | `KnowledgeEngine`, `HistoryCapture`, `HistoryIndex`, `SqlHistory`, `FeedbackCollector` | One read contract, publish-before-next-request barrier |

Order: A pool and adapters, B ranker, C orchestrator and removal of old paths, D knowledge, metadata and scheduling,
E installed acceptance. Legacy paths still produce every suggestion until step C lands.

### As wired (5b8edc1)

```mermaid
flowchart TD
  A[GhostTextAddIn: events, context capture, gather inputs, list opening, render, keys, metadata scheduling] --> O[RecommendationOrchestrator]
  KE[KnowledgeEngine] --> A
  ME[MetadataSuggestions, CompletionCache, DatasourceProfile] --> A
  O --> IP[IdentifierProvider]
  O --> SP[SequenceProvider]
  IP --> CP[CandidatePool: merge by resulting edit]
  SP --> CP
  CP --> SR[SharedRanker: safety filter, one score, cap 256]
  SR --> S[Snapshot]
  S --> I[SurfaceSelector.inline]
  S --> D[SurfaceSelector.dropdown]
```

```mermaid
classDiagram
  class Provider { <<interface>> +name() +provide(Context) Batch }
  class Recommendation { insertion; replaced; type; sources; verification; freshness; signals }
  class Snapshot { revision; scopeEpoch; ranked; pendingProviders }
  Provider <|.. IdentifierProvider
  Provider <|.. SequenceProvider
  Provider --> Recommendation
  RecommendationOrchestrator --> Provider
  RecommendationOrchestrator --> CandidatePool
  RecommendationOrchestrator --> SharedRanker
  SharedRanker --> Snapshot
  SurfaceSelector --> Snapshot
```

```mermaid
sequenceDiagram
  participant E as GhostTextAddIn
  participant M as Metadata engine
  participant O as Orchestrator
  E->>M: find(target): local answer, optional refresh
  E->>O: offer(context, rules)
  O->>O: providers, pool, rank
  O-->>E: Offer(snapshot, inline, rows)
  E->>M: run refresh for missing or stale scopes
  M-->>E: ready
  E->>O: offer again for the current revision
```

Not yet as the contract describes:
- Routing (accepted remainder, values, statement opening, list opening) is `RecommendationOrchestrator.route` and
  `SurfaceSelector`, tested headless by `ListRoutingTest`; `RequestContext` carries one captured request. The editor
  still gathers provider inputs, starts metadata loads and applies the route to its widgets. Knowledge layers are read
  through `KnowledgeEngine`, not snapshotted into the context. `EvalHarness` still mirrors the routing.
- Inline eligibility depends on which provider supplied a candidate (`RecommendationOrchestrator.INLINE`), and beside a
  list the inline text may fall back to the first list row.
- `PredictionPipeline.predict` remains as a headless driver; `opening` and `rule` are still called by the editor.
- Ranker weights are hand-set and untuned.
