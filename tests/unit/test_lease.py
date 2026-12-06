import os
import pathlib
import subprocess
import tempfile
import threading
import unittest

LEASE = pathlib.Path(__file__).parents[2] / "qa" / "agents" / "lease.sh"
GIT_ENV = {"GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t", "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"}


def git(cwd, *args, env=None):
    return subprocess.run(["git", *args], cwd=cwd, capture_output=True, text=True, check=True,
                          env={**os.environ, **GIT_ENV, **(env or {})}).stdout.strip()


class LeaseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        root = pathlib.Path(self.tmp.name)
        self.remote = root / "remote.git"
        git(root, "init", "-q", "--bare", "-b", "develop", str(self.remote))
        self.work = root / "work"
        git(root, "clone", "-q", str(self.remote), str(self.work))
        git(self.work, "checkout", "-q", "-b", "develop")
        (self.work / "f").write_text("x")
        git(self.work, "add", "f")
        git(self.work, "commit", "-qm", "base", env={"GIT_COMMITTER_DATE": "2020-01-01T00:00:00Z"})
        git(self.work, "push", "-q", "origin", "develop")
        self.clone2 = root / "work2"  # a second, independent worker checkout
        git(root, "clone", "-q", str(self.remote), str(self.clone2))
        self.now = 1_000_000
        self.prs = root / "prs.txt"
        self.prs.write_text("")

    def tearDown(self):
        self.tmp.cleanup()

    def run_lease(self, *args, cwd=None, now=None):
        env = {**os.environ, **GIT_ENV, "LEASE_NOW": str(now if now is not None else self.now),
               "LEASE_OPEN_PR_HEADS": str(self.prs)}
        r = subprocess.run(["bash", str(LEASE), *args], cwd=cwd or self.work, capture_output=True, text=True, env=env)
        return r.returncode, r.stdout + r.stderr

    def test_free_then_acquire_blocks_second_session(self):
        self.assertIn("FREE", self.run_lease("status")[1])
        self.assertEqual(self.run_lease("acquire", "s1", "--issue", "111")[0], 0)
        rc, out = self.run_lease("acquire", "s2", cwd=self.clone2, now=self.now + 60)
        self.assertEqual(rc, 3, out)
        self.assertIn("ACTIVE: held by s1", out)

    def test_heartbeat_extends_and_same_session_reacquires(self):
        self.run_lease("acquire", "s1")
        self.assertEqual(self.run_lease("heartbeat", "s1", "--phase", "tests", now=self.now + 2000)[0], 0)
        # past the first expiry (2700 s) but inside the renewed one
        self.assertEqual(self.run_lease("acquire", "s2", cwd=self.clone2, now=self.now + 4000)[0], 3)
        self.assertEqual(self.run_lease("acquire", "s1", now=self.now + 4000)[0], 0)

    def test_stale_lease_is_interrupted_and_taken_over_safely(self):
        self.run_lease("acquire", "s1", "--issue", "111", "--phase", "remediating")
        self.assertIn("INTERRUPTED", self.run_lease("status", now=self.now + 2701)[1])
        rc, out = self.run_lease("acquire", "s2", cwd=self.clone2, now=self.now + 2701)
        self.assertEqual(rc, 0, out)
        self.assertIn("took over interrupted s1", out)
        self.assertIn("remediating", out)
        # the old session wakes up late: heartbeat and release are refused, it must stop
        self.assertEqual(self.run_lease("heartbeat", "s1", now=self.now + 2800)[0], 4)
        self.assertEqual(self.run_lease("release", "s1", "done", now=self.now + 2800)[0], 4)
        self.assertIn("ACTIVE", self.run_lease("status", now=self.now + 2800)[1])

    def test_release_handoff_lets_next_session_resume_with_note(self):
        self.run_lease("acquire", "s1")
        self.assertEqual(self.run_lease("release", "s1", "handoff", "--note", "PR 111: fix P1 then rerun gate")[0], 0)
        self.assertIn("HANDOFF", self.run_lease("status", now=self.now + 1)[1])
        rc, out = self.run_lease("acquire", "s2", cwd=self.clone2, now=self.now + 1)
        self.assertEqual(rc, 0, out)
        self.assertIn("PR 111: fix P1", out)

    def test_done_and_blocked_are_distinct_states_and_free_the_lease(self):
        self.run_lease("acquire", "s1")
        self.run_lease("release", "s1", "blocked", "--note", "Docker missing")
        self.assertTrue(self.run_lease("status")[1].startswith("BLOCKED"))
        self.run_lease("acquire", "s2")
        self.run_lease("release", "s2", "done")
        self.assertTrue(self.run_lease("status")[1].startswith("DONE"))

    def test_hold_cap_stops_renewal_of_a_runaway_session(self):
        self.run_lease("acquire", "s1")
        rc, out = self.run_lease("heartbeat", "s1", now=self.now + 21600 + 1)
        self.assertEqual(rc, 4, out)
        self.assertIn("cap", out)

    def test_overlapping_acquires_have_exactly_one_winner(self):
        results = []
        clones = [self.clone2]
        for i in range(4):
            c = pathlib.Path(self.tmp.name) / f"c{i}"
            git(self.tmp.name, "clone", "-q", str(self.remote), str(c))
            clones.append(c)

        def go(i, c):
            results.append(self.run_lease("acquire", f"s{i}", cwd=c)[0])

        threads = [threading.Thread(target=go, args=(i, c)) for i, c in enumerate(clones)]
        [t.start() for t in threads]
        [t.join() for t in threads]
        self.assertEqual(sorted(results).count(0), 1, results)
        self.assertEqual(set(results) - {0}, {3})

    def test_stale_takeover_race_has_one_winner(self):
        self.run_lease("acquire", "s1")
        later = self.now + 4000
        results = []
        clones = [self.work, self.clone2]
        threads = [threading.Thread(target=lambda i=i, c=c: results.append(self.run_lease("acquire", f"t{i}", cwd=c, now=later)[0]))
                   for i, c in enumerate(clones)]
        [t.start() for t in threads]
        [t.join() for t in threads]
        self.assertEqual(sorted(results).count(0), 1, results)

    def test_unreachable_remote_never_grants_a_lease(self):
        env = {**os.environ, **GIT_ENV, "LEASE_REMOTE": "/nonexistent/none.git"}
        r = subprocess.run(["bash", str(LEASE), "acquire", "s1"], cwd=self.work, capture_output=True, text=True, env=env)
        self.assertEqual(r.returncode, 5)

    def test_bench_notes_are_not_proof_only_a_live_marker_is(self):
        bench = pathlib.Path(self.tmp.name) / "bench"
        (bench / "db").mkdir(parents=True)
        self.assertEqual(self.run_lease("bench-active", str(bench))[0], 1)
        host = subprocess.run(["hostname"], capture_output=True, text=True).stdout.strip()
        (bench / "db" / "a.running").write_text(f"pid=999999999\nhost={host}\n")  # dead pid
        self.assertEqual(self.run_lease("bench-active", str(bench))[0], 1)
        (bench / "db" / "a.running").write_text(f"pid={os.getpid()}\nhost={host}\n")
        self.assertEqual(self.run_lease("bench-active", str(bench))[0], 0)
        (bench / "db" / "a.running").write_text(f"pid={os.getpid()}\nhost=another-machine\n")
        self.assertEqual(self.run_lease("bench-active", str(bench))[0], 1)

    def branch(self, name, commit):
        git(self.work, "checkout", "-q", "-B", name, "develop")
        if commit:
            (self.work / name.replace("/", "_")).write_text("u")
            git(self.work, "add", "-A")
            git(self.work, "commit", "-qm", "unique", env={"GIT_COMMITTER_DATE": "2020-01-01T00:00:00Z"})
        git(self.work, "push", "-q", "origin", name)
        git(self.work, "checkout", "-q", "develop")

    def test_prune_removes_only_empty_unreferenced_cloud_branches(self):
        self.branch("ccr-empty", False)
        self.branch("ccr-current", False)
        self.branch("ccr-unique", True)
        self.branch("ccr-withpr", False)
        self.branch("claude/old-empty", False)
        self.branch("fix/1-human-empty", False)
        self.prs.write_text("ccr-withpr\n")
        rc, out = self.run_lease("prune-branches", "--keep", "ccr-current", now=2_000_000_000)
        self.assertIn("would prune ccr-empty", out)
        self.assertIn("would prune claude/old-empty", out)
        self.assertNotIn("human", out)
        self.assertIn("keep  ccr-unique (unique commits)", out)
        self.assertIn("keep  ccr-withpr (open PR)", out)
        self.assertIn("keep  ccr-current (current session)", out)
        self.assertIn("ccr-empty", git(self.work, "ls-remote", "--heads", "origin"))  # dry run
        self.assertEqual(self.run_lease("prune-branches", "--apply", "--keep", "ccr-current", now=2_000_000_000)[0], 2)  # no session
        self.assertEqual(self.run_lease("prune-branches", "--apply", "--session", "s1", "--keep", "ccr-current", now=2_000_000_000)[0], 4)  # no lease
        self.run_lease("acquire", "s1", now=2_000_000_000)
        self.assertEqual(self.run_lease("prune-branches", "--apply", "--session", "s2", "--keep", "ccr-current", now=2_000_000_000)[0], 4)  # not holder
        self.run_lease("prune-branches", "--apply", "--session", "s1", "--keep", "ccr-current", now=2_000_000_000)
        heads = git(self.work, "ls-remote", "--heads", "origin")
        for gone in ("ccr-empty", "claude/old-empty"):
            self.assertNotIn(gone, heads)
        for kept in ("ccr-unique", "ccr-withpr", "ccr-current", "fix/1-human-empty", "refs/heads/develop"):
            self.assertIn(kept, heads)

    def test_prune_delete_is_pinned_to_the_checked_sha(self):
        self.branch("ccr-race", False)
        self.run_lease("acquire", "s1", now=2_000_000_000)
        other = pathlib.Path(self.tmp.name) / "racer"
        git(self.tmp.name, "clone", "-q", "-b", "ccr-race", str(self.remote), str(other))
        (other / "w").write_text("late work")
        git(other, "add", "w")
        hook = f"cd {other} && git -c user.name=t -c user.email=t@t commit -qm late && git push -q origin ccr-race"
        env = {**os.environ, **GIT_ENV, "LEASE_NOW": "2000000000", "LEASE_OPEN_PR_HEADS": str(self.prs), "LEASE_TEST_BEFORE_DELETE": hook}
        r = subprocess.run(["bash", str(LEASE), "prune-branches", "--apply", "--session", "s1"], cwd=self.work, capture_output=True, text=True, env=env)
        self.assertIn("KEPT ccr-race", r.stdout)
        self.assertIn("ccr-race", git(self.work, "ls-remote", "--heads", "origin"))

    def test_failed_lease_fetch_never_overwrites_a_cached_live_lease(self):
        self.run_lease("acquire", "s1")
        self.run_lease("status", cwd=self.clone2)  # caches s1's lease commit locally in clone2
        shim = pathlib.Path(self.tmp.name) / "shim"
        shim.mkdir()
        real = subprocess.run(["which", "git"], capture_output=True, text=True).stdout.strip()
        (shim / "git").write_text(f'#!/bin/bash\n[[ "$1" == fetch ]] && exit 1\nexec {real} "$@"\n')
        (shim / "git").chmod(0o755)
        env = {**os.environ, **GIT_ENV, "LEASE_NOW": str(self.now + 60), "PATH": f"{shim}:{os.environ['PATH']}"}
        r = subprocess.run(["bash", str(LEASE), "acquire", "s2"], cwd=self.clone2, capture_output=True, text=True, env=env)
        self.assertEqual(r.returncode, 5, r.stdout + r.stderr)
        self.assertIn("ACTIVE", self.run_lease("status", now=self.now + 60)[1])
        self.assertIn("session=s1", self.run_lease("status", now=self.now + 60)[1])

    def test_same_session_acquire_cannot_extend_past_the_hold_cap(self):
        self.run_lease("acquire", "s1")
        self.assertEqual(self.run_lease("acquire", "s1", now=self.now + 21601)[0], 4)
        self.run_lease("heartbeat", "s1", now=self.now + 20000)
        status = self.run_lease("status", now=self.now + 20000)[1]
        self.assertIn(f"expires={self.now + 21600}", status)  # capped, not now+TTL
        # expired and re-acquired by the same session keeps the original start
        self.assertEqual(self.run_lease("acquire", "s1", now=self.now + 21700)[0], 4)

    def test_prune_keeps_fresh_branches_and_fails_closed_without_pr_list(self):
        self.branch("ccr-fresh", False)
        self.assertIn("younger than grace", self.run_lease("prune-branches", now=1_000)[1])  # tip 2020 > now: age < grace
        env = {**os.environ, **GIT_ENV, "LEASE_OPEN_PR_HEADS": "/nonexistent/prs"}
        r = subprocess.run(["bash", str(LEASE), "prune-branches", "--apply"], cwd=self.work, capture_output=True, text=True, env=env)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("ccr-fresh", git(self.work, "ls-remote", "--heads", "origin"))


if __name__ == "__main__":
    unittest.main()
