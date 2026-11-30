# Contributing

Report a reproducible case with the installed bundle version, DBeaver version, Java version, OS, database and driver. Use a minimal SQL example with synthetic names and values. Remove credentials, private paths, connection identifiers and workspace data from attachments.

## Build and test

Use JDK 21. Set `DBEAVER_DIR` to the DBeaver installation directory containing `plugins` and `SQLITE_JAR` to the SQLite JDBC JAR used by the tests.

```sh
./test.sh smoke
./test.sh standard
./build.sh
python3 packaging/package.py
```

Run targeted checks for the area changed. The P2 ZIP is written to `build/`. See [QA evidence](qa/README.md) for JDBC integration, installed SWT tests and the release gate.

Open a pull request with the expected behavior, observed behavior and evidence. Follow the local delivery checklist in [AGENTS.md](AGENTS.md) when changing the installed plugin.
