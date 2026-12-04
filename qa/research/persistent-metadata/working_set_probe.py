"""Deterministic policy simulation. RTTs and bytes are inputs, not wire measurements."""
import argparse
from collections import Counter, deque
import csv
from pathlib import Path
import random
import sqlite3
import sys


CATALOG = 1_000_000
CAP = 750
DAILY = 24 * 60 * 60
REFRESH_LIMIT = 12
BYTES_PER_REPLY = 256
CONNECTIONS = 1


class Workspace:
    def __init__(self, path, policy, active_size):
        self.path, self.policy, self.active_size = path, policy, active_size
        self.stats = Counter()
        self.pending = None
        self.recent = deque()
        self.backoff_until = 0
        self.failures = 0
        self.max_pending = 0
        self.peak_requests_60s = 0
        self.open()

    def open(self):
        self.db = sqlite3.connect(self.path)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("""CREATE TABLE IF NOT EXISTS work(
            id INTEGER PRIMARY KEY, version INTEGER NOT NULL, checked INTEGER NOT NULL,
            used INTEGER NOT NULL, score INTEGER NOT NULL
        )""")

    def finish(self, now):
        if self.pending is None or self.pending[0] > now:
            return
        done, ident, admit, version, timeout = self.pending
        self.pending = None
        if timeout:
            self.failures += 1
            self.backoff_until = done + min(300, 10 * 2 ** min(self.failures - 1, 5))
            self.stats["timeout"] += 1
            return
        self.failures = 0
        self.stats["sim_payload"] += BYTES_PER_REPLY
        if admit:
            self.db.execute("""INSERT INTO work VALUES(?,?,?,?,1)
                ON CONFLICT(id) DO UPDATE SET version=excluded.version,
                checked=excluded.checked, used=excluded.used, score=min(score+1,16)
                """, (ident, version, done, done))
            age = "used" if self.policy == "lru" else (
                "max(0, score - CAST((? - used) / 3600 AS INTEGER)) ASC, used"
            )
            count = self.db.execute("SELECT count(*) FROM work").fetchone()[0] - CAP
            if count > 0:
                values = (count,) if self.policy == "lru" else (done, count)
                self.db.execute(f"DELETE FROM work WHERE id IN (SELECT id FROM work ORDER BY {age} LIMIT ?)", values)

    def visit(self, now, ident, signal, delay_ms, version=1):
        self.finish(now)
        if signal == "browse":
            self.stats["search_only_candidates"] += 64
            return
        self.stats["eligible"] += 1
        row = self.db.execute("SELECT version,checked,used,score FROM work WHERE id=?", (ident,)).fetchone()
        if row:
            self.stats["local_hit"] += 1
            old, checked, used, score = row
            ttl = 900 if score < 4 else 3600
            if now - checked < ttl:
                if old == version:
                    self.stats["fresh_hit"] += 1
                else:
                    self.stats["undetected_drift"] += 1
                    self.stats["provisional_hit"] += 1
                self.db.execute("UPDATE work SET used=?,score=min(score+1,16) WHERE id=?", (now, ident))
                return
            self.stats["provisional_hit"] += 1
            if old != version:
                self.stats["changed_provisional"] += 1
        while self.recent and self.recent[0] <= now - 60:
            self.recent.popleft()
        if self.pending:
            self.stats["busy_or_coalesced"] += 1
        elif len(self.recent) >= REFRESH_LIMIT or now < self.backoff_until:
            self.stats["budget_or_backoff"] += 1
        else:
            timeout = delay_ms > 2000
            self.recent.append(now)
            self.stats["requests"] += 1
            self.pending = (now + min(delay_ms, 2000) / 1000, ident, signal == "used", version, timeout)
            self.peak_requests_60s = max(self.peak_requests_60s, len(self.recent))
            self.max_pending = max(self.max_pending, 1)

    def phase(self, label, now, relevant):
        self.finish(now)
        self.db.commit()
        self.db.execute("PRAGMA wal_checkpoint(TRUNCATE)")
        rows = [r[0] for r in self.db.execute("SELECT id FROM work")]
        budget_ok = len(rows) <= CAP and self.peak_requests_60s <= REFRESH_LIMIT and self.max_pending <= CONNECTIONS
        if not budget_ok:
            raise AssertionError("quota violated")
        stats = self.stats
        self.stats = Counter()
        return dict(policy=self.policy, active_size=self.active_size, phase=label, indexed=len(rows),
                    active_indexed=sum(i in relevant for i in rows), sqlite_file_bytes=self.path.stat().st_size,
                    max_req_60s=self.peak_requests_60s, max_inflight=self.max_pending, **{
                        k: stats[k] for k in ("eligible", "local_hit", "fresh_hit", "provisional_hit",
                            "changed_provisional", "undetected_drift", "search_only_candidates", "requests", "sim_payload",
                            "timeout", "budget_or_backoff")
                    })

    def restart(self):
        self.db.commit()
        self.db.close()
        self.open()


def trial(path, policy, active_size):
    rng = random.Random(731)
    w = Workspace(path, policy, active_size)
    now = 0
    first = list(range(active_size))
    second = list(range(700_000, 700_000 + active_size))
    try:
        changed = set()
        for label, active, count, delay in [
            ("learn", first, 8000, 120),
            ("restart", first, 2000, 120),
            ("habits_change", second, 10000, 300),
            ("slow", second, 1200, 5000),
        ]:
            if label == "restart":
                changed.update(first[:active_size // 20])
                w.restart()
            for index in range(count):
                now += 4
                choice = rng.random()
                browse = choice < 0.15
                ident = rng.randrange(100_000, 600_000) if browse else active[rng.randrange(active_size)]
                # External DDL changes the oracle, but does not cause a refresh before TTL.
                revision = 2 if ident in changed else 1
                w.visit(now, ident, "browse" if browse else "used", delay, revision)
            yield w.phase(label, now + 2, set(active))
        now += 31 * DAILY
        w.restart()
        # Maintenance is local and does not contact an idle datasource.
        w.db.execute("DELETE FROM work WHERE used < ?", (now - 30 * DAILY,))
        yield w.phase("31_days_idle", now, set(second))
    finally:
        w.db.close()


def main():
    global CAP
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("--capacity", type=int, default=CAP)
    args = parser.parse_args()
    CAP = args.capacity
    args.directory.mkdir(exist_ok=True)
    writer = None
    for active_size in (100, 500, 1000):
        for mode in ("lru", "frequency"):
            path = args.directory / f"{mode}-{active_size}.sqlite"
            if path.exists():
                raise SystemExit("Use a new output directory")
            for row in trial(path, mode, active_size):
                if writer is None:
                    writer = csv.DictWriter(sys.stdout, row, lineterminator="\n")
                    writer.writeheader()
                writer.writerow(row)


if __name__ == "__main__":
    main()
