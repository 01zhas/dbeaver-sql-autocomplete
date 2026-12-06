import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest

GATE = pathlib.Path(__file__).parents[2] / "qa" / "agents" / "local-gate.sh"
ENV = {"GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t", "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"}


@unittest.skipUnless(shutil.which("git"), "git is not installed (the isolated STANDARD image has none)")
class LocalGateTest(unittest.TestCase):
    """Runs local-gate.sh against a throw-away repository with stub gh, build.sh and test.sh."""

    def run_gate(self, build_rc, test_script):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            repo = root / "repo"
            (repo / "qa" / "agents").mkdir(parents=True)
            shutil.copy(GATE, repo / "qa" / "agents" / "local-gate.sh")
            (repo / "build.sh").write_text(f"#!/bin/bash\nexit {build_rc}\n")
            (repo / "test.sh").write_text("#!/bin/bash\n" + test_script)
            for f in ("build.sh", "test.sh"):
                (repo / f).chmod(0o755)
            env = {**os.environ, **ENV}
            for cmd in (["init", "-q", "-b", "main"], ["add", "-A"], ["commit", "-qm", "x"]):
                subprocess.run(["git", *cmd], cwd=repo, check=True, capture_output=True, env=env)
            sha = subprocess.run(["git", "rev-parse", "HEAD"], cwd=repo, capture_output=True, text=True, check=True).stdout.strip()
            subprocess.run(["git", "update-ref", "refs/pull/7/head", sha], cwd=repo, check=True)
            subprocess.run(["git", "remote", "add", "origin", str(repo)], cwd=repo, check=True)
            bin_ = root / "bin"
            bin_.mkdir()
            calls = root / "calls"
            gh = bin_ / "gh"
            gh.write_text(f"""#!/bin/bash
case "$*" in
  "repo view"*) echo o/r;;
  "pr view"*) echo {sha};;
  api*) echo "$*" >> {calls};;
esac
""")
            gh.chmod(0o755)
            r = subprocess.run(["bash", str(repo / "qa" / "agents" / "local-gate.sh"), "7"], cwd=repo, capture_output=True, text=True,
                               env={**env, "PATH": f"{bin_}:{os.environ['PATH']}", "DISPLAY": ":99"})
            states = [part.split("state=")[1].split()[0] for part in (calls.read_text().splitlines() if calls.exists() else [])]
            return r.returncode, states, calls.read_text() if calls.exists() else ""

    def test_missing_junit_summary_still_records_failure(self):
        rc, states, _ = self.run_gate(1, "exit 0\n")
        self.assertEqual(states, ["pending", "failure"])
        self.assertNotEqual(rc, 0)
        rc, states, _ = self.run_gate(0, "echo boom; exit 2\n")
        self.assertEqual(states, ["pending", "failure"])

    def test_skipped_editor_tier_is_never_success(self):
        rc, states, text = self.run_gate(0, "echo 'EDITOR TIER: SKIPPED (QA_SKIP_EDITOR=1); not verified on this run'; exit 3\n")
        self.assertEqual(states, ["pending", "error"])
        self.assertIn("BLOCKED", text)
        self.assertEqual(rc, 3)

    def test_known_focus_exception_and_clean_pass_succeed(self):
        self.assertEqual(self.run_gate(0, "echo 5 tests successful; exit 3\n")[1], ["pending", "success"])
        self.assertEqual(self.run_gate(0, "echo 5 tests successful; exit 0\n")[1], ["pending", "success"])


if __name__ == "__main__":
    unittest.main()
