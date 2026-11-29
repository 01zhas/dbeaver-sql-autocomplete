# Package H — final defects and release readiness

Baseline `6971bd46f23f0c13d4f8094cd077f71e8025aa53`.

## 015B · Alias work in progress

The original worktree patch is archived at `build/qa-evidence/package-h/alias-wip.patch` with SHA-256 `1931a2331249e66205c59c7808e7f58a8b45b0f319a957ed05ade068640e6ba0`. It matches the Package G backup.

The `GhostTextAddIn` hunk compares a quoted catalog case-insensitively. Quoted catalogs can differ by case, so this relaxes scope validation without a reproduced defect. The `HistoryIndex` hunks collect separate alias weights and add an unused `preferredAlias()` method. The runtime still uses `SqlHistory.learnedAliases()`. The extra map would accumulate alias entries independently of history eviction. Both hunks stay outside the tested candidate.
