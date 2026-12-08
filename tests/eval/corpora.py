#!/usr/bin/env python3
"""Public text-to-SQL corpora -> replay fixtures in the tests/eval format (#152). See tests/eval/CORPORA.md.

Usage: python3 -I tests/eval/corpora.py CORPORA_DIR OUTPUT_DIR

Reads SQL and schemas only (never the natural-language questions), straight from the downloaded zips: nothing is
extracted or executed. Writes OUTPUT_DIR/{development,evaluation}/<corpus>.sql; keep OUTPUT_DIR outside the repository.
"""
import hashlib
import io
import json
import re
import sys
import zipfile
from pathlib import Path

SEED = "152"
SPLITS = ("development", "evaluation")
# corpus: (zip under CORPORA_DIR, schema member, query members, statements kept per database and split).
CORPORA = {
    "spider": ("spider/spider_data.zip", "tables.json", ("train_spider.json", "train_others.json", "dev.json"), 8),
    "sparc": ("sparc/sparc.zip", "tables.json", ("train.json", "dev.json"), 8),
    "bird": ("bird/dev.zip", "dev_tables.json", ("dev.json",), 40),
}
KEYWORDS = set("""select from where group by order having limit offset join inner left right full outer cross natural on
using as and or not in is null like between exists union all intersect except distinct case when then else end with
over partition rows range asc desc count sum avg min max cast coalesce substr strftime iif round abs length
instr date datetime julianday real integer text float""".split())
TOKEN = re.compile(r"'(?:[^']|'')*'|\"[^\"]*\"|`[^`]*`|\[[^\]]*\]|\d+(?:\.\d+)?|\w+|<>|<=|>=|!=|\|\||\S")


def digest(text):
    return hashlib.sha256(text.encode()).hexdigest()


def structure(sql):
    """Keywords and punctuation; every name is i, every literal ?, qualification and a final ; dropped."""
    shape = []
    for token in TOKEN.findall(sql):
        if token[0] in "'\"" or token[0].isdigit():
            shape.append("?")
        elif token[0] in "`[" or token[0].isalpha() or token[0] == "_":
            word = token.lower()
            shape.append(word if word in KEYWORDS else "i")
        elif token != ";":
            shape.append(token)
    return re.sub(r"i \. (?=i|\*)", "", " ".join(shape))


def side(key):
    return SPLITS[int(digest(SEED + ":" + key)[:8], 16) % 2]


def schema_lines(entry):
    """The table and fk lines of one tables.json entry; names the line format cannot hold are left out."""
    name = entry["db_id"]
    tables = entry["table_names_original"]
    columns = entry["column_names_original"]
    lines = []
    for index, table in enumerate(tables):
        own = [c for t, c in columns if t == index and "\t" not in c and "\n" not in c]
        if own and not any(c in table for c in "\t\n."):
            lines.append("table " + "\t".join([f"{name}.{table}"] + own))
    for pair in entry.get("foreign_keys", []):
        # BIRD lists composite keys as lists; only single columns fit the fk line.
        if not all(isinstance(i, int) for i in pair):
            continue
        (child, a), (parent, b) = columns[pair[0]], columns[pair[1]]
        parts = (tables[child], a, tables[parent], b)
        if not any(c in part for part in parts for c in "\t\n.="):
            lines.append("fk {}.{}={}.{}".format(*parts))
    return lines


def signature(entry):
    return digest(json.dumps(sorted(
        (t.lower(), sorted(c.lower() for i, c in entry["column_names_original"] if i == index))
        for index, t in enumerate(entry["table_names_original"]))))


def database_keys(schemas):
    """db_id -> split key. Ids that share a schema, in any corpus, share a key (union-find)."""
    parent = {}

    def find(x):
        while parent.setdefault(x, x) != x:
            x = parent[x]
        return x

    for entry in schemas:
        a, b = find("id:" + entry["db_id"].lower()), find("schema:" + signature(entry))
        parent[max(a, b)] = min(a, b)
    return {entry["db_id"]: find("id:" + entry["db_id"].lower()) for entry in schemas}


def statements(rows):
    """(db_id, sql) in source order; an interaction (SParC) keeps its turns together and in order."""
    for row in rows:
        database = row.get("db_id") or row.get("database_id")
        for turn in row.get("interaction", [row]):
            sql = turn.get("query") or turn.get("SQL")
            if database and sql:
                yield database, " ".join(sql.split()).rstrip("; ")


def convert(corpora, caps):
    """corpora: name -> (schema entries, query rows). Returns split -> corpus -> text, and counts."""
    keys = database_keys([e for schemas, _ in corpora.values() for e in schemas])
    out, counts = {s: {} for s in SPLITS}, {}
    for corpus, (schemas, rows) in corpora.items():
        by_id = {e["db_id"]: e for e in schemas}
        kept, total, crossed = {}, 0, 0
        for database, sql in statements(rows):
            total += 1
            if database not in by_id or sql.startswith(("#", "== ", "?")):
                continue
            split = side(keys[database])
            if side("structure:" + structure(sql)) != split:
                crossed += 1  # its structure belongs to the other split
                continue
            chosen = kept.setdefault((split, database), [])
            if len(chosen) < caps[corpus]:
                chosen.append(sql)
        for split in SPLITS:
            text, groups, used = [], 0, 0
            for (own, database), chosen in sorted(kept.items()):
                lines = schema_lines(by_id[database])
                if own != split or not lines or not lines[0].startswith("table "):
                    continue
                groups += 1
                used += len(chosen)
                text.append(f"== {corpus}_{database}")
                text.extend(lines)
                for sql in chosen:
                    text.extend((sql, ";"))
            out[split][corpus] = "\n".join(text) + "\n"
            counts[corpus, split] = (groups, used)
        counts[corpus, "source"] = (total, crossed)
    return out, counts


def read(archive, name):
    """The one JSON member with this base name, also inside a nested zip; macOS resource forks ignored."""
    def find(zipped):
        for member in zipped.namelist():
            if "__MACOSX" in member:
                continue
            if member.rsplit("/", 1)[-1] == name:
                yield zipped.read(member)
            elif member.endswith(".zip"):
                with zipfile.ZipFile(io.BytesIO(zipped.read(member))) as nested:
                    yield from find(nested)

    found = list(find(archive))
    if len(found) != 1:
        raise SystemExit(f"expected one {name}, found {len(found)}")
    return json.loads(found[0])


def main(argv):
    if len(argv) < 2:
        raise SystemExit(__doc__)
    source, target = Path(argv[0]), Path(argv[1])
    caps = {name: row[3] for name, row in CORPORA.items()}
    corpora = {}
    for corpus, (name, schema, members, _) in CORPORA.items():
        if not (source / name).is_file():
            print(f"{corpus}: not downloaded, skipped")
            continue
        with zipfile.ZipFile(source / name) as archive:
            corpora[corpus] = (read(archive, schema), [row for m in members for row in read(archive, m)])
    out, counts = convert(corpora, caps)
    for split, texts in out.items():
        (target / split).mkdir(parents=True, exist_ok=True)
        for corpus, text in texts.items():
            (target / split / f"{corpus}.sql").write_text(text, encoding="utf-8")
    for (corpus, kind), (a, b) in counts.items():
        what = f"statements {a}, dropped as cross-split {b}" if kind == "source" else f"databases {a}, statements {b}"
        print(f"{corpus} {kind}: {what}")


if __name__ == "__main__":
    main(sys.argv[1:])
