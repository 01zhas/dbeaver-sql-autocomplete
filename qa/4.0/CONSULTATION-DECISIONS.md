# Decisions on the 2026-12-08 architecture consultation

The response (held by the owner, not committed) is design advice from a static reading of `823bb38`, not an audit or
approval. Each item below is a hypothesis until its experiment has run. Update the Result column with evidence only.

## Source findings, checked against the code

| # | Finding | Check | Action |
|---|---|---|---|
| 1 | Inline margin uses the raw score, not the score that ordered the list | Confirmed; the #167 merge added more adjustments | Fix now: snapshot carries the effective score |
| 2 | Beside a list, the first row becomes ghost text without the confidence check | Confirmed (`RecommendationOrchestrator.offer`) | Fix now: same gate in `SurfaceSelector`, keep #120/#146 tests |
| 3 | Case folding attaches history to an arbitrary one of two names differing in case | Confirmed (`CandidatePool.foldCase`) | Fix now: do not fold when ambiguous; permutation test |
| 4 | Confidence values from different sources are not one probability; replay "verified" needs checking | First part confirmed; second not checked | Q1 experiment; test replay verification with incomplete metadata |
| 5 | 500 ms publication wait can time out; scope has no principal or role | Confirmed for the record types; whether the connection id covers role is not checked | #166 and #157, before any broader persistent reuse |
| 6 | Value candidates skip safety checks on the producer's word | Confirmed by design | Add a producer contract test |

## Decisions Q1-Q8

| Q | Decision | Rationale | Experiment | Acceptance metrics | Components |
|---|---|---|---|---|---|
| 1 Ranking | Accept the separation of validity, intent probability and edit utility. Defer a fitted model. | No labelled data yet; a complex model on today's replays would overfit. The #167 `u/(u+1)` override stays only as a regression guard. | Frozen candidate pool: current score, simple lexicographic intent, conditional extend-or-stop utility with a Beta prior | Top-1, MRR, wrong extra characters, keys saved, abstention; identifiers non-inferior; no invalid offer | `SharedRanker`, `SurfaceSelector`, `SequenceProvider` |
| 2 Evaluation | Accept, first priority. Synthetic corpus only for now. | Nothing else can be judged without it. Public corpora need the owner's permission to download and a licence check; a sealed holdout needs a keeper other than the implementer. | Headless replay recording generated / ranked / shown per opportunity; grouped by schema and query family; degraded-ranker and removed-source mutants | Mutants detected; paired bootstrap over groups with 95% interval; hand-checked metric tests | new `tests/eval/`, `score.py` |
| 3 Knowledge | Fix scope first (#166). Defer typed clause fragments. | Isolation is correctness; fragments are worth building only if evaluation shows a transfer gap. | Predicate and projection fragments against exact replay on renamed tables and new filters | New correct keys saved; zero cross-scope names; restart parity | `KnowledgeEngine`, `HistoryIndex`, `SqlHistory` |
| 4 Cold start | Accept measuring candidate recall first. No new parser or grammar library. | A ranker cannot recover what was never generated; the gap's size is unknown. | Recall of current providers per clause; then DBeaver's semantic facts as an extra source | Cold candidate recall per slot; adapter latency; no forced JDBC | `IdentifierProvider`, `SemanticAliases` |
| 5 JDBC | Accept; partly present. Keep one lane. Defer a listing cost model. | `JdbcNames` already stops case variants when superseded, and #162's real cause was optional work on the lane. | Delayed-driver trace (300 ms, 1 s, 3 s, stalled) asserting no obsolete follow-up and one in-flight equivalent request; installed #162 | Time to first correct list no worse than 3.3.0; metadata calls; recall unchanged | `CompletionCache`, `JdbcNames`, `MetadataSuggestions` |
| 6 Index | Defer the rewrite; accept the oracle and the negative-answer rule now. | The query cache works for current sizes; identity bugs from a rewrite would be systemic. | Randomised reference-set test over the current `known()` path; 100k-name timing | No absence claimed from partial coverage; P99 under 5 ms | `CompletionCache`, `MetadataSuggestions` |
| 7 Orchestration | Accept: pending is not empty, selection by edit identity, state-machine tests. No reactive framework. | #168 looks like exactly this class of fault. | Seeded event interleavings with stale-epoch and reset-selection mutants | No stale paint or accept; selected edit stays; no late resurrection | `RecommendationOrchestrator`, `GhostTextAddIn` |
| 8 Context | Accept profiling first. Defer the incremental index. | #164's cause is unknown and the headless path is already fast. | #164 with the plug-in disabled, v3.3.0 and 4.0, same script | Time owned by the plug-in identified | `GhostTextAddIn`, `Familiarity` |

## Order

1. Findings 1-3 and 6 with regression tests.
2. Evaluation framework (Q2), then candidate recall (Q4) and the ranking ablation (Q1).
3. #166 scope and persistence; #168 with the state-machine tests.
4. #164 profiling; Q3, Q6 only if the measurements point there.

## Owner direction, 2026-12-08

- Approved: downloading Spider, BIRD, SParC and optionally Spider 2.0 for offline evaluation, within each dataset's
  licence; datasets are not committed. Public data is never called a sealed holdout.
- Roles: ChatGPT consults on architecture and QA design; Codex audits implementation and test effectiveness; the owner
  holds the sealed acceptance dataset, run by a separate auditor against a frozen candidate (`AUDITOR.md`).
- Priority: #166; cold-start candidates; reuse DBeaver semantics; recall before weights; unseen schemas and
  structures; Context Engine and Orchestrator; the QA contract of #152. No release before all gates.
