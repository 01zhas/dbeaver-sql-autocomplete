# Disposable metadata index probes

This branch holds synthetic evidence for the design review. These files have no production entry point, packaging hook or dependency changes.

JDK 21, SQLite JDBC 3.49.1.0, FastUtil 8.5.16, SLF4J API 2.0.18 on the classpath. Verify the SQLite and FastUtil hashes in probe-dependencies.sha256. For the recorded Linux result use a fresh tmpfs directory, with enough space for roughly 320 MiB of databases. The probes refuse to overwrite database files. Use a different directory per run.

```bash
run=$(mktemp -d /dev/shm/metadata-research.XXXXXX)
cp="$SQLITE_JAR:$FASTUTIL_JAR:$SLF4J_API_JAR"
javac --release 21 -cp "$cp" -d "$run" MetadataIndexProbe.java
for shape in '1000 32' '10000 32' '100000 32' '1000000 32' '100000 1'; do
  read -r count scopes <<<"$shape"
  for mode in MEM BTREE FTS; do
    java -Xms64m -Xmx512m -XX:ActiveProcessorCount=2 -cp "$run:$cp" MetadataIndexProbe \
      "$mode" "$count" "$scopes" "$run/$mode-$count-$scopes.sqlite"
  done
done >"$run/results.csv"
# Dedicated copy from the above run. CRASH is expected to exit 66.
java -cp "$run:$cp" MetadataIndexProbe CRASH "$run/FTS-10000-32.sqlite"
java -cp "$run:$cp" MetadataIndexProbe RECOVER "$run/FTS-10000-32.sqlite"
python3 working_set_probe.py "$run/policy-750" >"$run/working-set.csv"
python3 working_set_probe.py "$run/policy-1500" --capacity 1500 >"$run/working-set-1500.csv"
```

Recorded on x86_64 AMD EPYC 9V74, OpenJDK 21.0.13. Query groups contain 40 warmups and 200 samples. Matches and checksums cover the first 20 displayed rows and one continuation sentinel, with deterministic lexical order. Retained Java heap is a post-GC delta, while RSS includes JVM and native allocations. SQLite sizes exclude the WAL after a truncate checkpoint. Reopen is measured on the same JVM, warm OS cache. The write/read overlap test is one synthetic transaction per run. The recovery process verifies committed vs uncommitted data after abrupt process exit on tmpfs; it does not model power failure.

The policy trace uses a virtual logical catalog of one million objects and variation in active identifiers, using SQLite for the retained records. Delay, as well as the 256-byte logical result model, is simulated. Browse result counts represent non-admission observations, not measured database traffic. The measured SQLite file includes only simplified integer records and is not a customer metadata size estimate.
