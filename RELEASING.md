# Releasing

A release is built once, tested, attached to a GitHub release and then published to the P2 update site from those exact files. Nothing is published per commit, and a beta is never promoted to stable automatically.

## Versions

| | Tag | Release label | `Bundle-Version` in `META-INF/MANIFEST.MF` |
|---|---|---|---|
| Beta | `v3.0.0-beta.1` | `3.0.0-beta.1` | `3.0.0.v202612031830-beta1` |
| Stable | `v3.0.0` | `3.0.0` | `3.0.0.v<YYYYMMDDHHMM>` |

The manifest is the single version source; the feature, P2 metadata and file names are generated from it. The qualifier starts with `v` and the UTC build time, so every later build sorts higher in OSGi: beta 2 above beta 1, stable above every beta, and all of them above `2.0.0` and the `3.0.0.dev…` development builds. `packaging/release.py` refuses a label that does not match the manifest.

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

   This writes `build/release/3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-p2.zip`, the portable offline ZIP
   `sql-ghost-text-3.0.0-beta.1-portable.zip` (#91: the same verified bytes under the offline name) and `SHA256SUMS.txt`
   with both. Run the offline release checklist below on that exact ZIP, including the offline acceptance:

   ```bash
   qa/isolated/offline-check.sh build/release/3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-portable.zip <Bundle-Version> <last-stable-p2.zip> <last-stable-Bundle-Version>
   ```

4. Merge to `main`, tag, and create the GitHub release (pre-release for betas). Attach the P2 ZIP, the portable ZIP and `SHA256SUMS.txt`. Both ZIPs are mandatory for every stable and beta release.
5. Publish the update site from the attached files: run the **Publish update site** workflow with the tag. The workflow checks the tag, the pre-release flag, the checksum and the bundle version, adds the release, pushes `gh-pages` and verifies the hosted JAR against the ZIP. Configure required reviewers on the `release` environment for a manual approval step.

   Without GitHub Actions, run the same steps locally: download the two release assets, `shasum -a 256 -c SHA256SUMS.txt`, then

   ```bash
   python3 packaging/release.py site <gh-pages checkout> <zip> 3.0.0-beta.1
   ```

   and commit and push `gh-pages`.

6. Check **Help → Install New Software** with the channel URL in a disposable DBeaver.

Never replace a published ZIP or release directory with different bytes; fix problems with a new version.


## Offline release checklist

- [ ] Verify the ZIP checksum and that P2 resolves the feature and bundle from the archive.
- [ ] Disable networking in a disposable DBeaver environment, then verify fresh installation, a local ZIP upgrade from the last stable, uninstall/reinstall and rollback. Record the exact DBeaver and Java versions.
- [ ] Check for outbound attempts during installation. Verify runtime activation, SQL editor add-in registration and preservation of synthetic learned history and preferences.
- [ ] Build with `--offline` from the prepared cache and package without network access. Verify a missing library reports its path.
- [ ] Once connected, check that adding the desired online channel and updating still work.

## Portable offline ZIP checklist (#91)

Every stable and beta release attaches `sql-ghost-text-<label>-portable.zip`. Standalone DBeaver archives are not part
of the release procedure any more (#91 corrected scope, #94 closed); those published with 3.2.5 Beta 1 and 2 stay as they are.

- [ ] `release.py build` verified both ZIPs offline: exactly the feature, the plug-in and the two P2 metadata files;
  no repository references; artifact mappings inside the archive; no http/https/ftp location in feature.xml,
  content.xml or artifacts.xml. `SHA256SUMS.txt` lists both, with identical digests.
- [ ] `qa/isolated/offline-check.sh` passes with 0 failures on the exact portable ZIP in disposable DBeaver instances
  with the Internet blocked and every public host routed to a tarpit that never answers: fresh install from the
  local ZIP only, exact version, OSGi activation and editor add-in, completion against the synthetic database,
  restart, uninstall/reinstall with preferences and learned history kept, rollback to the last stable, in-place upgrade
  from it, and no Internet host contacted beyond those stock DBeaver contacts itself (the control phase).
- [ ] Record start-up and installation times from that run next to the normal ones; a hang shows up as a timeout.
