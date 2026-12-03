# Architecture map

- `GhostTextAddIn`: DBeaver editor lifecycle, context snapshots, asynchronous prediction and key delivery.
- `SqlCompletionContext`, `WindowPartition`, `PostgresPartitions`: statement scope and cropped-document safety.
- `SqlSyntax`, `PredictionEngine`, `ConfidenceGate`: syntax candidates, replay, ranking and confidence.
- `MetadataSuggestions`, `DatabaseCapabilities`, `ColumnInspector`: cached metadata, functions and opt-in examples.
- `SqlHistory`, `HistoryIndex`, `FeedbackCollector`: scoped local history and learning.
- `SuggestionPicker`, `GhostKeyAcceptance`: completion UI and keyboard policy.
- `tests/dev`, `tests/acceptance`, `tests/property`: headless contracts; `tests/ui/LightweightEditorTest.java`: SWT/JFace fixture; `tests/ui/SwtLifecycleProbe.java`: installed DBeaver probe.
