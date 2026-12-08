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

## Candidate model and ranking: migration plan (2026-12-08)

From a read-only design pass. Ghost text is a gated, multi-token decision and the list is for recall, so one scoring
function for both is not planned: it would risk the zero-incorrect-offers property. Instead:

1. Tag `CompletionChoices.Choice` with its origin (and verified or not); no behaviour change.
2. Replace the chain of list merges with one `CompletionChoices.order(rows, limit)`, proven identical by a
   characterization test written first.
3. Only if replays show the surfaces disagreeing often: lift the list row that matches a validated ghost.

None of these is expected to reduce holdout misses. This narrows the owner's "shared ranking" requirement and should be
reported as such.
