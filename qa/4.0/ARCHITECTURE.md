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
