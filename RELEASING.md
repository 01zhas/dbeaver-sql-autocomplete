# Releasing

A release is built once, tested, attached to a GitHub release and then published to the P2 update site from those exact files. Nothing is published per commit, and a beta is never promoted to stable automatically.

## Versions

| | Tag | Release label | `Bundle-Version` in `META-INF/MANIFEST.MF` |
|---|---|---|---|
| Beta | `v3.0.0-beta.1` | `3.0.0-beta.1` | `3.0.0.v202612031830-beta1` |
| Stable | `v3.0.0` | `3.0.0` | `3.0.0.v<YYYYMMDDHHMM>` |

The manifest is the single version source; the feature, P2 metadata and file names are generated from it. The qualifier starts with `v` and the UTC build time, so every later build sorts higher in OSGi: beta 2 above beta 1, stable above every beta, and all of them above `2.0.0` and the `3.0.0.dev…` development builds. `packaging/release.py` refuses a label that does not match the manifest.

## Branches

Releases are prepared on `develop` and stable releases are squash-merged to `main`; tags and GitHub Releases are the version history. There are no release or hotfix branches: a hotfix is a `fix/<issue>-…` branch from `main` merged back through `develop`. `gh-pages` carries the update sites and download statistics. Branch policy: [AGENTS.md](AGENTS.md) "Branches and repository hygiene".

## Update site

`gh-pages` holds `update/releases/<label>/` (one immutable P2 repository per release) and two composite channels:

- `update/beta/` lists every release;
- `update/stable/` lists stable releases only.

`release.py site` refuses to change a published release directory. New ZIPs contain only local repository metadata. The same ZIP is used for the hosted repository. Users add the desired channel and update through **Installed Software → Update…**; DBeaver's **Check for Updates** checks only DBeaver itself.

## Offline build

Prepare Java 21 (JDK), Python 3, a compatible DBeaver plug-ins directory and the locked libraries while online. The existing dependency cache at `build/dependencies/` can be copied to a disconnected checkout. Keep `packaging/dependencies.lock` with that checkout.

```bash
bash packaging/fetch-dependencies.sh
```

After disconnecting, use `DBEAVER_DIR=/path/to/dbeaver ./build.sh --offline`. Missing or incorrect cached libraries fail the build. Package locally with `python3 packaging/release.py build LABEL`, using the label that matches the manifest.

## Procedure

1. Set `Bundle-Version` (current UTC time) and update `CHANGELOG.md` and `RELEASE-NOTES.md`.
2. Build and test the exact commit:

   ```bash
   ./build.sh
   ```

   ```bash
   ./test.sh standard
   ```

3. Package and checksum:

   ```bash
   python3 packaging/release.py build 3.0.0-beta.1
   ```

<<<<<<< HEAD
   This writes `build/release/3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-p2.zip`, the portable offline ZIP
   `sql-ghost-text-3.0.0-beta.1-portable.zip` (#91: the same verified bytes under the offline name) and `SHA256SUMS.txt`
   with both. Run the offline release checklist below on that exact ZIP, including the offline acceptance:
=======
   This writes the release asset contract (#100) to `build/release/3.0.0-beta.1/` and checks it
   (`release.py assets`): the **Standard** ZIP `sql-ghost-text-3.0.0-beta.1.zip` (the P2 repository plus a reference
   to its own channel: beta for pre-releases, stable otherwise), the **Portable** ZIP
   `sql-ghost-text-3.0.0-beta.1-portable.zip` (#76 #91: no references, no URLs) and one `SHA256SUMS.txt` with both.
   Both ZIPs carry byte-identical plug-in, feature and artifact files from one `package.py` run; only `content.xml`
   differs. Run the offline release checklist below on the exact Portable ZIP, including the offline acceptance:
>>>>>>> work

   ```bash
   qa/isolated/offline-check.sh build/release/3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-portable.zip <Bundle-Version> <last-stable-p2.zip> <last-stable-Bundle-Version>
   ```

<<<<<<< HEAD
4. Merge to `main`, tag, and create the GitHub release (pre-release for betas). Attach the P2 ZIP, the portable ZIP and `SHA256SUMS.txt`. Both ZIPs are mandatory for every stable and beta release.
=======
4. Merge `develop` to `main` (squash PR passed through `qa/agents/merge-gate.sh <pr> --merge` after Codex's release audit,
   [qa/agents/CODEX.md](qa/agents/CODEX.md); a beta may also be released from `develop`'s tip), tag, and create the GitHub
   release (pre-release for betas) with exactly the three files of step 3, nothing else (no portable DBeaver archives,
   dependency JARs, extra checksum files or QA artifacts; GitHub adds the source archives itself). Write the description
   from [packaging/release-description.md](packaging/release-description.md): Download & Install, What's New, Bug
   Fixes, Compatibility, Known Limitations, Verification. Then check the published assets and links:

   ```bash
   gh release download v3.0.0-beta.1 -D /tmp/check && python3 packaging/release.py assets /tmp/check 3.0.0-beta.1
   ```
>>>>>>> work
5. Publish the update site from the attached files: run the **Publish update site** workflow with the tag. The workflow checks the tag, the pre-release flag, the checksum and the bundle version, adds the release, pushes `gh-pages` and verifies the hosted JAR against the ZIP. Configure required reviewers on the `release` environment for a manual approval step.

   Without GitHub Actions, run the same steps locally: download the release assets, check them with
   `release.py assets`, then publish the **Portable** ZIP (the hosted repository carries no references; the channels
   are its composites):

   ```bash
   python3 packaging/release.py site <gh-pages checkout> sql-ghost-text-3.0.0-beta.1-portable.zip 3.0.0-beta.1
   ```

   commit and push `gh-pages`, and compare the hosted plug-in JAR with the one in the ZIP.

6. Check **Help → Install New Software** with the channel URL in a disposable DBeaver, and that installing the
   Standard ZIP adds that channel.
7. Take a download-statistics snapshot (`packaging/update-download-stats.sh`, or the **Download statistics** workflow).

Never replace a published ZIP or release directory with different bytes; fix problems with a new version.


## Offline release checklist

- [ ] Verify the ZIP checksum and that P2 resolves the feature and bundle from the archive.
- [ ] Disable networking in a disposable DBeaver environment, then verify fresh installation, a local ZIP upgrade from the last stable, uninstall/reinstall and rollback. Record the exact DBeaver and Java versions.
- [ ] Check for outbound attempts during installation. Verify runtime activation, SQL editor add-in registration and preservation of synthetic learned history and preferences.
- [ ] Build with `--offline` from the prepared cache and package without network access. Verify a missing library reports its path.
- [ ] Once connected, check that adding the desired online channel and updating still work.

<<<<<<< HEAD
## Portable offline ZIP checklist (#91)

Every stable and beta release attaches `sql-ghost-text-<label>-portable.zip`. Standalone DBeaver archives are not part
of the release procedure any more (#91 corrected scope, #94 closed); those published with 3.2.5 Beta 1 and 2 stay as they are.

- [ ] `release.py build` verified both ZIPs offline: exactly the feature, the plug-in and the two P2 metadata files;
  no repository references; artifact mappings inside the archive; no http/https/ftp location in feature.xml,
  content.xml or artifacts.xml. `SHA256SUMS.txt` lists both, with identical digests.
=======
## Release asset contract and distribution checklist (#76, #91, #100)

Every stable and beta release attaches exactly `sql-ghost-text-<label>.zip` (Standard), `sql-ghost-text-<label>-portable.zip`
(Portable) and `SHA256SUMS.txt`. No standalone DBeaver distributions, OS-specific archives, dependency JARs, duplicate
checksum manifests or QA artifacts. Published assets are immutable. Transition: 3.2.5 and earlier keep their published
names (`-p2.zip`; 3.2.5 also `-portable.zip`, identical bytes; Beta 1 and 2 also Linux "portable DBeaver" archives).

- [ ] `release.py build`/`assets` passed: each ZIP has exactly the feature, the plug-in and the two P2 metadata files;
  artifact mappings inside the archive; no http/https/ftp location in feature.xml or artifacts.xml; the Portable
  content.xml has no references or URLs; the Standard content.xml references exactly its own channel (HTTPS, metadata
  and artifacts, enabled); both carry the same version and byte-identical plug-in, feature and artifacts metadata;
  `SHA256SUMS.txt` lists exactly both.
- [ ] In a disposable DBeaver, installing the Standard ZIP adds its channel, and **Update…** from that channel works
  (needs network access in the test container).
>>>>>>> work
- [ ] `qa/isolated/offline-check.sh` passes with 0 failures on the exact portable ZIP in disposable DBeaver instances
  with the Internet blocked and every public host routed to a tarpit that never answers: fresh install from the
  local ZIP only, exact version, OSGi activation and editor add-in, completion against the synthetic database,
  restart, uninstall/reinstall with preferences and learned history kept, rollback to the last stable, in-place upgrade
  from it, and no Internet host contacted beyond those stock DBeaver contacts itself (the control phase).
- [ ] Record start-up and installation times from that run next to the normal ones; a hang shows up as a timeout.
