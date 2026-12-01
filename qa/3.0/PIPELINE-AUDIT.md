# Production pipeline audit — initial 3A findings

Source revision `cf61ade3891b07cb7986b3b40d1a7a74e6dcc124`; static inspection, not a measured runtime trace. The untracked diagnostics file is not connected to this pipeline.

1. `GhostTextAddIn` listens for editor events, schedules a coalesced asynchronous refresh, snapshots up to 4096 characters on either side of the model cursor and captures revision, connection, dialect and schema.
2. Automatic refresh starts only when the current line prefix is nonblank. `EditorSnapshot.resolve` masks dialect line comments and finds statement bounds; ambiguous newline SELECT boundaries may require AST confirmation before the deadline. A failed or timed-out resolution can return no statement.
3. Analysis and semantic inspection run on the prediction executor. Results reach the UI through `asyncExec` and are discarded on interruption, disposal, generation mismatch or changed context. Metadata is cached or loaded asynchronously; delayed loading schedules another refresh.
4. `refreshResolved` can return early for opening syntax, predicate aliases, learned aliases or dialect templates. Normal automatic prediction requires an end-of-line cursor and valid statement and analysis. The picker is a separate explicit path.
5. `predict` tries exact history, normalized template, functions, then statistical prediction and stabilization. Identifier candidates depend on available complete metadata; semantic scope filters some candidate types. History is scoped by connection and dialect, with catalog/schema checks for replay.
6. Statistical generation applies per-token confidence, semantic validity, sequence confidence and insertion validation. Replay validates each increment and retains its last validated prefix if later generation stops. Both paths are bounded by token/character limits and deadline. Stopping conditions do not by themselves prove excessive threshold strictness.
7. UI delivery checks current revision and context again. `show` clears the preview away from end of line. `paint` draws the current preview; a queued result is not evidence that pixels were painted.

## Observable implications and open questions

- A caret on a blank line cannot start automatic prediction, even if the previous line contains an unfinished statement. This is a specific suppression, not proof that every multiline quality report has this cause.
- A caret with non-newline text to its right is excluded from the normal automatic prediction and inline display paths. Measure its effect before changing behavior; insertion must preserve the text on both sides.
- The 20 ms budget begins before statement resolution and includes queue and UI scheduling time. Deadline, cancellation, incomplete metadata and confidence can all cause empty or shorter results; their relative frequencies remain unknown.
- The snapshot window and statement parser bound context. Prior history and metadata are separate from local statement scope. Verify connection/catalog/schema transitions and context isolation dynamically.
- No capture currently establishes candidate counts, ranking factors, rejection reason or painted state for actual requests. Do not infer these from a static branch or assign a single cause to an empty result.

Follow-up needs production-path instrumentation with bounded local storage, default-off capture and no raw SQL, literals or private identifiers; reason labels must reflect observed events rather than guesses.
