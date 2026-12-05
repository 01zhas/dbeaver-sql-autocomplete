#!/usr/bin/env bash
# Claude Code PreToolUse hook (.claude/settings.json): keeps Claude out of Codex's role. Blocks Bash commands that
# would record an independent verdict, or approve or merge outside the gate:
#   - running qa/agents/codex-accept.sh, or gh api writing the codex/acceptance commit status;
#   - gh pr review --approve (Claude never approves work, its own or others');
#   - gh pr merge, except inside qa/agents/merge-gate.sh --merge.
# Only the command at the start of each shell segment counts, so documentation that mentions these commands (for
# example in a heredoc) is not blocked. A guard against mistakes, not a security boundary. Exit 2 blocks the call.
set -euo pipefail
py=$(command -v /usr/bin/python3 || command -v python3)
reason=$("$py" -c '
import json, re, shlex, sys
command = json.load(sys.stdin).get("tool_input", {}).get("command", "")
def segments(text):
    # Shell-aware: quoted text (commit messages, -m/--body) stays inside its word; ; & | ( ) and newlines separate.
    try:
        lex = shlex.shlex(text, posix=True, punctuation_chars=";&|()\n")
        lex.whitespace = " \t\r"
        lex.whitespace_split = True
        words = []
        for token in lex:
            if token and set(token) <= set(";&|()\n"):
                yield words; words = []
            else:
                words.append(token)
        yield words
    except ValueError:  # unbalanced quotes (e.g. a heredoc body): judge each line by its own first words
        for line in text.splitlines():
            yield line.split()
for words in segments(command):
    words = list(words)
    while words and (re.match(r"^\w+=", words[0]) or words[0] in ("env", "time", "bash", "sh", "exec", "rtk", "(", "{")):
        words.pop(0)
    if not words:
        continue
    head = " ".join(words)
    if words[0].endswith("codex-accept.sh"):
        print("only Codex records codex/acceptance"); break
    if words[:2] == ["gh", "api"] and "statuses" in head and "codex/acceptance" in head:
        print("only Codex records codex/acceptance"); break
    if words[:3] == ["gh", "pr", "review"] and ("--approve" in words or "-a" in words):
        print("Claude does not approve pull requests"); break
    if words[:3] == ["gh", "pr", "merge"]:
        print("merge only through qa/agents/merge-gate.sh <pr> --merge"); break
')
[[ -z "$reason" ]] && exit 0
echo "Blocked by qa/agents/claude-guard.sh: $reason (AGENTS.md \"Roles and review\")" >&2
exit 2
