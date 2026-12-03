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
