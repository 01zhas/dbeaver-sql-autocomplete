# Consultation request: SQL Ghost Text 4.0.0

**To:** an independent Principal Software Architect and Algorithm Engineer.
**From:** the lead engineer of the 4.0 work.
**Date:** 2026-12-08.

I am asking for design decisions on eight problems, not for a code review or a status check. Please attack the design.
Where you think a premise below is wrong, say so first. I will treat each recommendation as a hypothesis and test it
before adopting it.

## How to inspect

| Item | Value |
|---|---|
| Repository (public) | https://github.com/01zhas/dbeaver-sql-autocomplete |
| Branch and commit described here | `feat/4.0-recommendation-engine` at `823bb3867a23a69dfddeaaea4fae8e126ada07da` |
| Browse that commit | https://github.com/01zhas/dbeaver-sql-autocomplete/tree/823bb3867a23a69dfddeaaea4fae8e126ada07da |
| Unmerged experiment (see Q1) | `fix/4.0-167-history-confidence` at `6762051` |
| Epic and contract | #152 |
| Learning requirements | #158 |
| Open defects used below | #156, #162, #164, #166, #167 (`.../issues/<n>`) |
| Design and evidence | `qa/4.0/ARCHITECTURE.md`, `BASELINE.md`, `MEASUREMENTS.md`, `score.py` |
| Source | `src/dev/sqlghost/` ; tests `tests/dev/sqlghost/`, installed probe `tests/ui/IsolatedAcceptanceProbe.java` |

## Product and constraints (apply to every question)

An Eclipse/JFace plug-in for DBeaver CE 26.2 (Java 21) that offers inline ghost text and a completion list in the SQL
editor, for analysts working in one long-lived script against PostgreSQL, StarRocks, MySQL and other JDBC sources.

- **Latency:** no JDBC or disk on the UI thread; local answers first; the statistical path has a 20 ms budget.
- **Memory:** bounded structures (10,000 history statements, 5,000 per connection; 96 names per metadata lookup).
- **Correctness:** an offered edit must be valid at the caret; unverified names must never be presented as verified;
  nothing is learned from failed or unexecuted SQL.
- **Privacy:** all local; no remote inference or LLM; literal values are persisted only with explicit opt-in.
- **Isolation:** connection, principal, role, catalog and schema must not leak into one another.
- **Compatibility:** Tab, Right, Enter, Up, Down, Escape and Undo behaviour must hold; existing libraries only
  (JGraphT, fastutil are already present) unless a new one clearly pays for itself.
- **Team reality:** changes are made by one AI-assisted engineering effort; independent review is currently scarce.

## Architecture as built

```
GhostTextAddIn (events, context capture, input gathering, list opening, rendering, keys, load scheduling)
  -> RecommendationOrchestrator
       -> IdentifierProvider (names, columns, schemas, aliases, joins, syntax, functions, snippets)
       -> SequenceProvider (exact history, template history, statistical n-gram, grammar facts, functions)
       -> CandidatePool (merge equal edits, union evidence)
       -> SharedRanker (safety filter, one score, cap 256) -> Snapshot
       -> SurfaceSelector.inline / SurfaceSelector.dropdown
```

## Where the results stand

Installed disposable DBeaver, local StarRocks, synthetic SQL, **one run per arm** unless stated. "Useful" means the
expected text was in the ghost or the list without a keypress.

| Measure | v3.3.0 | 4.0 | Note |
|---|---|---|---|
| Replay I tuned against, useful of 72 | 39 | 69 | not evidence of generalisation |
| Holdout 1, before any change in response to it | 44/54 | 47/54 | 1.4x fewer misses; now spent |
| Holdout 2, likewise | 33/51 | 37/51 | 1.3x fewer misses; now spent |
| Replay with 300 ms added per server reply | 41/72 | 67/72 | |
| First table list after `schema.`, 300 ms | 1.0 s | 3.2 s | **regression**, #162; unmerged fix reports 1.08 s |
| First `lower(` ghost, 300 ms | 0.5 s | 2.0 s | **regression** |
| Server `SHOW` statements, direct / 300 ms | 169 / 136 | 130 / 96 | includes DBeaver's own |
| Wiring both surfaces to one ranker, holdout 1 rerun | 53/54 before | 53/54 after | no quality gain |

**The goal of a 5x improvement is not met.** The new architecture changed structure, not measured quality.

## Questions, in priority order

| # | Question | Impact | My uncertainty |
|---|---|---|---|
| 1 | One score for identifiers and multi-token constructions | very high | very high |
| 2 | An oracle and workload that can measure quality at all | very high | high |
| 3 | Knowledge representation and generalisation | very high | high |
| 4 | Cold-start candidates (where the unseen-SQL misses are) | high | high |
| 5 | Metadata scheduling over one slow JDBC connection | high | medium |
| 6 | Canonical metadata index | medium-high | medium |
| 7 | Progressive, revision-consistent orchestration | medium-high | medium |
| 8 | Incremental context for large documents | medium | medium |

---

## Q1. How should identifiers and learned multi-token constructions be ranked and gated?

**1. Problem.** Candidates of different kinds (a verified column, a keyword, a function, a 12-token replayed
construction) need one order, plus an abstention decision for inline text. Their evidence is not commensurable.

**2. Current implementation.** `SharedRanker.score` is a hand-set linear sum plus bonuses:

```java
CONTEXT=.20, LEXICAL=.25, VERIFIED=.35, LEARNED=.30, EDIT_UTILITY=.02, EXPECTED=.35, EXACT=.5
DOCUMENT=.03, SESSION=.03, EXECUTED=.05, ACCEPTED=.04, SYNTACTIC_SHARE=.25, UTILITY_CAP=8
score = CONTEXT*syntaxContext + LEXICAL*lexical + VERIFIED*verified + LEARNED*modelConfidence
      + DOCUMENT*documentUse + SESSION*sessionUse + EXECUTED*executionHistory + ACCEPTED*acceptedHistory
      + EDIT_UTILITY*min(editUtility,8)/8 + (expected? EXPECTED:0) + (typedInFull? EXACT:0)
// then: a FUNCTION is clamped below the lowest column (#147)
```

Inline (`SurfaceSelector`): take the best appendable candidate; show it if `score >= .25` and either
`modelConfidence >= .65`, or it is not UNKNOWN and leads every disagreeing candidate by `.05`.

**Things I think are wrong with it.**
- No weight was fitted. They were adjusted until existing tests and one replay passed.
- `sessionUse` and `acceptedHistory` have weights but I find no provider that sets them: dead terms.
- At `823bb38` every replayed construction gets `executionHistory = 1`, whatever its frequency.
- Overrides sit on top of the sum (function clamp, EXACT, EXPECTED): the linear form is not carrying the policy.
- Merging takes the maximum of each signal, so correlated evidence is neither combined nor discounted properly.
- `modelConfidence` mixes an n-gram probability with a replay's score; these are not the same quantity.
- The statistical generator still has its own ranker and gate (`ProbabilityRanker`, `ConfidenceGate`) upstream.

**3. Evidence.** #167: after **one** execution, typing `WHERE o.crea` lists `…ted_at >=` (history) above the column
`created_at`; before the execution the column is first. Enter then inserts the longer text.

**4. Root cause.** Confirmed: flat history signal. Hypothesis: even with frequency, weights cannot separate "the name"
from "the name plus more", because both draw support from the same executions. The unmerged fix (`6762051`) adds
`habit = u/(u+1)` over decayed uses and then a **pairwise override**: a replay that extends a verified name is forced
just below it until `habit >= .65`, then just above it. I regard this as another patch on the score, and it is not
yet measured by me.

**5. Constraints.** Deterministic, independent of provider order, explainable, microseconds per candidate over at
most a few hundred candidates, works with zero history, no heavy ML dependency.

**6. Alternatives considered.** (a) Two surface-specific rankers: forbidden by #152 and was the 3.x design.
(b) First-hit cascade of sources: removed, it hid candidates. (c) Weight nudging: what produced the current state.
Not tried: learned linear ranking from accept/ignore events, expected-keystrokes-saved ranking, a calibrated
probability per source.

**7. Specific question.** Should I replace the weighted sum with an explicit expected-utility model, e.g.
`U(c) = P(accept prefix k of c) * saved(k) - cost(wrong)`, where a multi-token construction is a chain of per-token
probabilities and the identifier is its first link? If so: how should the per-source probabilities be calibrated from
the little data one user produces (priors, backoff, smoothing), and how should list order differ from inline gating
without becoming a second ranker?

**8. Success criteria.** On held-out sessions: expected keystrokes saved, MRR and top-1 at least no worse for
identifiers and better for constructions; calibration error of the inline probability reported; zero invalid offers;
no hand-written override needed for the #147 and #167 scenarios.

---

## Q2. What oracle and workload can measure whether suggestions are good?

**1. Problem.** I cannot currently tell an improvement from overfitting.

**2. Current implementation.** `IsolatedAcceptanceProbe` types fixed synthetic scripts with `xdotool` into a real
DBeaver; each step has one expected string; `score.py` counts hits. Offline: a recall corpus (218/219 mandatory,
0 incorrect of 255 offers), FAST unit suites, STANDARD (492 tests).

**3. Evidence.** Tuned replay 39 -> 69 of 72, holdouts only 1.3-1.4x. A change that restructured ranking produced
identical counts, so the measure is also insensitive.

**4. Root cause.** Confirmed: the same person writes the fix, the fixtures and the expectation. Steps are few (51-72)
and highly correlated. One run per arm, no variance estimate. "Useful" ignores rank position beyond presence, wrong
text shown, and keystrokes. No mutation testing has been run on 4.0. No comparison with DBeaver's native completion.
No real user data is available, and production SQL may not be used.

**5. Constraints.** Synthetic or public SQL only; installed runs take minutes each and share one host.

**6. Alternatives considered.** Fresh holdouts written after a fix: each is spent after one use and is still written
by the implementer.

**7. Specific question.** How should I build an evaluation that is independent and statistically meaningful? Is it
sound to mine public SQL corpora (which?) into simulated analyst sessions, replay them headlessly token by token with
a simulated accept policy, and keep a sealed split? What sample size and paired test would you require before
accepting a ranking change, and which mutation targets would show the oracle has teeth?

**8. Success criteria.** An evaluation where a deliberately degraded ranker is detected with stated confidence, run
to run variance is quantified, and a change tuned on train shows its effect size on a split never inspected.

---

## Q3. How should knowledge be represented so that it generalises?

**1. Problem.** Learning is mostly replay of whole statements. It must also transfer to a new table, a different
filter or a new combination, without over-trusting one execution.

**2. Current implementation.** Three stores behind `KnowledgeEngine`: `HistoryIndex` (statement prefixes, templates
with normalised aliases, n-grams up to length 8 with decayed counts at half-lives 2 h / 7 d / 90 d, mixed .5/.3/.2),
`SqlHistory` (line continuations, used words), `SchemaGraph` (joins and co-occurrence, in memory). Observation
weights: executed 1, manual .7, accepted .5, partial .25. `executed()` blocks the execution thread up to 500 ms until
publication, so the next request sees it.

**3. Evidence** (headless, scripted user, warm metadata, #156):

| Statement | accepted chars after 0 / 1 / 5 runs |
|---|---|
| aggregate (180 chars) | 4 / 116 / 116 |
| JSON report (254) | 5 / 144 / 144 |
| CTE with window (237) | 4 / 151 / 151 |

One execution gives everything and repetition adds nothing. Replay stops at CTE headers, `AS` aliases, function
names, several literal positions, arithmetic and `OVER (`.

**4. Root cause.** Confirmed: replay passes no functions; only some constructs are replayable; statements over 8192
characters or with an inner `;` are silently not learned; `SqlHistory` is keyed by connection only, so it crosses
schemas; join evidence is lost on restart (#166). Hypothesis: the token-level representation is too literal; clause
or AST-level fragments (select list, predicate, join, grouping) would recombine.

**5. Constraints.** Incremental, bounded, atomic persistence, no literals without opt-in, scope isolation.

**6. Alternatives considered.** Alias-normalised templates (in use, limited gain). I have not tried AST fragment
mining, tree or grammar-based language models, or prefix-tree/PPM sequence models.

**7. Specific question.** What representation would you choose: clause-level fragments keyed by (relations, clause)
with slots; a grammar-production model; PPM/Kneser-Ney over a better normalised token stream; something else? How
should evidence be scoped and backed off (schema -> connection -> global structure) without leaking identifiers
across scopes, and how should one execution be weighted against a habit?

**8. Success criteria.** Keystrokes saved on statements *similar but not identical* to executed ones; no
cross-scope identifier ever offered (adversarial test); knowledge identical after restart; bounded memory.

---

## Q4. How can unseen SQL be served better before there is history?

**1. Problem.** The remaining misses on holdouts are mostly cold: no history, a name or shape not seen.

**2. Current implementation.** Metadata names, FK joins, dialect keyword and template rules (`SqlSyntax`), function
catalogue, document words (`Familiarity`, caret -64 KB/+16 KB).

**3. Evidence.** Holdout misses include a mixed-case table sought by a lower-case fragment (#159) and a CTE's output
column after its alias. Cold-only misses in the replay: `curdate`, `INTERVAL`, `DAY`, `FROM`, `LIKE`. Several of these
were then fixed one by one, which is exactly what does not generalise.

**4. Root cause.** Hypothesis: no systematic model of "what the grammar expects here"; expectations are added case by
case in `SqlCompletionContext` (1262 lines of hand-written analysis) and `SqlSyntax`.

**5. Constraints.** Must tolerate incomplete SQL and several dialects; DBeaver provides partitioning and a semantic
model; no new heavyweight parser without a clear case.

**6. Alternatives considered.** DBeaver's semantic scope (used for aliases). Not tried: ANTLR grammar with a
candidate-collection engine (antlr4-c3 style), Calcite's advisor, a shipped prior trained on public SQL.

**7. Specific question.** Is replacing the hand-written clause analysis with grammar-driven candidate collection worth
it here, and with which grammar strategy for multi-dialect incomplete SQL? Would a small shipped n-gram prior from
public SQL help cold start, and how should it yield to local evidence?

**8. Success criteria.** Miss rate on a sealed cold corpus, per clause; latency within budget; no new invalid offers.

---

## Q5. How should metadata requests be scheduled over one slow JDBC connection?

**1. Problem.** Typing produces lookups faster than a 300 ms server answers. A running JDBC call cannot be cancelled
reliably; metadata uses effectively one connection.

**2. Current implementation.** `CompletionCache`: one worker lane per datasource, newest-first deque, 10 s queue
deadline, positive TTL adapting 2-60 min, failure TTL 10 s, speculative lookups run last; `DatasourceProfile` moves
FAST/NORMAL/SLOW/CRITICAL on the last 8 lookups (thresholds 100 ms / 500 ms / 2 s, hand-chosen). `JdbcNames` may ask
several letter-case spellings for case-keeping drivers, each a round trip. Metadata start is debounced 150 ms.

**3. Evidence.** #162: at 300 ms, the table list after `schema.` takes 3.2 s against 1.0 s in 3.3.0. Server log: the
lane is still working through lookups for the half-typed schema word (prefix, fragment, both cases, schema list) when
the schema's listing is requested. Identical exact-name lookups are later sent repeatedly. `SHOW` count fell only
23-29%.

**4. Root cause (corrected after this document was first written).** My first reading of the server log, obsolete
half-typed lookups blocking the lane, was mostly wrong. A later investigation found the main cause: a metadata-index
identity check of 7 round trips running on the same lane (`MetadataSuggestions.indexLoaded`). The repeated exact-name
lookups came from column-detail reads (`ColumnInspector`). A fix on `fix/4.0-162-slow-listing` (`51f37f7`, not merged
at the time of writing) defers the check until 10 s idle and reads a table's columns once: reported 1.08 s against
1.02 s for 3.3.0, one run on a shared host. The check still cannot be interrupted once started, so the general
question below stands: optional work competes with the caret on one connection.

**5. Constraints.** No unbounded queues or catalogue scans, no inactive polling, request count should fall, DBeaver
owns the execution context.

**6. Alternatives considered.** FIFO (worse). Newest-first (helps the queue, not the running call). Removing the
other-case request: local table search drops from 69 to 64 of 72 on StarRocks.

**7. Specific question.** What scheduling policy fits: preemption points between round trips, priority classes with
aging, request subsumption (a listing answers pending prefixes), or fetching the whole schema listing once when it is
under a size limit and answering everything locally? How would you decide that size limit per datasource, and is the
four-level profile justified compared with a simple latency estimate and a budget?

**8. Success criteria.** Time to first correct list at 300 ms / 1 s / 3 s no worse than 3.3.0 in every step; server
metadata statements per session at least halved; bounded queue under a stalled server.

---

## Q6. What should the canonical metadata index be?

**1. Problem.** #152 asks for one verified working set independent of the search string, with exact, prefix,
substring and fragment matching, and "unknown" distinct from "absent".

**2. Current implementation.** An LRU of per-query results keyed by (connection, context, catalog, schema, relation,
bucket, quoted); `known()` scans all entries linearly and filters, capped at 96 names; completeness is a flag per
entry. It is a query cache with a view over it, not an object index. Optional persisted `MetadataStore`
(PostgreSQL and StarRocks only).

**3. Evidence.** #154 and #159 were instances of a known object not being found under a different search string;
#162's repeats suggest the same. Case-keeping drivers force spelling guesses.

**4. Root cause.** Confirmed by reading: identity is the query, not the object. Hypothesis: an object index with
per-scope completeness would remove most requests.

**5. Constraints.** Catalogues may have very many tables; bounded memory; fail closed when identity is untrusted;
invalidation after DDL.

**6. Alternatives considered.** Patching the cache with "known names" reuse and listing reuse (current).

**7. Specific question.** Which structure and consistency rule would you use: per-scope sorted array plus trigram or
camel/underscore-segment index; a trie; DBeaver's own cached object model? How should partial knowledge, completeness,
staleness and case folding be modelled so that a negative answer is never invented?

**8. Success criteria.** Same recall as today with fewer requests; lookup under 5 ms at 100,000 names; property tests
that no absent-claim arises from an incomplete scope.

---

## Q7. How should recommendations arrive progressively without flicker or stale state?

**1. Problem.** Local results first, then enrichment, for the same revision, without moving the user's selection or
erasing a valid ghost.

**2. Current implementation.** `offer(context, rules)` runs all providers sequentially and ranks; metadata completion
re-runs it for the current revision; snapshots carry `revision` and `scopeEpoch`. The editor (1588 lines) still
decides when a list opens, gathers provider inputs, and gives "owned" rows (accepted remainder, values, statement
opening) exclusivity. Inline eligibility depends on *which provider* supplied a candidate.

**3. Evidence.** Known risks, not all reproduced: a refresh can clear a ghost when history replay misses its 20 ms
budget; all sequence sources share that one deadline; lists now render after a background hop. VA-139 regressed during
wiring (fixed).

**4. Root cause.** Hypothesis: "recompute everything" makes late or timed-out providers remove results.

**5. Constraints.** SWT UI thread; stable selection; Escape and Undo semantics.

**6. Alternatives considered.** The early-return cascade (removed). Not tried: per-provider cached batches merged
incrementally, anytime ranking with a "do not demote what is shown" rule.

**7. Specific question.** What invariants and state machine should govern progressive updates: when may a shown ghost
change, may rank 1 move under the cursor, how are timed-out providers carried over, and where should list-opening
policy live so the editor stops orchestrating?

**8. Success criteria.** Model-based tests over random interleavings of typing, results, timeouts and keys: no stale
revision accepted, no selection jump, no vanished still-valid ghost; installed key tests unchanged.

---

## Q8. How should context be maintained in large documents?

**1. Problem.** Statement, document, session and persistent context should be incremental, not recomputed.

**2. Current implementation.** No context object with layers. Per keystroke: a `caret ± 4096` window, statement split
and `analyzeStatement` (called from several places), one more parse per replaced length in the safety filter, and for
lists a regex word scan of up to 80 KB.

**3. Evidence.** Headless: completion P99 under 0.5 ms from 100 to 50,000 lines (so the window works for the core
path; this excludes DBeaver's partitioner, painting and JDBC). Installed: after opening a 10,000-line script the first
suggestions are missing or 0.4-2.3 s late in both 3.3.0 and 4.0 (#164). PostgreSQL partition mirror creation copies
the whole document on the UI thread.

**4. Root cause.** Not established for #164: DBeaver's parsing versus the plug-in has not been separated.
Facts from the window: declarations further than 4096 characters away are invisible.

**5. Constraints.** Eclipse `IDocument` and partitioner; edits anywhere; bounded memory.

**6. Alternatives considered.** The fixed window.

**7. Specific question.** Is an incremental statement index (updated from document events, with per-statement cached
analysis and symbols) worth its complexity over the window? What is the smallest design that lets temporary tables,
CTEs and used names from earlier statements be known without rescanning?

**8. Success criteria.** Allocation and P99 independent of document size; references beyond 4 KB resolved; #164's
cause identified by comparison with the plug-in disabled.

---

## What I would most like challenged

1. Whether a single linear score is the right frame at all (Q1).
2. Whether the five-module build-out was premature: it produced no measured quality gain, and an evaluation harness
   (Q2) should probably have come first.
3. Whether hand-written SQL analysis should be replaced rather than extended (Q4).
4. Whether the 5x target is attainable by ranking and caching, or only by new candidate sources, or not at all against
   a baseline that already succeeds on most steps. With 3.3.0 at 33/51 to 44/54 on unseen scripts, 5x fewer misses
   means about 2-4 misses.

Please answer per question with: your recommendation, the main risk, the cheapest experiment that could refute it,
and relevant established algorithms or research (with references I can check).
