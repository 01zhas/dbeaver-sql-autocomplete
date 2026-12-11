# Decisions

- Reuse DBeaver and JFace/SWT components; do not introduce a full SQL parser or external inference.
- Unknown cropped PostgreSQL dollar-string state abstains until background partitioning resolves it.
- Native automatic completion suppresses the plugin's second automatic list. The key policy passes Tab to an active native session and clears the ghost preview; installed DBeaver verification remains open.
- The owner permits skipping intermediate DBeaver installation and P2 packaging. Final RC gates are unchanged.
- FAST uses a verified current production build and selected tests; STANDARD also runs the SWT/JFace fixture. Rebuild production after changes before reusing `QA_JAR` or `QA_CLASSES`.
- Owner, 2026-12-03: publish `3.0.0-beta.1` before the remaining expensive acceptance; stable acceptance gates are unchanged. Beta Bundle-Version `3.0.0.beta1` (asset `sql-ghost-text-3.0.0-beta.1-p2.zip`). OSGi compares qualifiers as strings and an empty qualifier sorts first, so the stable bundle must use a qualifier after `beta1` (for example `3.0.0.release`), and `3.0.0.dev…` development builds must be uninstalled before the beta is installed.
- README visuals for the beta are labeled SVG illustrations: no real 3.0 capture exists from a disposable DBeaver environment, and the owner's DBeaver is not used for captures.


## 2026-12-03 — Release versions and distribution

Supersedes the `3.0.0.beta1` qualifier: versions are `3.0.0.vYYYYMMDDHHMM-betaN` for betas and `3.0.0.vYYYYMMDDHHMM` for stable (UTC build time), so betas increase, stable sorts above betas, and `v` sorts above the `dev` development builds. Primary distribution is a P2 update site on GitHub Pages with immutable per-release directories and beta/stable composite channels; the ZIP stays for offline install and rollback. Real recordings from a disposable DBeaver replace the labeled illustrations.

## 2026-12-04 — Gate 10 length criterion (owner decision, issue #23)

The owner replaced the gate 10 criterion "+50% warm suggestion length over 2.0". On the frozen public-v1 corpus 2.0 already offers about 95% of the expected text on the positions it covers, so the ceiling is +9.9% and +50% is infeasible. The frozen corpus (public-v1 and public-v1-extended) stays unchanged for historical comparison and keeps being reported. Nothing is lowered to match a measured result: the criteria below were fixed **before** the new corpus was built or evaluated.

**New evaluation corpus `analytical-v1`** (separate, synthetic, public, not a sealed holdout): longer analytical SQL — multi-table joins, CTEs, window functions, CASE, GROUP BY/HAVING, ORDER BY/LIMIT, multiline formatting — with typing positions at clause and identifier boundaries whose expected continuation is the rest of the observed statement (the ceiling), plus positions where history does not apply verbatim (changed filters, another alias, a sibling table) and forbidden positions (comments, strings, unknown relations, unbound qualifiers). Same harness rules as public-v1: 140/30/30 family split, open-test split reported, 20 ms engine budget, executions 0, 1, 2, 3, 5, 10, frozen 2.0 JAR (`24bad034…6d8c`) and the candidate on the same machine and JVM.

**Metrics** (per execution count, cold = 0, warm = 1 and 2): useful coverage (correct / eligible), precision (correct / offers), offers at forbidden positions, hallucinated identifiers (identifier tokens in an offer that are neither in the family's metadata, its history nor SQL keywords), suggestion length on correct offers (characters), useful accepted tokens, keystroke savings S = correct characters / expected characters (S = 1 is the corpus ceiling), remaining distance to the ceiling 1 − S, and shared / newly covered / lost positions against 2.0.

**Acceptance for gate 10 (all must hold on analytical-v1, open-test, cold and warm):**
1. Precision ≥ 0.99 and not below 2.0's.
2. 0 hallucinated identifiers; golden runner keeps 0 hallucinating scenarios and 0 incorrect offers.
3. No regression: 0 lost positions, and on shared positions the candidate's correct characters ≥ 2.0's.
4. Safe abstention: 0 offers at forbidden positions.
5. Useful coverage not below 2.0 (cold and warm).
6. Ceiling-aware length: warm gap closure G = (S₃ − S₂) / (1 − S₂) ≥ 0.25 — the candidate removes at least a quarter of 2.0's remaining distance to the ceiling. Mean correct length and useful tokens are reported alongside.

Rationale: criteria 1–5 preserve semantic precision, zero hallucination, no regression, safe abstention and useful coverage (owner's list). Criterion 6 replaces an absolute +50% with progress measured against what is attainable on the corpus, so it can neither be met by a saturated corpus nor made trivially reachable; 25% of the remaining gap is a material improvement that history replay alone (which reproduces 2.0) cannot reach. If the candidate fails, gate 10 stays FAIL and the shortfall is reported, not re-thresholded.

## 2026-12-04 — Code signing and disposable GUI testing (owner decisions)

- **Signing (#20):** no certificate purchase or paid signing infrastructure. Unsigned beta artifacts are acceptable with transparent installation instructions (the Trust Artifacts prompt is documented) and SHA-256 verification of the release ZIP. #20 closes once the offline Archive install and update-site registration checks are done in a disposable DBeaver.
- **Disposable GUI testing:** automated and interactive GUI tests are authorized in a completely isolated disposable DBeaver installation (own application copy, own `-data` workspace, own configuration, synthetic databases). The prohibition covers only the owner's personal DBeaver installation, workspace and databases. Installed-editor acceptance checks are performed by the agent, not delegated to the owner. When Docker is unavailable the blocker is recorded and other work continues.

## 2026-12-04 — Owner acceptance and stable release authorization (3.0.0)

The owner stated: "I have manually tested the acceptance candidate and accept it as the final release," and explicitly authorized preparing and publishing SQL Ghost Text 3.0.0 as a stable release.

- **Accepted candidate:** `3.0.0.v202612041500-accept1`, built from `da78c50`, ZIP SHA-256 `5f329cd3…323f`, session [MANUAL-ACCEPTANCE.md](MANUAL-ACCEPTANCE.md). The owner gave an overall acceptance. Individual MA-xx result lines were not returned, and none is recorded as passed on the owner's behalf.
- **Scope of the approval:** in the owner's words, the acceptance "is an explicit product release approval, not evidence that every remaining technical gate has passed." Failed, blocked and unrun criteria stay listed in ACCEPTANCE-MATRIX.md, the release notes and GitHub Issues. No criterion or threshold was changed.
- **Release contents:** the stable release keeps the accepted production code unchanged. Only the version and documentation change. There are no new features and no refactoring. The experimental features stay opt-in: multiline Ghost Text (`-Dsqlghost.spike.multiline=true`, #44) and the import-only SQL templates (#28).
- **Version:** `3.0.0.v202612040808`, the UTC build time with no suffix, per the 2026-12-03 version decision. It sorts above every published beta. The unpublished candidate was stamped `v202612041500-accept1` with a non-UTC time and sorts above it. That candidate existed only in disposable acceptance copies, and INSTALL.md says to uninstall it first.
- **Publication blockers checked:** no open issue presents a critical correctness, security, data-loss or installation risk.
  - Beta 6 history and preferences carry over: history files are byte-identical in both directions, and the preference keys are unchanged.
  - Suggested SQL is never executed.
  - #43 R2 (an occasional wrong sibling column after three or more executions) is a suggestion-quality limitation; the user must accept it before anything is inserted.
  - #24 is an upstream DBeaver memory retention.
  - #17 was never reproduced.
- **Remaining work:** non-blocking improvements move to the post-3.0.0 backlog (GitHub milestone `post-3.0.0`). GitHub billing (#19) stays deferred, and signing stays unpaid (#20).

## #44 WIP: multiline preview at end of document

The experimental JVM property `sqlghost.spike.multiline=true` allows validated
history replay across the recorded line boundary. Default replay keeps #42 behavior.
The existing paint listener draws only in visible space at the end of the document
when word wrap is off. The text remains unchanged until the existing acceptance path
performs a compound edit. This stage has no layout reservation or stored indentation.

JFace line-header mining can reserve editor layout space, but needs ownership of the
mining lifecycle and coordination with installed providers. SWT's direct
`setLineVerticalIndent` is unsuitable as a drop-in: the host can supply a
`LineGetStyle` listener and StyledText does not expose existing indent through
`getLineVerticalIndent` in that case. DBeaver exposes
`SQLSuggestionTextPainter`; its interaction with multiline layout still needs
verification. Next validate a mining-based reservation on the actual SQL viewer.

The second prototype reserves space above the next widget line with SWT's
vertical indent when the host exposes the indent API. It verifies the measured
geometry before painting and restores the original indent before text edits,
when scrolling, or when the preview is cleared. The focused SWT test confirmed
downstream text moved and was restored without a document edit. Word wrap and
host-managed line styles retain the single-line fallback. The prototype now
retains bounded horizontal indentation and masks literals in persisted history.
Full editor verification, viewport edge cases and measurement are still pending.

## 2026-12-04 — Owner acceptance of 3.0.1 Beta 1

The owner accepted the published pre-release `3.0.1.v202612041014-beta1` (`v3.0.1-beta.1`, ZIP SHA-256 `219a7c7c…6f2b`) as a whole and asked to prepare the stable 3.0.1 release if no critical correctness, security, installation or data-loss blocker exists. The individual MB-01..MB-05 results in [MANUAL-ACCEPTANCE-3.0.1.md](MANUAL-ACCEPTANCE-3.0.1.md) were not returned and are not recorded as passed; in particular the CT-138 memory checkpoints (MB-04, #24) remain unmeasured. #43 and #17 are closed against their acceptance criteria; #7 stays open for installed F2 timings, editor/datasource switching and the delayed Shift+Tab path on a real driver; #24 stays open. Publishing the stable 3.0.1 needs the owner's explicit approval of that publication.

## 2026-12-04 — Stable 3.0.1 publication authorized

The owner explicitly authorized publishing stable 3.0.1 from the exact verified artifact (`d244bebc…7201`, tree `6aca424`), without 3.1.0 changes, with channel separation, version ordering, upgrade and checksum verification. The owner also set conditions for #50 (extended literal replay): verify learning disabled and cleared history, scope and column isolation, sensitive exclusions, conflicting and stale values, quoting, right context, changed operators, persistence; keep it experimental if it changes the literal-abstention contract; report value-learning results separately from the frozen analytical baseline.

## 2026-12-04 — 3.1.0: value replay on by default, CT-044 revised, stable publication authorized

The owner authorized: (1) #50 literal replay on by default in the standard build, with a Preferences option to turn it off and all privacy, validation, scope and learned-value restrictions kept; implemented as preference `replayLearnedValues` (default on, effective only while value learning is on), replacing the JVM flag. (2) Finishing #64 with a CT-044 revision: exact and template replay follow the most recent statement only while its continuation holds at least 65% (the #43 threshold) of the decayed weight of the matching statements; they stop before a contested token, and older statements stand in only on the same path. Golden HIS-003 and HIS-015 changed from MUST (recent minority) to MUST_NOT; mandatory recall denominators change from 221 to 219 accordingly. (3) Publishing stable 3.1.0 once the release requirements are met, without another routine approval. Gate 10 is not lowered.

## 2026-12-07 — Owner acceptance of historical limitations; milestone closure (#121)

The owner explicitly accepted the documented historical limitations and waived further historical owner-side acceptance sessions. These are accepted limitations or waivers, **not passed original gates**:

- **#23 Gate 10:** original criterion 6 was warm gap closure G ≥ 0.25 on analytical-v1; achieved G = 0.135 (displayed S 0.1842, multiline on; 0.088 with it off). The owner accepted the achieved value and retired the original G ≥ 0.25 obligation. Closed as an accepted limitation. No further multiline research.
- **#24:** editor retention reproduces in stock DBeaver without the plug-in (SQLEditor 1 to 21 after 20 open/close cycles; plug-in objects about 139 KB). Closed as upstream.
- **#72:** P2 installations that store the JAR in DBeaver's OSGi cache lose it on `-clean` (DBeaver's own profile cache path). Existing warning, portable distribution and the INSTALL.md recovery procedure accepted; no self-healing. Closed as an accepted upstream limitation.
- **StarRocks:** the current benchmark coverage is accepted. StarRocks latency and request results are unavailable (#104: driver class-load cause fixed, probe still gets no proposals) and are disclosed as unavailable, never estimated.
- **Historical manual acceptance:** the owner's checklists for historical versions (MANUAL-ACCEPTANCE-3.2.0, 3.2.5 and earlier) are waived. Existing automated and installed (isolated) evidence is used; scenarios without it are listed as unverified in the closing comment of each issue.
- **Sequencing:** the verified beta is published when the mandatory release gates pass; issues close after publication, with commit, evidence and release references.

## 2026-12-07 — 3.3.0 stable publication ordered without Codex acceptance on the final SHA (one-time exception)

The owner ordered the immediate publication of stable 3.3.0 and accepted the residual risk of checks that did not run. This is a **one-time owner decision for 3.3.0**, not a change of the permanent gates (merge-gate.sh, Codex review, nightly gates stay as they are for later releases).

- Codex review was not obtained for the final candidate `1868cef` (Codex code-review quota exhausted, bot comment on PR #122 at 2026-12-07T00:07Z; last Codex review commit `4fa0de9`). PR #122 therefore merges by `gh pr merge` under this decision instead of `merge-gate.sh`; 13 review threads stay unresolved with fix replies (#128).
- The final-SHA nightly and the benchmark rerun on the frozen candidate were cancelled (#129); the last complete nightly is on `628cb52`, the benchmark on pre-d066030 artifacts.
- Installed-DBeaver desktop acceptance was not run (#133).
- Hard stops that were checked and absent: no confirmed critical defect, no data-loss risk, install/upgrade verified by the three-OS smoke on `1868cef`.
- Follow-ups: #128 #129 #130 #131 #132 #133 (and #127 fixed in `1868cef`).


## 2026-12-11 — 4.0.0 stable without Codex acceptance (one-time exception)

Asked explicitly, the owner granted a **one-time exception for 4.0.0 only**: merge the 4.0 work (PR #171) into `develop` and `main` without Codex's independent review (#128) and publish it to the stable update channel. It does not change the permanent gates and does not carry to later releases. The owner also chose: full release checks before publishing (mutation, soak, memory, performance), and PR #198 left out of 4.0.0.

The 4.0.0 merges (PR #171 into `develop`, then `develop` into `main`) are performed by the owner: `qa/agents/claude-guard.sh` blocks Claude from merging outside `merge-gate.sh`, and it was not changed or worked around.

## 2026-12-11 — 4.0.1 stable with the beta.6.1 changes

The owner asked to add the 4.0.0-beta.6.1 changes and release again. Codex reviewed PR #198 at head 4aa4fb3 with no major issues; the integration with 4.0.0 and the version commit have no independent review. The owner performs both merges. 4.0.1 does not repeat the mutation, soak, memory and performance runs of 4.0.0.
