# Claude Code project instructions

Read [AGENTS.md](AGENTS.md) as the authoritative project instructions; the owner's explicit instructions override them. Start each session with [CURRENT.md](qa/3.0/CURRENT.md), [QUEUE.md](qa/3.0/QUEUE.md) and the active section of [HANDOFF.md](qa/3.0/HANDOFF.md). Load other documentation and code only when needed. Keep CURRENT within 50 lines; detailed evidence belongs in PROGRESS.

Apply Resource-Efficient Development: FAST after individual changes, STANDARD after a functional package, and the complete RELEASE gates before an RC. Use the production JAR/classes and the existing lightweight SWT/JFace editor during ordinary development; it is not an installed-DBeaver test. The owner's temporary exception skips intermediate P2 packaging and local installation, not final integration, rollback, OSGi, JDBC, performance, mutation or soak gates.

Use RTK explicitly for supported high-output commands where installed; verify hooks rather than assuming Codex hooks apply to Claude Code. Preserve errors and exit status; retain full logs outside model context. Reuse dependencies and current verified artifacts, never a stale production JAR. See [RTK.md](RTK.md), [.agents/skills/SOURCES.md](.agents/skills/SOURCES.md), and the skills named in AGENTS.md. Do not reinstall tooling without need.

Use existing DBeaver, Eclipse, JFace, SWT and project APIs; avoid new frameworks, redundant wrappers, LLMs and external inference. Preserve semantic validation, privacy, responsiveness, user data, frozen baselines and release evidence. Do not force-close DBeaver with potentially unsaved work. Commit and push checkpoints to `dev/3.0.0`; do not merge, publish a release, change the license or perform destructive operations without the owner's explicit approval.
