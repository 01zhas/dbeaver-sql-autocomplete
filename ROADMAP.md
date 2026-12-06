# SQL Ghost Text roadmap

[GitHub Milestones](https://github.com/01zhas/dbeaver-sql-autocomplete/milestones)
are the primary source for scope and issue progress. This page describes the
product goals and how to verify them. The roadmap can change with user feedback,
engineering evidence and product research. Planned versions carry no release
dates. A milestone percentage counts all closed issues, including work marked “not
planned.” Implemented or shipped work can stay open while verification is
pending. Release readiness requires the applicable checks and an approved
release.

## Released versions

- [3.3.0 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0)
- [3.2.5 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5)
  is the latest stable release. It includes opt-in saved table names in the
  explicit picker.
- [3.1.1 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.1.1)
  delivered the identifier discovery hotfix.
- [3.1.0 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.1.0)
  delivered prediction engine improvements. See the
  [release notes](RELEASE-NOTES.md) for evidence and known limitations; the
  useful-length target of gate 10 is still not met (#23).
- [3.0.1 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.1)
  and [3.0.0 stable](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0)
  are the earlier stable releases; 3.1.0 Beta 1 and 3.0.1 Beta 1 were their
  pre-releases.
- [3.0.0 betas 1–6](https://github.com/01zhas/dbeaver-sql-autocomplete/releases)
  were published before 3.0.0 stable.
- [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)
  and [2.0.0.preview](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0.preview)
  are earlier prereleases. See the [changelog](CHANGELOG.md) for release history.

## Planned versions

### [3.0.1 — Reliability & Bug Fixes](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/2)

Improve the reliability of everyday completion and editor lifecycle.

- [#7](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/7) · Verify lazy metadata loading and prioritized details.
- [#17](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/17) · Reproduce and address intermittent learned-value misses.
- [#24](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/24) · Verify closed-editor retention and the upstream CT-138 path.
- [#43](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/43) · Cover incorrect analytical completions after CTEs or edits.

**Acceptance** · Reproduce each affected path with sanitized fixtures and
capture regression evidence. Measure F2 latency and request counts in an
installed editor with cold and warm metadata. Check stale results and
editor disposal. Record upstream status for CT-138 and verify any mitigation.

**Dependencies** · Disposable DBeaver, controlled JDBC metadata, memory
evidence and upstream Eclipse/DBeaver behavior for CT-138.

### [3.1.0 — Prediction Engine Improvements](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/3)

Increase useful completion and personalization while retaining semantic validation.

- [#6](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/6) · Measure scoped personalization and competing aliases.
- [#23](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/23) · Evaluate useful continuation length against gate 10.
- [#33](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/33) · Verify useful automatic picker invocation and refresh.
- [#34](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/34) · Complete dialect-aware SELECT output alias handling.
- [#50](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/50) · Verify forward-bound names in historical replay.
- [#54](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/54) · Find tables and views by remembered name fragments in FROM and JOIN.

**Acceptance** · Compare coverage, accuracy and useful length on a matched
baseline. Verify alias and connection scope isolation, safe abstention, dialect
behavior and picker revision handling. Apply the published gate criteria and
report any outstanding limitations.

**Dependencies** · Reproducible history fixtures, golden contracts, a matched
baseline and installed picker testing.

### [3.2.0 — Context Intelligence](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/4)

Use trustworthy catalog and session evidence in everyday SQL authoring. Core
paths shipped by 3.2.5. Keep outstanding verification in this milestone and use
the [3.2.5 acceptance checklist](qa/3.0/MANUAL-ACCEPTANCE-3.2.5.md) for the
remaining installed-editor checks.

- [#8](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/8) · Investigate DBeaver virtual foreign keys as scoped JOIN evidence.
- [#30](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/30) · Complete dialect-aware temporal expressions and predicates.
- [#32](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/32) · Show verified key and index evidence for JOIN and WHERE columns.
- [#38](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/38) · Discover temporary tables within their actual session lifetime.
- [#55](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/55) · Offer columns of a visible schema-qualified table while respecting aliases.
- [#73](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/73) · Discover names requiring quotes and insert the correctly quoted spelling.

**Acceptance** · Test real JDBC behavior by supported dialect and version.
Distinguish unknown metadata from a negative result. Verify qualified names, key
ordering where available, temporal types and session/transaction isolation.
Catalog hints stay advisory.

**Dependencies** · DBeaver virtual-key APIs, driver metadata and real JDBC
fixtures, including separate execution sessions for temporary relations.

### [3.2.5 — Exclusive Completion, Onboarding & Portable Distribution](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/12)

Released as stable [3.2.5](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5).

- [#88](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/88) · Preferences and first-run experience.
- [#89](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/89) · One completion provider at a time.
- [#91](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/91) · Portable offline plug-in ZIP in every release.
- [#92](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/92) and [#93](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/93) · Native settings recovery and connection-level overrides.
- [#99](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/99) · Recovery after a lost connection.

**Acceptance** · Isolated Linux evidence with the Internet blocked; the owner's
macOS checklist (#88, #89) is pending. Enterprise-scale performance is measured
separately in [#87](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87).

### [Before 3.3.0 — Slow-Network Completion](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/13)

Prioritize the earliest verified opt-in beta for slow database connections
before the 3.3.0 multiline and snippets milestone.

- [#68](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/68) · Search
  the active schema for unqualified relation names. Load other scopes when
  the user qualifies a name or selects a schema.
- [#85](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/85),
  [#86](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/86) and
  [#103](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/103) ·
  Show eligible cached names promptly, bound database work, and reduce
  repeated requests for warm metadata. Revalidate saved-only names before
  insertion.
- [#112](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/112) · Offer
  newly created tables from successful SQL execution as soon as their scope
  and transaction visibility are known.
- [#113](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/113) ·
  Reproduce delayed native parameter highlighting or argument hints and
  resolve any confirmed plug-in regression.

**Acceptance** · Compare the installed beta with stock DBeaver and stable
SQL Ghost Text under equivalent conditions. Record cold and warm
input-to-useful-paint P50/P95/P99, coverage, and JDBC request counts with and
without injected delay. Check cancellation, stale results, schema switching
and transaction visibility. Preserve warm dropdown P95 below 100 ms and
engine P95 below 30 ms. The full working-set promotion benchmark remains
tracked in [#87](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87).

### [3.3.0 — Multiline Ghost Text & SQL Snippets](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/5)

Released as stable [3.3.0](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0):
multiline Ghost Text, SQL snippets, inline Ghost Text beside the dropdown and
the persistent metadata index are on by default. Accepted limitations are listed
in the [release notes](RELEASE-NOTES.md#330) and `qa/3.0/DECISIONS.md`.

- [#28](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/28) · Trial
  CASE and ROW_NUMBER snippets with native linked editing, verified column
  choices and empty learning history.
- [#44](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/44) · Verify
  multiline inline previews with reserved space and preserved indentation.
- [#120](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/120) · Show inline Ghost Text
  alongside the plug-in's dropdown when both have valid candidates.

**Acceptance** · Compare snippets with stock templates on equivalent tasks.
Verify Tab, Shift+Tab, Escape and compound Undo. For multiline previews verify
no overlap with SQL below the caret, layout restoration after cancellation,
wrap, fold and scroll behavior, token-wise acceptance and render latency
against the single-line baseline. With inline and dropdown visible together,
verify focus, single insertion per key, one-step Undo and cancellation of stale
suggestions after editor or context changes.

**Dependencies** · Installed SWT/JFace editor tests, native linked editing and
a measured baseline. Multiline promotion depends on passing its acceptance
checks.

### [Advanced SQL Snippets & Analytical Templates](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/15)

The next package after 3.3.0 extends deterministic SQL continuation,
linked snippets, and explicit analytical query templates. Start with CTEs,
window frames, conditional aggregates, guarded conversions, and grouped
and joined queries. Stage dialect-specific date/time, JSON and predicate work
based on documented capabilities and database tests.

- [#123](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/123) · Context-aware analytical templates and linked fields.
- [#124](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/124) · Dialect-aware expression and window support.
- [#125](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/125) · Independent verification on the completed 3.3.0 baseline.

Use an empty history, verified metadata, right-context checks and one-step
Undo. Measure useful completions, editing actions, latency and correctness
against matched stock DBeaver and the 3.3.0 baseline. The retired
[Selective Column Lists milestone](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/7) preserves the original
decision and evidence for [#56](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/56).

### [3.5.0 — JOIN USING Completion](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/8)

[Complete an explicit USING list](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/57). For two inputs sharing
`batch` and `region`, offer the remaining shared name after the user enters
`USING (batch, …)`. Verify quoted names, chained joins, ambiguous input and
cold metadata. Compare with stock completion and preserve existing ON/FK
behavior. Depends on query-block scope and verified metadata for both inputs.

### [4.0.0 — Compound Query Assistance](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/9)

[Guide a later UNION ALL arm by output position](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/58). Show the
expected field at the caret using the first arm's known projection. Draw
selectable columns from the current arm. Check arity and type guidance
against each supported dialect. Unknown-width stars or unresolved types
limit what the editor can safely suggest.

For the major-version decision, compare an end-to-end analytical editing task
against stable 3.0.0 and stock DBeaver under equivalent installed conditions.
Record valid completions, editing actions, incorrect suggestions and P95 time
to a useful result with cold and warm metadata. Verify upgrade from 3.0.0,
history and preference preservation, rollback and the applicable release
gates. The version numbers describe planning horizons and carry no dates.

## [Continuous QA — Quality & Infrastructure](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/6)

- [#19](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/19) · GitHub
  Actions billing remains deferred. Continue local or disposable-environment QA.
- [#21](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/21) · Restore
  SWT editor coverage and verify editor lifecycle mutations.
- [#22](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/22) · Obtain
  independent semantic review of the two window fixtures.
- [#27](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/27) · Compare
  installed DBeaver SQL Assist and SQL Ghost Text using equivalent triggers and
  input-to-useful-paint endpoints.
- [#61](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/61) · Investigate the editor test's first-preview timeout under CPU load.
- [#115](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/115) and
  [#117](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/117) · Deferred cloud
  coordination and setup follow-ups. Track these with infrastructure maintenance
  while local Claude Code remains the primary implementation workflow.

Use targeted checks for changes and STANDARD for functional packages. Before
a release, track the applicable [acceptance gates](qa/3.0/ACCEPTANCE-MATRIX.md),
including installed behavior, real JDBC, performance, memory and soak,
mutation coverage and independent review. Record commits, artifact checksums,
platforms, sample counts and blocked checks. Separate headless, lightweight
and installed results. Report coverage and accuracy alongside latency.

## [Distribution & Installation — Follow-ups](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/14)

Track [the P2 and `-clean` interaction](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/72)
and [the Standard and Portable release asset contract](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/100).
Verify both ZIPs against their checksums, use disposable installation and
upgrade checks, and verify Portable installation offline. GitHub Milestones
tracks the full distribution and Continuous QA backlogs.

## Architecture experiments

[Persistent Metadata Index](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/11) evaluates an opt-in, bounded working-set index for slow remote catalogs. [The architecture and acceptance criteria](qa/architecture/persistent-metadata-index.md) require selective admission, permission isolation, database-load limits and an installed comparison with stock DBeaver, stable and current development. This milestone carries no release version or date.

## Roadmap maintenance

Search open and closed issues for duplicates before adding a finding. Record
severity, user impact, implementation risk, evidence and measurable acceptance
criteria. Recommend a milestone when the work fits its objective. A scope change
needs a justified product decision and a corresponding roadmap update.
