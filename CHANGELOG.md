# Changelog

## 3.0.0 — development, not released

- Protect cropped PostgreSQL dollar-quoted strings with a background partitioner using DBeaver's SQL rules, including unfinished tags and document edits.
- Complete `LIMIT` from an unambiguous prefix after a simple SELECT or a completed literal condition in supported dialects.
- Complete `WHERE`, `GROUP BY` and `ORDER BY` from unambiguous prefixes in simple, eligible statements without requiring query history.
- Prevent MySQL `IS DISTINCT` suggestions while retaining `SELECT DISTINCT`.
- Complete PostgreSQL `IS DISTINCT FROM` and `IS NOT DISTINCT FROM` without query history.
- Complete unambiguous `IS NOT`, `IS NULL`, `IS TRUE` and `IS FALSE` prefixes without history; ambiguous prefixes remain uncompleted.
- Allow deterministic SQL keyword continuations while column metadata is loading; unverified identifiers remain suppressed.
- Preserve WHERE continuation after logical Unicode whitespace and line breaks.
- Do not force `NULL` when a user begins typing `IS NOT`; the remaining operand stays under user control.
- Complete learned aliases in the case already typed by the user, while retaining collision checks.
- Learn table aliases from explicit acceptance or repeated executed queries within their connection, dialect, catalog, schema and relation; automatic use still requires matching metadata. Ambiguous legacy alias records are not reused when a default scope is known.
- Parse alias bindings once per executed query while retaining legacy and scoped learning records.
- Update the automatic column list in place as an unquoted prefix is typed or erased; prevent stale acceptance and discard results after catalog changes.
- Show the verified function signature, current argument, return type and overload count in the parameter-information row.
- Completion lists open above the cursor when there is insufficient room below.
- Automatic and explicit completion lists use a compact six-row layout. Automatic lists hide the filter; F2 opens details, and Shift+Tab opens examples on request.
- Avoid opening the plugin's automatic column list while DBeaver's native completion session is active.
- Pass Tab and Escape to an active native completion session and clear the inline preview; Escape also cancels a pending automatic list; installed DBeaver verification remains pending.

These changes remain under development. Native completion popup coordination, broader prediction and interface work, platform verification, and the 3.0 release gates are incomplete; see [development progress](qa/3.0/PROGRESS.md).

## 2.0.0-beta.1

- Inline completion accepts the whole preview with Tab or the next SQL token with Right Arrow.
- Local history learns aliases and replays query patterns within the connection context.
- Database metadata drives object and function completions. The column popup shows the qualified name and current SQL alias.
- P2 installation, runtime behavior and performance were checked on the frozen beta archive.

See the [beta release notes](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1) and [Package I report](qa/PACKAGE-I.md) for evidence and limitations.

[Previous releases and development notes](RELEASE-NOTES.md)
