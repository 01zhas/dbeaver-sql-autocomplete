import json
import pathlib
import subprocess
import unittest

GUARD = pathlib.Path(__file__).parents[2] / "qa" / "agents" / "claude-guard.sh"


def run(command):
    result = subprocess.run(["bash", str(GUARD)], input=json.dumps({"tool_input": {"command": command}}),
                            capture_output=True, text=True)
    return result.returncode


class ClaudeGuardTest(unittest.TestCase):
    def test_blocks_codex_verdicts_approvals_and_direct_merges(self):
        for command in ("qa/agents/codex-accept.sh 5 accept ok",
                        "cd /repo && bash qa/agents/codex-accept.sh 5 reject x",
                        "gh api -X POST repos/o/r/statuses/abc -f context=codex/acceptance -f state=success",
                        "gh pr review 5 --approve",
                        "git fetch && gh pr merge 5 --squash"):
            self.assertEqual(run(command), 2, command)

    def test_allows_the_gate_reading_and_documentation(self):
        for command in ("qa/agents/merge-gate.sh 5 --merge",
                        "gh pr view 5", "gh pr review 5 --comment -b 'see thread'",
                        "gh api repos/o/r/commits/abc/status",
                        "cat > AGENTS.md <<'EOF'\nCodex runs `qa/agents/codex-accept.sh <pr> accept` and gh pr merge is gated\nEOF",
                        "git commit -m 'guard: gh pr merge only via merge-gate'",
                        "git commit -qm \"Gate (#105)\n\nlocal-gate.sh records tests on a PR's head SHA; codex-accept.sh records the verdict\" && git push"):
            self.assertEqual(run(command), 0, command)


if __name__ == "__main__":
    unittest.main()
