# Live stand: slow network, several databases, real DBeaver

Reproduces what a user with several StarRocks databases, many tables and a slow network sees: a new script, a restart,
a second database, columns after an alias, and typing letter by letter. Used to find and then guard the causes of slow
suggestions and a forgotten cache (design and measurements: `qa/architecture/metadata-cache-design.md`).

Two layers of automatic tests:

| layer | where | runs | what it guards |
|---|---|---|---|
| model, no server | `tests/dev/sqlghost/MetadataEngineTest` (`wholeListing`, `bigSchemaTyping`, `slowNetworkSessions`, `failedRefreshKeepsList`), `GrammarFactTest.oneDumpForEveryBucket` | `./test.sh fast` and the `regression` check of every PR | request counts and answer times with a simulated 200 ms network: typing, new script, two databases, USE/SET/DDL rules, restart |
| live stand | `qa/stand/scenarios.sh` | by hand or nightly, not per PR (about 15 minutes, needs Docker and a display) | the same in a real DBeaver with the plug-in jar against StarRocks 3.3 behind a delay proxy |

## Set-up (once)

Needs Docker, Xvfb, openbox, xdotool, ImageMagick (`import`), Python 3 with Pillow, a JDK (`javac`, `jar`) and an unpacked
DBeaver CE (Linux tar.gz). `RIG` is the working folder (default `/tmp/sqlghost-stand`).

```bash
export RIG=/tmp/sqlghost-stand; mkdir -p $RIG
tar -xzf dbeaver-ce-<version>-linux-x86_64.tar.gz -C $RIG     # gives $RIG/dbeaver with plugins/
qa/stand/build-wrapper.sh          # StarRocks driver stand-in (the real one is not on Maven Central, #104)
qa/stand/up.sh                     # StarRocks container + data: acc 1500 tables, sales/dwh/ods 800 each
Xvfb :99 -screen 0 1600x1000x24 & DISPLAY=:99 openbox &
python3 qa/stand/delayproxy.py 300 &   # 300 ms each way (round trip 600 ms), port 3309 -> 9030
```

## Run

```bash
./build.sh && qa/stand/scenarios.sh build/sql-ghost-text-experimental.jar
```

Prints PASS/FAIL per threshold and exits 1 on a miss. Thresholds are for the 600 ms round trip and can be overridden
(`T_NEW_SCRIPT`, `T_RESTART`, `T_CROSS`, `T_COLUMNS`, `T_KEY_P95`, ...). The session logs
(`$RIG/session_*.log`) hold the plug-in's `SQL Ghost latency` and `SQL Ghost cache` lines (`-Dsqlghost.slowMs=0` logs
every request).

## Limits

- The wrapper is not the real StarRocks driver: how the real one reports catalogs and schemas was not verified. Two of the
  first "slow" results were the wrapper's own faults (a call without a schema walked every database; schemas reported as
  unsupported), so keep it consistent with the real driver when that is known.
- Linux and Xvfb, not Windows. The popup is detected by pixel colour, so a column list can show `None` for "first list"
  while the stable time is still valid.
- The editor's own connection (separate connection per editor) opens first and the plug-in is not called before: typing
  at once after opening a script waits for it (about 9 s at 600 ms), this is DBeaver, not the plug-in.
