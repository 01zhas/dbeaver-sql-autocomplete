# Repository hygiene, branch governance and release asset contract — 2026-12-05

Owner orders "Repository Hygiene and Branch Governance" and "… & Release Asset Standardization" (#100, #91, #76), executed after the 3.2.5 publication. The slow-database benchmark kept running throughout; it does not use git.

## Branches before

Remote, besides `main` and `gh-pages`: 18. Open PR: #98. Local: `dev/3.0.0`, `main`, `gh-pages-pub5`, `gh-pages-pub6`, `hotfix/3.1.1`, `qa/lazy-metadata-performance`, `qa/release-2.0`, `spike/multiline-ghost`. Worktrees: 13 (11 scratch, 2 under `build/`).

| Branch | Tip | PR | Classification | Action |
|---|---|---|---|---|
| `dev/3.0.0` | `5da54d4` | #26 … #102 | active development | renamed to `develop` |
| `audit/release-3.2.0` | `6647c97` | #79 merged | ancestor of develop | deleted |
| `audit/3.2.0-verification` | `462a60e` | — | superseded: unpublished 3.2.0 audit snapshot; its 3 differing lines were replaced by #68 | tag `archive/audit/3.2.0-verification`, deleted |
| `docs/codex-engineering-handoff` | `8ca3ed4` | — | content identical on develop (`qa/3.0/CODEX-HANDOFF.md`) | tag `archive/…`, deleted |
| `docs/persistent-metadata-index` | `e5e84d0` | #90 squash-merged | all added lines on develop (ADR) | tag `archive/…`, deleted |
| `docs/product-horizon-4` | `2799aa0` | #59 merged | ancestor | deleted |
| `docs/public-product-roadmap` | `80c7ea9` | #53 merged | ancestor | deleted |
| `docs/readme-brand-polish` | `a2f8ade` | #12 merged | ancestor | deleted |
| `docs/roadmap-3.2.5` | `7392408` | #98 open | superseded (described portable DBeaver archives) | corrected section on develop, #98 closed, tag `archive/…`, deleted |
| `experiment/sql-snippets` | `6f817ff` | #47 merged | ancestor | deleted |
| `feature/offline-distribution` | `cc089e1` | #77 merged | ancestor | deleted |
| `fix/postgresql-schema-discovery` | `344f30d` | #78 merged | ancestor | deleted |
| `hotfix/3.1.1` | `894fea6` | #71, #75 merged | ancestor; tags `v3.1.1-beta.1`, `v3.1.1` | deleted |
| `qa/installed-completion-benchmark` | `e5219c4` | #48 merged | ancestor | deleted |
| `qa/lazy-metadata-performance` | `3c658ac` | #49 merged | ancestor | deleted |
| `qa/release-2.0` | `3e96abf` | #1 merged | ancestor | deleted |
| `research/persistent-metadata-probes` | `72ddba6` | — | **unique**: 7 research files existed only on this branch | restored to `qa/research/persistent-metadata/`, ADR link updated, tag `archive/…`, deleted |
| `spike/multiline-ghost` | `6614373` | #46 merged | ancestor | deleted |

Method: for every branch, ancestry against `develop` and `main`, then per file changed since the merge base whether `develop` holds the same content, and for differing files whether every line the branch added is on `develop` (squash merges and cherry-picks); then, for every branch, files it added that are absent on `develop`. All commit SHAs cited in `qa/3.0/CODEX-HANDOFF.md` and the 3.1.1 evidence are ancestors of `develop`. PR pages keep their commits; the five non-ancestor tips are kept by annotated `archive/<branch>` tags. No release tag was touched.

Worktrees: all 13 removed after checking each for uncommitted work: a linked-mode key-listener change (already on develop, `GhostTextAddIn` line 1330), two unpublished beta 5/6 update-site trials (published since), a QA version bump and a local QA merge of two develop ancestors. Local branches: only `develop` and `main` remain.

## Branches after

`main` (`e269e31`), `develop`, `gh-pages`: protected against deletion and force pushes (no required reviews or checks while Actions is unavailable, #19). Merged PR branches are deleted automatically. No temporary branch exists. Policy: [AGENTS.md](../../../AGENTS.md) "Branches and repository hygiene", mirrored in CLAUDE.md, CONTRIBUTING.md and RELEASING.md. References to `dev/3.0.0` in live instructions, handoffs, the 3.2.0 checklist command and the QA workflow now name `develop`; historical evidence keeps the old name as a record.

## Release asset contract (#100)

| Release | Assets (unchanged, immutable) |
|---|---|
| ≤ 3.1.1, 3.2.0 Beta 1 | `sql-ghost-text-<v>-p2.zip`, `SHA256SUMS.txt` (2.0.0 Beta 1 also `INSTALL.md`) |
| 3.2.5 Beta 1, Beta 2 | `-p2.zip`, `SHA256SUMS.txt`, Linux "portable DBeaver" archives (aarch64, x86_64), `portable-SHA256SUMS.txt`; description now marks the archives discontinued |
| 3.2.5 (transition) | `sql-ghost-text-3.2.5-p2.zip`, `sql-ghost-text-3.2.5-portable.zip` (identical bytes, offline), `SHA256SUMS.txt`; description restructured (Download & Install, What's New, Bug Fixes, Compatibility, Known Limitations, Verification) |
| next release on | exactly `sql-ghost-text-<v>.zip` (Standard), `sql-ghost-text-<v>-portable.zip` (Portable), `SHA256SUMS.txt` |

Implementation: `packaging/release.py` builds both from one `package.py` output. The Standard ZIP copies every entry of the Portable ZIP and adds to `content.xml` only a reference to its own channel (stable, or beta for pre-releases; HTTPS; metadata and artifacts; enabled). `release.py assets` enforces the contract (exact file set, one manifest listing exactly both ZIPs, digests, same version, byte-identical plug-in, feature and artifacts metadata, Standard references exactly its channel, Portable none). The update site is published from the Portable ZIP. Unit tests cover all of it, including a red check of the binary identity rule. No third-party P2 repository is required: the plug-in bundles commons-collections4, fastutil, jgrapht (pure Java) and SQLite JDBC 3.49.1.0 (natives for Windows x86/x86_64/arm64, macOS x86_64/arm64, Linux x86_64/aarch64/ARM/musl, FreeBSD, Android).

Verification in disposable DBeaver 26.2.4 containers (Linux aarch64):
- A Standard-profile ZIP built from the released 3.2.5 binaries installs offline (`3.2.5.v202612050555`) and registers `https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/` as an enabled repository.
- Online update through that channel: 3.1.1 (whose ZIP also registers the stable channel) → 3.2.5 by DBeaver's P2 director with the container attached to Docker's bridge network; satisfiable, 21 s; afterwards provider 6/6 and VA-01, 03, 04, 05 pass; VA-02 returned an empty list in 2 of 7 runs on such instances (#101) and passed in the others.
- The Portable ZIP: 3.2.5 offline-check (release evidence).
- v3.2.5 download links return HTTP 200; the hosted plug-in JAR equals the ZIP's (`95bf06a6…`).

Download statistics now split Standard, Portable and discontinued archives (stable and pre-release as before); the first snapshot and chart are kept.

## Remaining

- The first release under the full contract is the next one; #100 stays open until it is published and checked with `release.py assets`.
- Windows and macOS x86_64 are not verified installed (no disposable environment); macOS arm64 installed UI is on the owner's checklist.
- GitHub Actions remains blocked (#19): the publish and statistics workflows have local equivalents.
