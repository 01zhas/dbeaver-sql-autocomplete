#!/usr/bin/env python3
"""Offline dialect prior experiment (#152, #158, workstream G). Result: qa/research/pretrained-prior/.

Usage: python3 -I tests/eval/dialect_prior.py SOURCES_DIR CORPORA_DIR OUTPUT_DIR development|evaluation

Statements come only from partition.py. Writes OUTPUT_DIR/<dialect>.prior (training counts of the next keyword or
function name; names are `i`, literals `?`) and OUTPUT_DIR/<dialect>-<side>.sql (replay fixtures in the tests/eval
format, schema guessed lexically). OUTPUT_DIR must be outside the repository: the fixtures are corpus SQL.
"""
import hashlib
import importlib.util
import json
import re
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location("partition", HERE / "partition.py")
partition = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(partition)
TOKEN = partition.corpora.TOKEN

DIALECTS = {"postgresql": ("postgres",), "starrocks": ("starrocks-test", "starrocks-docs")}
# Both lists are written here, so no corpus name can enter a pack.
KEYWORDS = set("""add admin all alter analyze and anti any array as asc asymmetric at before begin between bigint
boolean both broadcast bucket buckets by cascade case cast catalog char check collate column comment commit conflict
constraint copy create cross cube current current_date current_timestamp cursor database databases date datetime
decimal declare default deferrable delete desc describe distinct distributed do double drop duplicate each else end
engine except exclude excluded exists explain extract false fetch filter first float following for foreign from full
function global grant group grouping groups having hash if ignore ilike in index inner insert int integer intersect
interval into is join json key lag last lateral leading left like limit list load local lock map match materialized
merge minus natural next no not nothing null nulls numeric of offset on only or order ordinality others outer over
overwrite partition partitions pivot preceding primary procedure properties qualify range real recursive references
refresh rename replace replication restrict returning revoke right role rollback rollup row rows schema select semi
sequence session set sets show shuffle similar smallint some string struct submit table tables tablesample task temp
temporary text then ties timestamp tinyint to trailing transaction trigger true truncate type unbounded union unique
unnest update use user using vacuum values varchar view when where window with within without work zone""".split())
FUNCTIONS = set("""abs any_value approx_count_distinct array_agg array_append array_contains array_join array_length
array_map array_sort avg bit_and bit_or bitmap_union bitmap_union_count bool_and bool_or cardinality ceil ceiling
char_length coalesce concat concat_ws convert_tz corr count covar_pop cume_dist curdate current_database
current_schema current_setting current_user date_add date_format date_part date_sub date_trunc datediff day
dayofweek dense_rank every exp first_value floor format from_unixtime generate_series get_json_string greatest
group_concat hex hll_union_agg hour ifnull initcap instr json_agg json_build_object json_object json_query
jsonb_agg jsonb_build_object jsonb_path_query jsonb_set lag last_value lead least left length ln locate log lower
lpad ltrim max max_by md5 median min min_by mod month multi_distinct_count murmur_hash3_32 nextval now nth_value
ntile nullif nvl octet_length parse_json percent_rank percentile_approx percentile_cont percentile_disc
pg_get_viewdef pg_size_pretty pg_typeof position pow power quarter rand random rank regexp_extract regexp_matches
regexp_replace regexp_split_to_table repeat replace reverse right round row_number row_to_json rpad rtrim setseed
sign split split_part sqrt stddev str_to_date strftime string_agg strpos substr substring sum time_slice to_bitmap
to_char to_date to_json to_number to_timestamp to_tsquery to_tsvector translate trim trunc unix_timestamp unnest
upper uuid variance week window_funnel year""".split())
PER_GROUP = 20          # a test file repeating one shape must not look like a habit of every user
MIN_COUNT = 5
SAMPLE = 400


def words(sql):
    found = TOKEN.findall(sql)
    out = []
    for at, token in enumerate(found):
        low = token.lower()
        if low in FUNCTIONS and found[at + 1:at + 2] == ["("]:
            out.append(low.upper() + "(")
        elif low in KEYWORDS:
            out.append(low.upper())
        elif token[0] == "'" or token[0].isdigit():
            out.append("?")
        elif token[0].isalpha() or token[0] in "_\"`[":
            out.append("i")
        else:
            out.append(token)
    return out


def predicted(token):
    return token == "i" or token.endswith("(") and len(token) > 1 or token.lower() in KEYWORDS


def counts(rows):
    """context ('' | 'w' | 'w w') -> next -> count; `*` is the total over every next token, so P stays calibrated."""
    total, per_group = {}, Counter()
    for group, _, sql in rows:
        seq = ["^"] + words(sql)
        for at in range(1, len(seq)):
            keys = ("", seq[at - 1], " ".join(seq[max(0, at - 2):at]))
            for context in dict.fromkeys(keys):
                per_group[group, context, seq[at]] += 1
                if per_group[group, context, seq[at]] > PER_GROUP:
                    continue
                row = total.setdefault(context, Counter())
                row["*"] += 1
                if predicted(seq[at]):
                    row[seq[at]] += 1
    return total


def pack(total):
    lines = []
    for context, row in sorted(total.items()):
        kept = [(w, c) for w, c in sorted(row.items()) if w != "*" and c >= MIN_COUNT]
        if kept:
            lines.append(f"{context}\t*\t{row['*']}")
            lines += [f"{context}\t{w}\t{c}" for w, c in kept]
    return "\n".join(lines) + "\n"


NAME = r"[A-Za-z_]\w*"


def fixture(name, sql):
    """One cold session per statement. Tables follow FROM/JOIN/UPDATE/INTO; every other free name is a column."""
    tables = [t for t in re.findall(rf"(?i)\b(?:from|join|update|into)\s+({NAME}(?:\.{NAME})?)", sql)
              if t.lower() not in KEYWORDS]
    short = {t.rpartition(".")[2].lower() for t in tables}
    code = re.sub(r"'(?:[^']|'')*'", "''", sql)
    columns = [w for w in dict.fromkeys(re.findall(rf"\b{NAME}\b(?!\s*[(.])", code))
               if w.lower() not in KEYWORDS and w.lower() not in short and w.lower() not in FUNCTIONS]
    lines = [f"== {name}"]
    for table in dict.fromkeys(t if "." in t else "s." + t for t in tables or ["t0"]):
        lines.append(" ".join(["table", table] + (columns[:40] or ["c0"])))
    return lines + [sql, ";"]


def main(argv):
    if len(argv) != 4 or argv[3] not in ("development", "evaluation"):
        raise SystemExit(__doc__)
    root, cached, out, held = Path(argv[0]), Path(argv[1]), Path(argv[2]).resolve(), argv[3]
    if out.is_relative_to(HERE.parent.parent):
        raise SystemExit("OUTPUT_DIR is inside the repository")
    out.mkdir(parents=True, exist_ok=True)
    used, frozen = partition.used_corpora(cached)
    frozen |= partition.repository_structures()
    statements = {n: (v, list(read(root))) for n, (v, read) in partition.SOURCES.items()}
    sides = partition.partition(statements, used, frozen)
    manifest = json.loads((HERE / "partition-manifest.json").read_text())["sources"]
    for dialect, sources in DIALECTS.items():
        for source in sources:
            for side in ("training", held):
                assert partition.summary(sides[source][side])["sha256"] == manifest[source][side]["sha256"], (source, side)
        text = pack(counts([r for s in sources for r in sides[s]["training"]]))
        (out / f"{dialect}.prior").write_text(text, encoding="utf-8")
        wanted = [r for s in sources for r in sides[s][held]
                  if re.match(r"(?i)(select|with|insert|update|delete)\b", r[2]) and len(r[2]) <= 300]
        wanted = sorted(wanted, key=lambda r: hashlib.sha256(r[2].encode()).hexdigest())[:SAMPLE]
        lines = [line for at, r in enumerate(wanted) for line in fixture(f"{dialect}{at}", r[2])]
        (out / f"{dialect}-{held}.sql").write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(dialect, "pack bytes", len(text.encode()), "lines", text.count("\n"), held, "statements", len(wanted),
              "sha256", hashlib.sha256(text.encode()).hexdigest())


if __name__ == "__main__":
    main(sys.argv[1:])
