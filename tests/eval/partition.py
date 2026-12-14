#!/usr/bin/env python3
"""Deterministic training/development/evaluation partition for dialect pretraining (#152, #158, workstream G).

Usage: python3 -I tests/eval/partition.py SOURCES_DIR CORPORA_DIR [MANIFEST]

SOURCES_DIR holds the pinned archives of qa/research/pretraining-sources.md (<name>.tgz, ds-nl2sql.json); CORPORA_DIR is
the one of CORPORA.md. Archives are read in memory: nothing is extracted or executed. The manifest holds counts and
hashes only. `partition()` is what a later training step must use to obtain its statements.
"""
import ast
import hashlib
import importlib.util
import json
import re
import sys
import tarfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
_spec = importlib.util.spec_from_file_location("corpora", HERE / "corpora.py")
corpora = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(corpora)

SEED = "158"
SPLITS = ("training", "development", "evaluation")
VERBS = re.compile(r"^\(*\s*(select|with|insert|update|delete|merge|create|alter|drop|truncate|grant|revoke|explain|show|"
                   r"set|admin|refresh|submit|analyze|describe|desc|use|replace|upsert)\b", re.I)
LEXEME = re.compile(r"'(?:[^'\\]|\\.|'')*'|\"[^\"]*\"|`[^`]*`|\$(\w*)\$.*?\$\1\$|--[^\n]*|/\*(?!\+).*?\*/|;|.", re.S)


def split_sql(text):
    """Statements without comments, whitespace collapsed; psql commands, COPY data and SQL*Plus separators dropped."""
    text = re.sub(r"(?ims)(\bfrom\s+stdin\b[^;]*;)[^\n]*\n.*?^\\\.$", r"\1", text)
    text = re.sub(r"(?m)^\s*(\\.*|/\s*$|(?:rem|prompt|spool|define|accept|column|whenever)\b.*)$", "", text, flags=re.I)
    parts = [[]]
    for match in LEXEME.finditer(text):
        token = match.group(0)
        if token == ";":
            parts.append([])
        elif not token.startswith(("--", "/*")):
            parts[-1].append(token)
    for part in parts:
        sql = " ".join("".join(part).split())
        if VERBS.match(sql):
            yield sql


def starrocks_results(text):
    """(statement, valid) from a test/sql R file: a recorded result starting with E: is an intentional error."""
    pending = []
    lines = iter(text.splitlines())
    for line in lines:
        if line.startswith("-- result:"):
            result = []
            for inner in lines:
                if inner.startswith("-- !result"):
                    break
                result.append(inner)
            found = list(split_sql("\n".join(pending)))
            pending = []
            error = bool(result) and result[0].startswith("E:")
            for index, sql in enumerate(found):
                yield sql, not (error and index == len(found) - 1)
        elif line.startswith(("[UC]", "[", "function:", "shell:")) or line.startswith("-- name:"):
            pending.append("")
        else:
            pending.append(line)
    for sql in split_sql("\n".join(pending)):
        yield sql, True


def postgres_results(sql_text, out_text):
    """(statement, valid): invalid when the expected output shows ERROR: after the echoed statement."""
    cursor, found = 0, []
    for sql in split_sql(sql_text):
        # psql echoes the input verbatim; locate by the statement's words, ignoring comments and layout between them.
        words = [re.escape(w) for w in sql.split()[:6]]
        match = re.compile(r"(?:\s|--[^\n]*\n)+".join(words)).search(out_text, cursor)
        if match:
            cursor = match.end()
        found.append((sql, match.start() if match else None))
    ends = [start for _, start in found[1:]] + [len(out_text)]
    for index, (sql, start) in enumerate(found):
        end = next((e for e in ends[index:] if e is not None), len(out_text))
        # an unlocated statement is unverified, so it is not counted as valid
        yield sql, start is not None and "\nERROR:" not in out_text[start:end]


def fenced(markdown):
    """(statement, valid) from ```sql blocks; syntax templates (<name>, [optional], ...) are not statements."""
    for block in re.findall(r"(?ims)^[ \t]*```[ \t]*sql\b[^\n]*\n(.*?)^[ \t]*```", markdown):
        block = re.sub(r"(?m)^\s*(?:mysql|MySQL[^>\n]*)>\s?|^\s*->\s?", "", block)
        for sql in split_sql(block):
            bare = re.sub(r"'(?:[^']|'')*'", "''", sql)
            yield sql, not re.search(r"<[a-z_ ]+>|\.\.\.|\[\s*[A-Z]|\{\s*[A-Z]|\|\s*[A-Z]{3}|[+|]-{3}", bare)


def python_literals(source):
    """SQL string literals of a sqlglot test module, parsed with ast (never imported). Literals inside assertRaises are
    intentional errors."""
    tree = ast.parse(source)
    bad = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.With) and any("assertRaises" in ast.dump(i.context_expr) for i in node.items):
            bad.update(id(n) for n in ast.walk(node))
    for node in ast.walk(tree):
        if isinstance(node, ast.Constant) and isinstance(node.value, str):
            for sql in split_sql(node.value):
                yield sql, id(node) not in bad


def members(archive, pattern):
    """(path without the top directory, text) of matching regular files, in path order."""
    wanted = re.compile(pattern)
    found = {}
    with tarfile.open(archive, "r:gz") as tar:
        for member in tar:
            path = member.name.split("/", 1)[-1]
            if member.isfile() and wanted.search(path):
                found[path] = tar.extractfile(member).read().decode("utf-8", "replace")
    return sorted(found.items())


def starrocks_test(root):
    for path, text in members(root / "starrocks.tgz", r"^test/sql/.*/R/"):
        group = "starrocks-test:" + path.split("/R/")[0]
        yield from ((group, sql, valid) for sql, valid in starrocks_results(text))


def starrocks_docs(root):
    # TPC-derived benchmark pages are left out (see the benchmark source below).
    for path, text in members(root / "starrocks.tgz", r"^docs/en/.*\.mdx?$"):
        if not re.search(r"(?i)benchmark|tpc|ssb", path):
            yield from (("starrocks-docs:" + path, sql, valid) for sql, valid in fenced(text))


def postgres(root):
    files = dict(members(root / "postgres.tgz", r"^src/test/regress/(sql/.*\.sql|expected/.*\.out)$"))
    for path, text in sorted(files.items()):
        if path.endswith(".sql"):
            out = files.get(path.replace("/sql/", "/expected/")[:-4] + ".out", "")
            yield from (("postgres:" + path, sql, valid) for sql, valid in postgres_results(text, out))


def plain(name, archive, pattern, group, skip=None):
    def read(root):
        for path, text in members(root / archive, pattern):
            if not (skip and skip(text)):
                yield from ((f"{name}:{group(path)}", sql, True) for sql in split_sql(text))
    return read


def reserved(text):
    """A file that reserves all rights and names no open licence."""
    low = text.lower()
    return "all rights reserved" in low and not re.search(r"universal permissive|apache|\bmit\b", low)


def sqlglot(root):
    for path, text in members(root / "sqlglot.tgz", r"^tests/.*\.(py|sql)$"):
        if re.search(r"(?i)tpc|executor", path):
            continue
        found = python_literals(text) if path.endswith(".py") else ((s, True) for s in split_sql(text))
        yield from (("sqlglot:" + path, sql, valid) for sql, valid in found)


def jsonl(text):
    return [json.loads(line) for line in text.splitlines() if line.strip()]


def oracle_bird(root):
    for split in ("dev", "train"):  # the .jsonl files are Git LFS objects, downloaded separately
        for row in jsonl((root / f"oracle-bird-{split}.jsonl").read_text(encoding="utf-8")):
            yield "db:" + row["database_name"].lower(), row["query"].rstrip("; "), True


def oracle_sparc(root):
    for split in ("dev", "train"):
        for row in jsonl((root / f"oracle-sparc-{split}.jsonl").read_text(encoding="utf-8")):
            for turn in row["interaction"]:
                yield "db:" + row["database_id"].lower(), turn["query"].rstrip("; "), True


def beaver(root):
    for path, text in members(root / "beaver.tgz", r"^dev_(dw|nw)\.json$"):
        for row in json.loads(text):
            database = "db:" + str(row.get("db_id") or path[4:-5]).lower()
            for key, value in sorted(row.items()):
                if "sql" in key.lower() and isinstance(value, str):
                    yield database, value.rstrip("; "), True


def ds_nl2sql(root):
    for row in json.loads((root / "ds-nl2sql.json").read_text(encoding="utf-8")):
        for _, sql in sorted(row["gold_sql"].items()):
            if isinstance(sql, str):
                yield "db:" + row["db_id"].lower(), sql.rstrip("; "), True


# name: (licence verdict for training and shipping derived statistics, reader)
SOURCES = {
    "starrocks-test": ("permitted", starrocks_test),
    "starrocks-docs": ("permitted", starrocks_docs),
    "postgres": ("permitted", postgres),
    "db-sample-schemas": ("permitted", plain("db-sample-schemas", "db-sample-schemas.tgz", r"\.sql$",
                                             lambda p: p.split("/")[0])),
    "oracle-db-examples": ("permitted", plain("oracle-db-examples", "oracle-db-examples.tgz", r"^(?!db-sample-schemas/).*\.sql$",
                                              lambda p: p.rpartition("/")[0], reserved)),
    "sqlglot": ("permitted", sqlglot),
    "beaver": ("permitted", beaver),
    "oracle-bird": ("unclear", oracle_bird),
    "oracle-sparc": ("unclear", oracle_sparc),
    "ds-nl2sql": ("unclear", ds_nl2sql),
    "join-order-benchmark": ("unclear", plain("job", "job.tgz", r"^\d+[a-f]\.sql$", lambda p: "imdb")),
    "benchmarktool": ("unclear", plain("benchmarktool", "benchmarktool.tgz", r"^sql/.*\.sql$",
                                       lambda p: p.split("/")[1])),
}


def used_corpora(directory):
    """db ids -> the side of the existing split (CORPORA.md), and every structure of those corpora."""
    schemas, rows = [], []
    for corpus, (name, schema, parts, _) in corpora.CORPORA.items():
        with zipfile.ZipFile(directory / name) as archive:  # all three are required: a missing one would leak
            schemas += corpora.read(archive, schema)
            rows += [row for part in parts for row in corpora.read(archive, part)]
    keys = corpora.database_keys(schemas)
    sides = {"db:" + name.lower(): corpora.side(key) for name, key in keys.items()}
    return sides, {shape(sql) for _, sql in corpora.statements(rows)}


def repository_structures():
    """Structures of the project's own evaluation and tuning SQL. Probes and golden files count as text too."""
    shapes = set()
    for pattern in ("tests/eval/*.sql", "tests/golden/**/*", "qa/acceptance/*.sql"):
        for path in sorted(REPO.glob(pattern)):
            if path.is_file():
                text = path.read_text(encoding="utf-8", errors="replace")
                text = re.sub(r"(?m)^(#|==|table |fk ).*$", ";", text)
                text = re.sub(r"(?m)^(# full:|\?\S+(?: \S+(?=\s+(?:SELECT|WITH)\b))?)\s*", ";\n", text)
                shapes.update(shape(sql) for sql in split_sql(text))
    return shapes


def shape(sql):
    return corpora.digest(corpora.structure(sql.strip().rstrip("; ")))


def side(group):
    bucket = int(corpora.digest(SEED + ":" + group)[:8], 16) % 10
    return "training" if bucket < 8 else "development" if bucket == 8 else "evaluation"


def partition(statements, used_sides, frozen):
    """statements: source -> (verdict, [(group, sql, valid)]). Returns source -> split -> [(group, shape, sql)].

    A schema group gets one side. A structure belongs to the strictest side that holds it (evaluation, then development),
    so training shares no structure with either, nor with anything already used (`frozen`) or schema in `used_sides`.
    Only valid statements of sources with verdict `permitted` can be training."""
    rows = []
    for source, (verdict, found) in statements.items():
        for group, sql, valid in found:
            if not valid:
                continue
            where = used_sides.get(group) or side(group)
            if verdict != "permitted" and where == "training":
                where = "evaluation"
            rows.append((source, where, group, shape(sql), sql, group in used_sides))
    held = {s: {r[3] for r in rows if r[1] == s} for s in ("development", "evaluation")}
    blocked = {
        "training": frozen | held["development"] | held["evaluation"],
        "development": held["evaluation"],
        "evaluation": set(),
    }
    out = {source: {s: [] for s in SPLITS} for source in statements}
    seen = set()
    for source, where, group, key, sql, used in rows:
        # a new schema's evaluation must be unseen; an already used schema stays on its old side
        if key in blocked[where] or (where == "evaluation" and not used and key in frozen):
            continue
        if (key, group) not in seen:
            seen.add((key, group))
            out[source][where].append((group, key, sql))
    return out


def summary(rows):
    lines = sorted(f"{group}\t{key}" for group, key, _ in rows)
    return {"groups": len({g for g, _, _ in rows}), "statements": len(rows),
            "structures": len({k for _, k, _ in rows}),
            "sha256": hashlib.sha256("\n".join(lines).encode()).hexdigest()}


def main(argv):
    if len(argv) < 2:
        raise SystemExit(__doc__)
    root, cached = Path(argv[0]), Path(argv[1])
    used_sides, frozen = used_corpora(cached)
    frozen |= repository_structures()
    statements = {name: (verdict, list(read(root))) for name, (verdict, read) in SOURCES.items()}
    out = partition(statements, used_sides, frozen)
    manifest = {"seed": SEED, "excluded_structures": {
        "count": len(frozen), "sha256": hashlib.sha256("\n".join(sorted(frozen)).encode()).hexdigest()}, "sources": {}}
    for name, (verdict, found) in statements.items():
        if not found:
            raise SystemExit(f"{name}: no statements read")
        manifest["sources"][name] = {"verdict": verdict, "read": len(found),
                                     "intentional_error_or_unverified": sum(not v for _, _, v in found),
                                     **{s: summary(out[name][s]) for s in SPLITS}}
    training = {k for source in out.values() for _, k, _ in source["training"]}
    held = {k for source in out.values() for s in SPLITS[1:] for _, k, _ in source[s]}
    assert not training & (held | frozen), "training leaks"
    manifest["inputs"] = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(root.iterdir())
                          if p.suffix in (".tgz", ".json", ".jsonl")}
    text = json.dumps(manifest, indent=1) + "\n"
    if len(argv) > 2:
        Path(argv[2]).write_text(text, encoding="utf-8")
    print(text)


if __name__ == "__main__":
    main(sys.argv[1:])
