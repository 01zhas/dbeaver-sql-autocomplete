"""Continuation length of two PublicAutomationReplay runs made with SQL_GHOST_REPLAY_TRACE=1.

Splits correct offers into positions both versions cover (shared), positions only the second covers (new) and
positions only the first covers (lost), and reports the ceiling: the expected continuation length of those positions.
Usage: replay_length.py FIRST_TRACE SECOND_TRACE [--groups EXECUTIONS]
"""
import base64, collections, sys

def load(path):
    cases, trace = {}, {}
    for line in open(path, encoding="utf-8"):
        part = line.rstrip("\n").split("\t")
        if part[0] == "CASE": cases[part[1]] = (part[3], base64.b64decode(part[4]).decode())
        elif part[0] == "TRACE": trace[(part[2], int(part[3]))] = base64.b64decode(part[4]).decode() if len(part) > 4 else ""
    return cases, trace

def main():
    first_cases, first = load(sys.argv[1]); second_cases, second = load(sys.argv[2])
    if first_cases != second_cases: sys.exit("corpus differs")
    def correct(text, expected): return bool(text) and expected.startswith(text)
    if len(sys.argv) > 4 and sys.argv[3] == "--groups":
        count, groups = int(sys.argv[4]), collections.defaultdict(lambda: [0, 0, 0, 0, 0])
        for (case, k), a in first.items():
            group, expected = first_cases[case]; b = second.get((case, k), "")
            if k != count or not expected: continue
            row = groups[group]; row[0] += 1; row[1] += len(expected)
            row[2] += len(a) if correct(a, expected) else 0; row[3] += len(b) if correct(b, expected) else 0
            row[4] += correct(b, expected) and not correct(a, expected)
        print("group\tpositions\texpected chars\tfirst chars\tsecond chars\tnewly covered")
        for group, row in sorted(groups.items()): print(group, *row, sep="\t")
        return
    print("executions\tshared\tshared first chars\tshared second chars\tshared ceiling\tnew\tnew chars\tnew ceiling\tlost")
    for count in sorted({k for _, k in first}):
        shared, new, lost = [0, 0, 0, 0], [0, 0, 0], 0
        for (case, k), a in first.items():
            group, expected = first_cases[case]; b = second.get((case, k), "")
            if k != count or not expected: continue
            if correct(a, expected) and correct(b, expected):
                shared[0] += 1; shared[1] += len(a); shared[2] += len(b); shared[3] += len(expected)
            elif correct(b, expected): new[0] += 1; new[1] += len(b); new[2] += len(expected)
            elif correct(a, expected): lost += 1
        print(count, *shared, *new, lost, sep="\t")

main()
